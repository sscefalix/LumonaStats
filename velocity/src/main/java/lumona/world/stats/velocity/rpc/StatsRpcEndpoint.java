package lumona.world.stats.velocity.rpc;

import lumona.world.enginevelocity.Lumona;
import lumona.world.enginevelocity.api.integration.RedisMessage;
import lumona.world.enginevelocity.api.reload.Reloadable;
import lumona.world.enginevelocity.api.storage.RedisStorage;
import lumona.world.enginevelocity.api.storage.RedisSubscription;
import lumona.world.enginevelocity.api.storage.StorageManager;
import lumona.world.stats.velocity.LumonaStatsVelocityPlugin;
import lumona.world.stats.velocity.util.ChannelUtil;
import lumona.world.stats.velocity.util.ThrowableUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * RPC-эндпоинты LumonaStatsVelocity в Redis: online, статистика игрока,
 * лидерборд, синхронизация. Каналы серверные, без namespace плагина:
 * {@code <servername>:request/stats/...}. Пересоздаёт подписки при
 * {@link #reload()} (старт и {@code /enginevelocity reload}) и закрывает их в
 * {@link #close()}.
 */
public final class StatsRpcEndpoint implements Reloadable {

    private final LumonaStatsVelocityPlugin plugin;
    private final StatsRpcHandler handler;
    private volatile List<RedisSubscription> active = List.of();

    public StatsRpcEndpoint(final LumonaStatsVelocityPlugin plugin) {
        this.plugin = plugin;
        this.handler = new StatsRpcHandler(
            plugin.onlineService()::snapshot,
            plugin.statsService(),
            task -> plugin.tasks().runAsync(task),
            plugin.logger());
    }

    @Override
    public void reload() {
        close();
        final StorageManager storage;
        final RedisStorage redis;
        try {
            storage = Lumona.require().storage();
            redis = storage.redis(plugin);
        } catch (final RuntimeException error) {
            plugin.logger().warn("Не удалось получить Redis-хранилище для RPC LumonaStats: {}",
                ThrowableUtil.message(error));
            return;
        }
        if (redis == null) {
            plugin.logger().warn("Redis недоступен — RPC-эндпоинты LumonaStats не зарегистрированы.");
            return;
        }
        final String serverPrefix = storage.redisServerPrefix();
        final String onlineChannel = channel(serverPrefix, OnlineRequest.class);
        final String playerChannel = channel(serverPrefix, PlayerStatsRequest.class);
        final String leaderboardChannel = channel(serverPrefix, LeaderboardRequest.class);
        final String syncChannel = channel(serverPrefix, StatsSyncRequest.class);
        final List<RedisSubscription> created = new ArrayList<>(4);
        try {
            created.add(redis.serveAbsoluteAsync(
                onlineChannel, OnlineRequest.class, OnlineResponse.class, handler::handleOnline));
            created.add(redis.serveAbsoluteAsync(
                playerChannel, PlayerStatsRequest.class, PlayerStatsResponse.class, handler::handlePlayer));
            created.add(redis.serveAbsoluteAsync(
                leaderboardChannel, LeaderboardRequest.class, LeaderboardResponse.class,
                handler::handleLeaderboard));
            created.add(redis.serveAbsoluteAsync(
                syncChannel, StatsSyncRequest.class, StatsSyncResponse.class, handler::handleSync));
        } catch (final RuntimeException error) {
            closeSubscriptions(created);
            plugin.logger().warn("Не удалось зарегистрировать RPC-эндпоинты LumonaStats: {}",
                ThrowableUtil.message(error));
            return;
        }
        active = List.copyOf(created);
        plugin.logger().info("RPC-эндпоинты LumonaStats зарегистрированы: {}",
            String.join(", ", List.of(onlineChannel, playerChannel, leaderboardChannel, syncChannel)));
    }

    private static String channel(final String serverPrefix, final Class<? extends RedisMessage> type) {
        return ChannelUtil.endpoint(serverPrefix, RedisMessage.channelOf(type));
    }

    /**
     * @return {@code true}, если подписки RPC зарегистрированы
     */
    public boolean active() {
        return !active.isEmpty();
    }

    /**
     * Закрывает все подписки эндпоинта.
     */
    public void close() {
        final List<RedisSubscription> current = active;
        active = List.of();
        closeSubscriptions(current);
    }

    private void closeSubscriptions(final List<RedisSubscription> subscriptions) {
        for (final RedisSubscription subscription : subscriptions) {
            try {
                subscription.close();
            } catch (final RuntimeException error) {
                plugin.logger().warn("Не удалось закрыть RPC-подписку LumonaStats: {}",
                    ThrowableUtil.message(error));
            }
        }
    }
}
