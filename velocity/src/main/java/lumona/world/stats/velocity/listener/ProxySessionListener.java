package lumona.world.stats.velocity.listener;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PostLoginEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.proxy.Player;
import lumona.world.enginevelocity.api.listener.LumonaListener;
import lumona.world.stats.velocity.LumonaStatsVelocityPlugin;
import lumona.world.stats.velocity.util.Permissions;
import lumona.world.stats.velocity.util.ThrowableUtil;

/**
 * Слушатель событий сессий Velocity: вход на прокси, смена backend-сервера и выход.
 * Обработчики только обновляют состояние в памяти и ставят асинхронные записи в
 * очередь — event-loop не блокируется.
 */
public final class ProxySessionListener extends LumonaListener {

    private final LumonaStatsVelocityPlugin plugin;

    public ProxySessionListener(final LumonaStatsVelocityPlugin plugin) {
        super(plugin);
        this.plugin = plugin;
    }

    @Subscribe
    public void onPostLogin(final PostLoginEvent event) {
        final Player player = event.getPlayer();
        if (player.hasPermission(Permissions.EXCLUDE)) {
            return;
        }
        try {
            plugin.sessionService().recordJoin(player.getUniqueId(), player.getUsername(), currentServer(player));
        } catch (final RuntimeException error) {
            plugin.logger().warn("Не удалось обработать вход игрока {}: {}",
                player.getUsername(), ThrowableUtil.message(error));
        }
    }

    @Subscribe
    public void onServerPostConnect(final ServerPostConnectEvent event) {
        final Player player = event.getPlayer();
        if (player.hasPermission(Permissions.EXCLUDE)) {
            return;
        }
        try {
            plugin.sessionService().recordServerChange(player.getUniqueId(), currentServer(player));
        } catch (final RuntimeException error) {
            plugin.logger().warn("Не удалось обработать смену сервера игрока {}: {}",
                player.getUsername(), ThrowableUtil.message(error));
        }
    }

    @Subscribe
    public void onDisconnect(final DisconnectEvent event) {
        final Player player = event.getPlayer();
        // Не проверяем exclude: если право выдали уже после входа, открытую сессию
        // всё равно нужно закрыть; для исключённых игроков recordLeave — no-op.
        try {
            plugin.sessionService().recordLeave(player.getUniqueId());
        } catch (final RuntimeException error) {
            plugin.logger().warn("Не удалось обработать выход игрока {}: {}",
                player.getUsername(), ThrowableUtil.message(error));
        }
    }

    private static String currentServer(final Player player) {
        return player.getCurrentServer()
            .map(connection -> connection.getServerInfo().getName())
            .orElse("");
    }
}
