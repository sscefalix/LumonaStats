package lumona.world.stats.velocity.service;

import lumona.world.stats.common.model.LeaderboardEntry;
import lumona.world.stats.common.model.PlayerStats;
import lumona.world.stats.common.model.StatsMetric;
import lumona.world.stats.velocity.config.StatsVelocityConfig;
import lumona.world.stats.velocity.model.LeaderboardResult;
import lumona.world.stats.velocity.model.LeaderboardRow;
import lumona.world.stats.velocity.model.OpenSession;
import lumona.world.stats.velocity.model.PlayerRecord;
import lumona.world.stats.velocity.model.ResetScope;
import lumona.world.stats.velocity.model.SyncBatch;
import lumona.world.stats.velocity.model.SyncResult;
import lumona.world.stats.velocity.storage.StatsStore;
import lumona.world.stats.velocity.util.PlayerQuery;
import lumona.world.stats.velocity.util.ThrowableUtil;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Бизнес-логика запросов статистики: карточка игрока, лидерборд, синхронизация
 * и сброс счётчиков. Хранилище скрыто за {@link StatsStore}, поэтому сервис
 * тестируется без PostgreSQL и Velocity.
 */
public final class StatsService {

    private final StatsStore store;
    private final SessionLookup sessions;
    private final StatsVelocityConfig config;
    private final LongSupplier nowMillis;
    private final Logger logger;
    private final ConcurrentHashMap<String, CachedLeaderboard> leaderboardCache = new ConcurrentHashMap<>();

    public StatsService(
        final StatsStore store,
        final SessionLookup sessions,
        final StatsVelocityConfig config,
        final LongSupplier nowMillis,
        final Logger logger
    ) {
        this.store = Objects.requireNonNull(store, "store");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.config = Objects.requireNonNull(config, "config");
        this.nowMillis = Objects.requireNonNull(nowMillis, "nowMillis");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * @return {@code true}, если SQL-хранилище доступно
     */
    public boolean available() {
        return store.available();
    }

    /**
     * Ищет статистику игрока по проверенному запросу (UUID или ник).
     *
     * @return future с найденной статистикой или пустым optional
     */
    public CompletableFuture<Optional<PlayerStats>> playerStats(final PlayerQuery query) {
        Objects.requireNonNull(query, "query");
        if (!store.available()) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        return safe(() -> query.uuid() ? store.findByUuid(query.value()) : store.findByNickname(query.value()))
            .thenApply(record -> {
                if (record == null) {
                    return Optional.empty();
                }
                return Optional.of(toStats(record, nowMillis.getAsLong()));
            });
    }

    /**
     * Преобразует запись БД в модель RPC, добавляя живое состояние онлайн-сессии
     * (онлайн, актуальный сервер и текущую сессию в времени игры).
     */
    public PlayerStats toStats(final PlayerRecord record, final long nowMs) {
        Objects.requireNonNull(record, "record");
        final Optional<OpenSession> liveSession = sessions.find(canonicalUuid(record.uuid()));
        boolean online = false;
        long playtime = record.playtimeSeconds();
        String server = record.server();
        if (liveSession.isPresent()) {
            final OpenSession live = liveSession.get();
            online = true;
            final long elapsedSeconds = Math.max(0L, nowMs - live.joinedAt()) / 1000L;
            final long creditedSeconds = Math.max(0L, live.creditedSeconds());
            playtime = record.playtimeSeconds() + Math.max(0L, elapsedSeconds - creditedSeconds);
            if (live.server() != null && !live.server().isEmpty()) {
                server = live.server();
            }
        }
        return new PlayerStats(
            record.uuid(),
            record.player(),
            server == null ? "" : server,
            online,
            record.firstJoin(),
            record.lastSeen(),
            playtime,
            record.activeDays(),
            record.streak(),
            record.bestStreak(),
            record.blocksMined(),
            record.blocksPlaced(),
            record.deaths(),
            record.playerKills(),
            record.mobKills(),
            distanceMeters(record.distanceCm()),
            record.advancements(),
            record.revision());
    }

    /**
     * Сантиметры в метры с округлением до 0.1.
     */
    public static double distanceMeters(final long distanceCm) {
        return Math.round((distanceCm / 100.0) * 10.0) / 10.0;
    }

    /**
     * Значение метрики в её единицах (для дистанции — метры с точностью до сотых).
     */
    public static double metricValue(final long rawValue, final StatsMetric metric) {
        final double converted = rawValue * metric.multiplier();
        return Math.round(converted * 100.0) / 100.0;
    }

    public int clampLeaderboardLimit(final int requestedLimit) {
        if (requestedLimit <= 0) {
            return config.leaderboardDefaultLimit();
        }
        return Math.min(requestedLimit, config.leaderboardMaxLimit());
    }

    public int clampLeaderboardOffset(final int requestedOffset) {
        return Math.max(0, requestedOffset);
    }

    public int clampSyncLimit(final int requestedLimit) {
        if (requestedLimit <= 0) {
            return config.syncDefaultLimit();
        }
        return Math.min(requestedLimit, config.syncMaxLimit());
    }

    /**
     * Страница лидерборда с рангами ({@code rank = offset + index + 1}) и общим
     * числом игроков.
     */
    public CompletableFuture<LeaderboardResult> leaderboard(
        final StatsMetric metric,
        final int requestedLimit,
        final int requestedOffset
    ) {
        Objects.requireNonNull(metric, "metric");
        final int limit = clampLeaderboardLimit(requestedLimit);
        final int offset = clampLeaderboardOffset(requestedOffset);
        if (!store.available()) {
            return CompletableFuture.completedFuture(new LeaderboardResult(List.of(), 0));
        }
        final long now = nowMillis.getAsLong();
        final String cacheKey = metric.key() + ':' + limit + ':' + offset;
        final CachedLeaderboard cached = leaderboardCache.get(cacheKey);
        if (cached != null && now < cached.expiresAt()) {
            return CompletableFuture.completedFuture(cached.result());
        }
        final CompletableFuture<List<LeaderboardRow>> rowsFuture = safe(() -> store.topPlayers(metric, limit, offset));
        final CompletableFuture<Integer> totalFuture = safe(store::countPlayers);
        final long ttlMillis = Math.max(0L, config.leaderboardCacheTtlSeconds() * 1000L);
        return rowsFuture.thenCombine(totalFuture, (rows, total) -> {
            final List<LeaderboardRow> safeRows = rows == null ? List.of() : rows;
            final List<LeaderboardEntry> entries = new ArrayList<>(safeRows.size());
            int rank = offset + 1;
            for (final LeaderboardRow row : safeRows) {
                entries.add(new LeaderboardEntry(rank++, row.uuid(), row.player(), metricValue(row.value(), metric)));
            }
            final LeaderboardResult result = new LeaderboardResult(List.copyOf(entries), total == null ? 0 : total);
            if (ttlMillis > 0L) {
                leaderboardCache.put(cacheKey, new CachedLeaderboard(result, now + ttlMillis));
            }
            return result;
        });
    }

    /**
     * Инкрементальная синхронизация: изменения с {@code seq > cursor}, лимит
     * ограничивается {@code [1..sync.max-limit]} (неположительный — default).
     * При отсутствии изменений курсор возвращается тем же.
     */
    public CompletableFuture<SyncResult> sync(final long cursor, final int requestedLimit) {
        final long safeCursor = Math.max(0L, cursor);
        final int limit = clampSyncLimit(requestedLimit);
        if (!store.available()) {
            return CompletableFuture.completedFuture(new SyncResult(safeCursor, false, List.of()));
        }
        return safe(() -> store.sync(safeCursor, limit)).thenApply(batch -> {
            if (batch == null) {
                return new SyncResult(safeCursor, false, List.of());
            }
            final List<PlayerRecord> records = batch.players() == null ? List.of() : batch.players();
            long resultCursor = batch.cursor();
            if (records.isEmpty() && !batch.hasMore() && resultCursor <= safeCursor) {
                resultCursor = safeCursor;
            }
            final long now = nowMillis.getAsLong();
            final List<PlayerStats> players = new ArrayList<>(records.size());
            for (final PlayerRecord record : records) {
                players.add(toStats(record, now));
            }
            return new SyncResult(resultCursor, batch.hasMore(), List.copyOf(players));
        });
    }

    /**
     * Сбрасывает статистику найденного игрока. Для областей {@code time}/{@code all}
     * также сбрасывает живое состояние текущей сессии в памяти.
     *
     * @return future с {@code true}, если игрок найден и запись обновлена
     */
    public CompletableFuture<Boolean> reset(final PlayerQuery query, final ResetScope scope) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(scope, "scope");
        if (!store.available()) {
            return CompletableFuture.completedFuture(false);
        }
        final CompletableFuture<PlayerRecord> lookup = safe(
            () -> query.uuid() ? store.findByUuid(query.value()) : store.findByNickname(query.value()));
        return lookup.thenCompose(record -> {
            if (record == null) {
                return CompletableFuture.completedFuture(false);
            }
            final long now = nowMillis.getAsLong();
            return safe(() -> store.reset(record.uuid(), scope, now)).thenApply(updated -> {
                if (!Boolean.TRUE.equals(updated)) {
                    return false;
                }
                leaderboardCache.clear();
                if (scope != ResetScope.COUNTERS) {
                    try {
                        sessions.resetLiveTime(record.uuid());
                    } catch (final RuntimeException error) {
                        logger.warn("Не удалось сбросить живое состояние сессии игрока {}: {}",
                            record.player(), ThrowableUtil.message(error));
                    }
                }
                return true;
            });
        });
    }

    /**
     * @return UUID игрока в нижнем регистре (для ключей сессий)
     */
    public static String canonicalUuid(final String uuid) {
        return uuid == null ? "" : uuid.trim().toLowerCase(Locale.ROOT);
    }

    private <T> CompletableFuture<T> safe(final Supplier<CompletableFuture<T>> supplier) {
        try {
            final CompletableFuture<T> future = supplier.get();
            return future == null
                ? CompletableFuture.failedFuture(new IllegalStateException("Хранилище вернуло пустой результат"))
                : future;
        } catch (final RuntimeException error) {
            return CompletableFuture.failedFuture(error);
        }
    }

    private record CachedLeaderboard(LeaderboardResult result, long expiresAt) {
    }
}
