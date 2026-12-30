package lumona.world.stats.velocity.service;

import com.velocitypowered.api.proxy.Player;
import org.jetbrains.annotations.Nullable;

/**
 * Источник URL текстуры текущего скина онлайн-игрока.
 * <p>
 * Реализации могут выполнять блокирующие запросы (SkinsRestorer), поэтому
 * вызываются только вне event-loop и потока Redis-подписки — через
 * {@code tasks().runAsync(...)}.
 */
@FunctionalInterface
public interface SkinResolver {

    /**
     * @param player игрок прокси
     * @return URL текстуры скина или {@code null}, если скин не определён
     */
    @Nullable String resolveSkin(Player player);
}
