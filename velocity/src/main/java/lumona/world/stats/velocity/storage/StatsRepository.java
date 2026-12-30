package lumona.world.stats.velocity.storage;

import lumona.world.enginevelocity.Lumona;
import lumona.world.enginevelocity.LumonaEngine;
import lumona.world.enginevelocity.api.module.LumonaModule;
import lumona.world.enginevelocity.api.reload.Reloadable;
import lumona.world.enginevelocity.api.storage.SqlStorage;
import lumona.world.enginevelocity.api.storage.StorageManager;
import lumona.world.stats.common.model.StatsMetric;
import lumona.world.stats.velocity.model.DayState;
import lumona.world.stats.velocity.model.JoinData;
import lumona.world.stats.velocity.model.LeaderboardRow;
import lumona.world.stats.velocity.model.OpenSessionRecord;
import lumona.world.stats.velocity.model.PlayerRecord;
import lumona.world.stats.velocity.model.ResetScope;
import lumona.world.stats.velocity.model.SessionClose;
import lumona.world.stats.velocity.model.SyncBatch;
import lumona.world.stats.velocity.util.SessionMath;
import lumona.world.stats.velocity.util.ThrowableUtil;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * Реализация {@link StatsStore} поверх PostgreSQL-хранилища ядра.
 * <p>
 * Сырые SQL-запросы пишутся с короткими именами таблиц — ядро само добавляет
 * префикс namespace ({@code lumonastats_}). В {@code CREATE INDEX ... ON ...}
 * используется полное имя таблицы, потому что rewriter ядра не переписывает
 * имена после {@code ON}. CTE и кавычки не используются.
 */
public final class StatsRepository implements StatsStore, Reloadable {

    private static final String COUNTER_COLUMNS = "blocks_mined = 0, blocks_placed = 0, deaths = 0, "
        + "player_kills = 0, mob_kills = 0, distance_cm = 0, advancements = 0";

    private static final String TIME_COLUMNS = "playtime_seconds = 0, active_days = 0, last_active_day = 0, "
        + "streak = 0, best_streak = 0";

    private final LumonaModule module;
    private final Logger logger;

    private volatile @Nullable SqlStorage sql;
    private volatile CompletableFuture<Void> schemaReady = CompletableFuture.completedFuture(null);
    private volatile boolean schemaFailed;

    public StatsRepository(final LumonaModule module) {
        this.module = Objects.requireNonNull(module, "module");
        this.logger = module.logger();
        reload();
    }

    @Override
    public void reload() {
        final SqlStorage fresh;
        try {
            final LumonaEngine<?> core = Lumona.engine();
            if (core == null) {
                clear();
                logger.info("Ядро LumonaEngineVelocity недоступно — SQL-хранилище LumonaStats отключено.");
                return;
            }
            final StorageManager storage = core.storage();
            fresh = storage.sql(module);
        } catch (final RuntimeException error) {
            clear();
            logger.warn("Не удалось получить SQL-хранилище LumonaStats: {}", ThrowableUtil.message(error));
            return;
        }
        if (fresh == null) {
            clear();
            logger.info("PostgreSQL недоступен — сохранение сессий LumonaStats отключено.");
            return;
        }
        schemaFailed = false;
        final CompletableFuture<Void> ready = StatsSchema.initialize(fresh)
            .whenComplete((ignored, error) -> {
                if (error != null) {
                    schemaFailed = true;
                    logger.warn("Не удалось инициализировать схему LumonaStats: {}", ThrowableUtil.message(error));
                }
            })
            .handle((ignored, error) -> null);
        // сначала публикуем future инициализации, затем само хранилище
        schemaReady = ready;
        sql = fresh;
        logger.info("SQL-хранилище LumonaStats подключено (namespace: {}).", fresh.namespace());
    }

    private void clear() {
        sql = null;
        schemaFailed = false;
        schemaReady = CompletableFuture.completedFuture(null);
    }

    @Override
    public boolean available() {
        return sql != null && !schemaFailed;
    }

    private <T> CompletableFuture<T> withSql(
        final Function<SqlStorage, CompletableFuture<T>> action,
        final T fallback
    ) {
        final SqlStorage current = sql;
        if (current == null) {
            return CompletableFuture.completedFuture(fallback);
        }
        final CompletableFuture<Void> ready = schemaReady;
        return ready.thenCompose(ignored -> action.apply(current));
    }

    @Override
    public CompletableFuture<PlayerRecord> findByUuid(final String uuid) {
        if (uuid == null || uuid.isBlank()) {
            return CompletableFuture.completedFuture(null);
        }
        return withSql(current -> current.queryOneAsync(
            "SELECT " + StatsSchema.PLAYER_COLUMNS + " FROM players WHERE lower(uuid) = lower(?) LIMIT 1",
            StatsRepository::mapPlayer, uuid), null);
    }

    @Override
    public CompletableFuture<PlayerRecord> findByNickname(final String nickname) {
        if (nickname == null || nickname.isBlank()) {
            return CompletableFuture.completedFuture(null);
        }
        return withSql(current -> current.queryOneAsync(
            "SELECT " + StatsSchema.PLAYER_COLUMNS + " FROM players WHERE lower(player) = lower(?) LIMIT 1",
            StatsRepository::mapPlayer, nickname), null);
    }

    @Override
    public CompletableFuture<Long> startSession(final JoinData data) {
        if (data == null) {
            return CompletableFuture.completedFuture(0L);
        }
        return withSql(current -> current.queryAsync(
                "SELECT id, joined_at, duration_seconds FROM sessions WHERE uuid = ? AND left_at IS NULL ORDER BY id ASC",
                resultSet -> new OpenRow(
                    resultSet.getLong("id"),
                    resultSet.getLong("joined_at"),
                    resultSet.getLong("duration_seconds")), data.uuid())
            .thenCompose(openRows -> {
                long reconnectSeconds = 0L;
                CompletableFuture<Void> closeChain = CompletableFuture.completedFuture(null);
                for (final OpenRow row : openRows) {
                    final long durationSeconds = SessionMath.durationSeconds(row.joinedAt(), data.at());
                    final long alreadyCredited = Math.min(durationSeconds, Math.max(0L, row.durationSeconds()));
                    reconnectSeconds += Math.max(0L, durationSeconds - alreadyCredited);
                    closeChain = closeChain.thenCompose(ignored -> current.executeAsync(
                        "UPDATE sessions SET left_at = ?, duration_seconds = ?, close_reason = 'reconnect' "
                            + "WHERE id = ? AND left_at IS NULL",
                        data.at(), durationSeconds, row.id()).thenApply(affected -> null));
                }
                final long extraPlaytime = reconnectSeconds;
                final DayState day = data.day();
                return closeChain
                    .thenCompose(ignored -> current.executeAsync(
                        "INSERT INTO players (uuid) VALUES (?) ON CONFLICT (uuid) DO NOTHING", data.uuid()))
                    .thenCompose(ignored -> current.executeAsync(
                        "UPDATE players SET player = ?, server = ?, online = TRUE, first_join = ?, last_seen = ?, "
                            + "heartbeat = ?, playtime_seconds = playtime_seconds + ?, active_days = ?, "
                            + "last_active_day = ?, streak = ?, best_streak = ?, revision = revision + 1, "
                            + "updated_at = ? WHERE uuid = ?",
                        data.player(), data.server(), data.firstJoin(), data.at(), data.at(), extraPlaytime,
                        day.activeDays(), day.lastActiveDay(), day.streak(), day.bestStreak(), data.at(), data.uuid()))
                    .thenCompose(ignored -> current.queryOneAsync(
                        "INSERT INTO sessions (uuid, player, server, joined_at, heartbeat, duration_seconds, close_reason) "
                            + "VALUES (?, ?, ?, ?, ?, 0, '') RETURNING id",
                        resultSet -> resultSet.getLong(1),
                        data.uuid(), data.player(), data.server(), data.at(), data.at()))
                    .thenCompose(sessionId -> insertChange(current, data.uuid(), data.at())
                        .thenApply(ignored -> sessionId == null ? 0L : sessionId));
            }), 0L);
    }

    @Override
    public CompletableFuture<Void> closeSession(final SessionClose close) {
        if (close == null) {
            return CompletableFuture.completedFuture(null);
        }
        return withSql(current -> {
            final CompletableFuture<Boolean> sessionClosed;
            if (close.sessionId() > 0L) {
                sessionClosed = current.executeAsync(
                    "UPDATE sessions SET left_at = ?, duration_seconds = ?, close_reason = ? "
                        + "WHERE id = ? AND left_at IS NULL",
                    close.leftAt(), close.durationSeconds(), close.reason(), close.sessionId())
                    .thenApply(affected -> affected > 0);
            } else {
                sessionClosed = CompletableFuture.completedFuture(true);
            }
            return sessionClosed.thenCompose(wasClosed -> {
                if (!wasClosed) {
                    return CompletableFuture.completedFuture(null);
                }
                return current.executeAsync(
                    "UPDATE players SET playtime_seconds = playtime_seconds + ?, online = FALSE, last_seen = ?, "
                        + "heartbeat = CASE WHEN heartbeat < ? THEN ? ELSE heartbeat END, revision = revision + 1, "
                        + "updated_at = ? WHERE uuid = ?",
                    close.playtimeDeltaSeconds(), close.leftAt(), close.leftAt(), close.leftAt(), close.leftAt(),
                    close.uuid())
                    .thenCompose(affected -> affected > 0
                        ? insertChange(current, close.uuid(), close.leftAt())
                        : CompletableFuture.completedFuture(null));
            });
        }, null);
    }

    @Override
    public CompletableFuture<Void> updateServer(
        final String uuid,
        final long sessionId,
        final String server,
        final long at
    ) {
        return withSql(current -> {
            final CompletableFuture<Void> sessionUpdate = sessionId > 0L
                ? current.executeAsync(
                    "UPDATE sessions SET server = ? WHERE id = ? AND left_at IS NULL", server, sessionId)
                    .thenApply(affected -> null)
                : CompletableFuture.completedFuture(null);
            return sessionUpdate.thenCompose(ignored -> current.executeAsync(
                    "UPDATE players SET server = ?, revision = revision + 1, updated_at = ? WHERE uuid = ?",
                    server, at, uuid))
                .thenCompose(affected -> affected > 0
                    ? insertChange(current, uuid, at)
                    : CompletableFuture.completedFuture(null));
        }, null);
    }

    @Override
    public CompletableFuture<Void> saveHeartbeat(
        final String uuid,
        final long sessionId,
        final long at,
        final long durationSeconds,
        final long playtimeDeltaSeconds
    ) {
        return withSql(current -> {
            final CompletableFuture<Void> sessionUpdate = sessionId > 0L
                ? current.executeAsync(
                    "UPDATE sessions SET heartbeat = ?, duration_seconds = ? "
                        + "WHERE id = ? AND left_at IS NULL",
                    at, Math.max(0L, durationSeconds), sessionId)
                    .thenApply(affected -> null)
                : CompletableFuture.completedFuture(null);
            return sessionUpdate.thenCompose(ignored -> {
                if (playtimeDeltaSeconds <= 0L) {
                    return current.executeAsync(
                            "UPDATE players SET heartbeat = ?, last_seen = ? WHERE uuid = ?", at, at, uuid)
                        .thenApply(affected -> null);
                }
                return current.executeAsync(
                        "UPDATE players SET heartbeat = ?, last_seen = ?, "
                            + "playtime_seconds = playtime_seconds + ?, revision = revision + 1, "
                            + "updated_at = ? WHERE uuid = ?",
                        at, at, playtimeDeltaSeconds, at, uuid)
                    .thenCompose(affected -> {
                        if (affected <= 0) {
                            return CompletableFuture.completedFuture(null);
                        }
                        return insertChange(current, uuid, at).handle((applied, error) -> {
                            if (error != null) {
                                logger.warn("Время игры записано, но изменение не добавлено (uuid={}): {}",
                                    uuid, ThrowableUtil.message(error));
                            }
                            return null;
                        });
                    });
            });
        }, null);
    }

    @Override
    public CompletableFuture<Void> applyDayActivity(final String uuid, final DayState day, final long at) {
        return withSql(current -> current.executeAsync(
                "UPDATE players SET active_days = ?, last_active_day = ?, streak = ?, best_streak = ?, "
                    + "revision = revision + 1, updated_at = ? WHERE uuid = ?",
                day.activeDays(), day.lastActiveDay(), day.streak(), day.bestStreak(), at, uuid)
            .thenCompose(affected -> affected > 0
                ? insertChange(current, uuid, at)
                : CompletableFuture.completedFuture(null)), null);
    }

    @Override
    public CompletableFuture<List<OpenSessionRecord>> findOpenSessions() {
        return withSql(current -> current.queryAsync(
            "SELECT id, uuid, joined_at, heartbeat, duration_seconds FROM sessions "
                + "WHERE left_at IS NULL ORDER BY id ASC",
            resultSet -> new OpenSessionRecord(
                resultSet.getLong("id"),
                resultSet.getString("uuid"),
                resultSet.getLong("joined_at"),
                resultSet.getLong("heartbeat"),
                resultSet.getLong("duration_seconds"))), List.of());
    }

    @Override
    public CompletableFuture<Boolean> closeCrashedSession(
        final long sessionId,
        final String uuid,
        final long leftAt,
        final long durationSeconds,
        final long playtimeDeltaSeconds,
        final long at
    ) {
        return withSql(current -> current.executeAsync(
                "UPDATE sessions SET left_at = ?, duration_seconds = ?, close_reason = 'crash' "
                    + "WHERE id = ? AND left_at IS NULL",
                leftAt, durationSeconds, sessionId)
            .thenCompose(affected -> {
                if (affected <= 0) {
                    return CompletableFuture.completedFuture(false);
                }
                return current.executeAsync(
                        "UPDATE players SET playtime_seconds = playtime_seconds + ?, online = FALSE, "
                            + "last_seen = CASE WHEN last_seen < ? THEN ? ELSE last_seen END, "
                            + "revision = revision + 1, updated_at = ? WHERE lower(uuid) = lower(?)",
                        playtimeDeltaSeconds, leftAt, leftAt, at, uuid)
                    .thenCompose(playerAffected -> playerAffected > 0
                        ? insertChange(current, uuid.toLowerCase(Locale.ROOT), at)
                        : CompletableFuture.completedFuture(null))
                    .thenApply(ignored -> true);
            }), false);
    }

    @Override
    public CompletableFuture<List<LeaderboardRow>> topPlayers(
        final StatsMetric metric,
        final int limit,
        final int offset
    ) {
        if (metric == null) {
            return CompletableFuture.completedFuture(List.of());
        }
        final String column = metric.column();
        final String orderSql = "SELECT uuid, player, " + column + " AS value FROM players "
            + "ORDER BY " + column + " DESC, lower(player) ASC, uuid ASC LIMIT ? OFFSET ?";
        return withSql(current -> current.queryAsync(
            orderSql,
            resultSet -> new LeaderboardRow(
                resultSet.getString("uuid"),
                resultSet.getString("player"),
                resultSet.getLong("value")),
            Math.max(0, limit), Math.max(0, offset)), List.of());
    }

    @Override
    public CompletableFuture<Integer> countPlayers() {
        return withSql(current -> current.queryOneAsync(
            "SELECT COUNT(*) FROM players", resultSet -> resultSet.getInt(1)).thenApply(value -> value == null ? 0 : value), 0);
    }

    @Override
    public CompletableFuture<SyncBatch> sync(final long cursor, final int limit) {
        final int safeLimit = Math.max(1, limit);
        return withSql(current -> current.queryAsync(
                "SELECT seq, uuid FROM changes WHERE seq > ? ORDER BY seq ASC LIMIT ?",
                resultSet -> new ChangeRow(resultSet.getLong("seq"), resultSet.getString("uuid")),
                Math.max(0L, cursor), safeLimit + 1)
            .thenCompose(rows -> {
                final boolean hasMore = rows.size() > safeLimit;
                final List<ChangeRow> page = hasMore ? rows.subList(0, safeLimit) : rows;
                if (page.isEmpty()) {
                    return CompletableFuture.completedFuture(new SyncBatch(cursor, false, List.of()));
                }
                final long newCursor = page.getLast().seq();
                final LinkedHashSet<String> uuids = new LinkedHashSet<>();
                for (final ChangeRow row : page) {
                    if (row.uuid() != null && !row.uuid().isBlank()) {
                        uuids.add(row.uuid().toLowerCase(Locale.ROOT));
                    }
                }
                if (uuids.isEmpty()) {
                    return CompletableFuture.completedFuture(new SyncBatch(newCursor, hasMore, List.of()));
                }
                final String placeholders = String.join(", ", Collections.nCopies(uuids.size(), "?"));
                final String playersSql = "SELECT " + StatsSchema.PLAYER_COLUMNS + " FROM players "
                    + "WHERE lower(uuid) IN (" + placeholders + ") ORDER BY lower(player) ASC, uuid ASC";
                final Object[] params = uuids.toArray();
                return current.queryAsync(playersSql, StatsRepository::mapPlayer, params)
                    .thenApply(players -> new SyncBatch(newCursor, hasMore, List.copyOf(players)));
            }), new SyncBatch(cursor, false, List.of()));
    }

    @Override
    public CompletableFuture<Boolean> reset(final String uuid, final ResetScope scope, final long at) {
        if (uuid == null || uuid.isBlank()) {
            return CompletableFuture.completedFuture(false);
        }
        final ResetScope effective = scope == null ? ResetScope.COUNTERS : scope;
        final String sets = switch (effective) {
            case COUNTERS -> COUNTER_COLUMNS;
            case TIME -> TIME_COLUMNS;
            case ALL -> COUNTER_COLUMNS + ", " + TIME_COLUMNS;
        };
        return withSql(current -> current.executeAsync(
                "UPDATE players SET " + sets + ", revision = revision + 1, updated_at = ? "
                    + "WHERE lower(uuid) = lower(?)",
                at, uuid)
            .thenCompose(affected -> {
                if (affected <= 0) {
                    return CompletableFuture.completedFuture(false);
                }
                final CompletableFuture<Void> advancementsReset = effective == ResetScope.TIME
                    ? CompletableFuture.completedFuture(null)
                    : current.executeAsync(
                        "DELETE FROM advancements WHERE lower(uuid) = lower(?)", uuid).thenApply(deleted -> null);
                return advancementsReset
                    .thenCompose(ignored -> insertChange(current, uuid.toLowerCase(Locale.ROOT), at))
                    .thenApply(ignored -> true);
            }), false);
    }

    @Override
    public CompletableFuture<Integer> cleanup(final long sessionsBefore, final long changesBefore) {
        return withSql(current -> current.executeAsync(
                "DELETE FROM sessions WHERE left_at IS NOT NULL AND left_at < ?", sessionsBefore)
            .thenCompose(sessionsDeleted -> current.executeAsync(
                    "DELETE FROM changes WHERE changed_at < ?", changesBefore)
                .thenApply(changesDeleted -> sessionsDeleted + changesDeleted)), 0);
    }

    private static CompletableFuture<Void> insertChange(
        final SqlStorage current,
        final String uuid,
        final long at
    ) {
        return current.executeAsync(
            "INSERT INTO changes (uuid, changed_at) VALUES (?, ?)", uuid, at).thenApply(affected -> null);
    }

    private static PlayerRecord mapPlayer(final ResultSet resultSet) throws SQLException {
        return new PlayerRecord(
            resultSet.getString("uuid"),
            resultSet.getString("player"),
            resultSet.getString("server"),
            resultSet.getBoolean("online"),
            resultSet.getLong("first_join"),
            resultSet.getLong("last_seen"),
            resultSet.getLong("heartbeat"),
            resultSet.getLong("playtime_seconds"),
            resultSet.getInt("active_days"),
            resultSet.getInt("last_active_day"),
            resultSet.getInt("streak"),
            resultSet.getInt("best_streak"),
            resultSet.getLong("blocks_mined"),
            resultSet.getLong("blocks_placed"),
            resultSet.getLong("deaths"),
            resultSet.getLong("player_kills"),
            resultSet.getLong("mob_kills"),
            resultSet.getLong("distance_cm"),
            resultSet.getInt("advancements"),
            resultSet.getLong("revision"),
            resultSet.getLong("updated_at"));
    }

    private record OpenRow(long id, long joinedAt, long durationSeconds) {
    }

    private record ChangeRow(long seq, String uuid) {
    }
}
