package lumona.world.stats.velocity.rpc;

import lumona.world.stats.common.model.StatsMetric;
import lumona.world.stats.velocity.model.OnlineSnapshot;
import lumona.world.stats.velocity.model.SyncResult;
import lumona.world.stats.velocity.service.StatsService;
import lumona.world.stats.velocity.util.PlayerQuery;
import lumona.world.stats.velocity.util.ThrowableUtil;
import org.slf4j.Logger;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Обработчики RPC-запросов LumonaStats. Не зависят от Redis и Velocity, поэтому
 * проверяются тестами напрямую с фейковым хранилищем и синхронным диспетчером.
 * <p>
 * Ошибки возвращаются только кодами ({@code INVALID_REQUEST}, {@code UNKNOWN_METRIC},
 * {@code STORAGE_DISABLED}, {@code INTERNAL_ERROR}) без деталей БД и стектрейсов.
 */
public final class StatsRpcHandler {

    public static final String INVALID_REQUEST = "INVALID_REQUEST";
    public static final String UNKNOWN_METRIC = "UNKNOWN_METRIC";
    public static final String STORAGE_DISABLED = "STORAGE_DISABLED";
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    private final Supplier<OnlineSnapshot> onlineSnapshots;
    private final StatsService statsService;
    private final Consumer<Runnable> asyncDispatcher;
    private final Logger logger;

    public StatsRpcHandler(
        final Supplier<OnlineSnapshot> onlineSnapshots,
        final StatsService statsService,
        final Consumer<Runnable> asyncDispatcher,
        final Logger logger
    ) {
        this.onlineSnapshots = Objects.requireNonNull(onlineSnapshots, "onlineSnapshots");
        this.statsService = Objects.requireNonNull(statsService, "statsService");
        this.asyncDispatcher = Objects.requireNonNull(asyncDispatcher, "asyncDispatcher");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Снимок онлайна собирается в асинхронном диспетчере (планировщик Velocity),
     * чтобы запрос скинов через SkinsRestorer не блокировал поток Redis-подписки.
     */
    public CompletableFuture<OnlineResponse> handleOnline(final OnlineRequest request) {
        if (request == null) {
            return CompletableFuture.completedFuture(errorOnline());
        }
        final CompletableFuture<OnlineResponse> result = new CompletableFuture<>();
        try {
            asyncDispatcher.accept(() -> {
                try {
                    final OnlineSnapshot snapshot = onlineSnapshots.get();
                    if (snapshot == null) {
                        logger.warn("Сервис онлайна вернул пустой снимок для RPC-запроса.");
                        result.complete(errorOnline());
                        return;
                    }
                    result.complete(new OnlineResponse(
                        snapshot.count(),
                        snapshot.max(),
                        snapshot.players(),
                        snapshot.servers(),
                        null));
                } catch (final RuntimeException error) {
                    logger.warn("Не удалось собрать снимок онлайна для RPC-запроса: {}",
                        ThrowableUtil.message(error));
                    result.complete(errorOnline());
                }
            });
        } catch (final RuntimeException error) {
            logger.warn("Не удалось запустить сборку снимка онлайна для RPC-запроса: {}",
                ThrowableUtil.message(error));
            result.complete(errorOnline());
        }
        return result;
    }

    public CompletableFuture<PlayerStatsResponse> handlePlayer(final PlayerStatsRequest request) {
        if (request == null) {
            return CompletableFuture.completedFuture(new PlayerStatsResponse(false, null, INVALID_REQUEST));
        }
        final Optional<PlayerQuery> query = PlayerQuery.parse(request.player());
        if (query.isEmpty()) {
            return CompletableFuture.completedFuture(new PlayerStatsResponse(false, null, INVALID_REQUEST));
        }
        if (!statsService.available()) {
            return CompletableFuture.completedFuture(new PlayerStatsResponse(false, null, STORAGE_DISABLED));
        }
        final CompletableFuture<PlayerStatsResponse> result = new CompletableFuture<>();
        try {
            statsService.playerStats(query.get()).whenComplete((stats, error) -> {
                if (error != null) {
                    logger.warn("Ошибка RPC-запроса статистики игрока: {}", ThrowableUtil.message(error));
                    result.complete(new PlayerStatsResponse(false, null, INTERNAL_ERROR));
                    return;
                }
                if (stats == null || stats.isEmpty()) {
                    result.complete(new PlayerStatsResponse(false, null, null));
                    return;
                }
                result.complete(new PlayerStatsResponse(true, stats.get(), null));
            });
        } catch (final RuntimeException error) {
            logger.warn("Ошибка RPC-запроса статистики игрока: {}", ThrowableUtil.message(error));
            result.complete(new PlayerStatsResponse(false, null, INTERNAL_ERROR));
        }
        return result;
    }

    public CompletableFuture<LeaderboardResponse> handleLeaderboard(final LeaderboardRequest request) {
        if (request == null) {
            return CompletableFuture.completedFuture(new LeaderboardResponse("", List.of(), 0, INVALID_REQUEST));
        }
        final String rawMetric = request.metric() == null ? "" : request.metric().trim();
        final String shownMetric = rawMetric.length() > 64 ? rawMetric.substring(0, 64) : rawMetric;
        final Optional<StatsMetric> parsed = StatsMetric.fromKey(rawMetric);
        if (parsed.isEmpty()) {
            return CompletableFuture.completedFuture(
                new LeaderboardResponse(shownMetric, List.of(), 0, UNKNOWN_METRIC));
        }
        final StatsMetric metric = parsed.get();
        if (!statsService.available()) {
            return CompletableFuture.completedFuture(
                new LeaderboardResponse(metric.key(), List.of(), 0, STORAGE_DISABLED));
        }
        final CompletableFuture<LeaderboardResponse> result = new CompletableFuture<>();
        try {
            statsService.leaderboard(metric, request.limit(), request.offset())
                .whenComplete((page, error) -> {
                    if (error != null) {
                        logger.warn("Ошибка RPC-запроса лидерборда: {}", ThrowableUtil.message(error));
                        result.complete(new LeaderboardResponse(metric.key(), List.of(), 0, INTERNAL_ERROR));
                        return;
                    }
                    if (page == null) {
                        result.complete(new LeaderboardResponse(metric.key(), List.of(), 0, INTERNAL_ERROR));
                        return;
                    }
                    result.complete(new LeaderboardResponse(metric.key(), page.entries(), page.total(), null));
                });
        } catch (final RuntimeException error) {
            logger.warn("Ошибка RPC-запроса лидерборда: {}", ThrowableUtil.message(error));
            result.complete(new LeaderboardResponse(metric.key(), List.of(), 0, INTERNAL_ERROR));
        }
        return result;
    }

    public CompletableFuture<StatsSyncResponse> handleSync(final StatsSyncRequest request) {
        if (request == null) {
            return CompletableFuture.completedFuture(new StatsSyncResponse(0L, false, List.of(), INVALID_REQUEST));
        }
        final long safeCursor = Math.max(0L, request.cursor());
        if (!statsService.available()) {
            return CompletableFuture.completedFuture(
                new StatsSyncResponse(safeCursor, false, List.of(), STORAGE_DISABLED));
        }
        final CompletableFuture<StatsSyncResponse> result = new CompletableFuture<>();
        try {
            statsService.sync(safeCursor, request.limit()).whenComplete((page, error) -> {
                if (error != null) {
                    logger.warn("Ошибка RPC-запроса синхронизации статистики: {}", ThrowableUtil.message(error));
                    result.complete(new StatsSyncResponse(safeCursor, false, List.of(), INTERNAL_ERROR));
                    return;
                }
                if (page == null) {
                    result.complete(new StatsSyncResponse(safeCursor, false, List.of(), INTERNAL_ERROR));
                    return;
                }
                result.complete(new StatsSyncResponse(page.cursor(), page.hasMore(), page.players(), null));
            });
        } catch (final RuntimeException error) {
            logger.warn("Ошибка RPC-запроса синхронизации статистики: {}", ThrowableUtil.message(error));
            result.complete(new StatsSyncResponse(safeCursor, false, List.of(), INTERNAL_ERROR));
        }
        return result;
    }

    private static OnlineResponse errorOnline() {
        return new OnlineResponse(0, 0, List.of(), List.of(), INTERNAL_ERROR);
    }
}
