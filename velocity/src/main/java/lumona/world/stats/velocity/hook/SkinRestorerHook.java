package lumona.world.stats.velocity.hook;

import com.velocitypowered.api.proxy.Player;
import lumona.world.stats.velocity.service.SkinResolver;
import lumona.world.stats.velocity.service.SkinTextures;
import net.skinsrestorer.api.PropertyUtils;
import net.skinsrestorer.api.SkinsRestorerProvider;
import net.skinsrestorer.api.exception.DataRequestException;
import net.skinsrestorer.api.property.SkinProperty;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Опциональная интеграция со SkinsRestorer: получает текущий скин онлайн-игрока
 * через API SkinsRestorer и возвращает URL текстуры. При ошибке или отсутствии
 * скина используется резервный {@link SkinResolver} (GameProfile).
 * <p>
 * Класс ссылается на классы API SkinsRestorer, поэтому создаётся только после
 * проверки {@code proxy.getPluginManager().isLoaded(SkinRestorerHook#PLUGIN_ID)}.
 * Запрос скина может блокировать — вызывать только вне event-loop и потока
 * Redis-подписки.
 */
public final class SkinRestorerHook implements SkinResolver {

    /**
     * ID плагина SkinsRestorer в Velocity.
     */
    public static final String PLUGIN_ID = "skinsrestorer";

    private final SkinResolver fallback;
    private final Logger logger;
    private final AtomicBoolean apiUnavailableLogged = new AtomicBoolean();

    public SkinRestorerHook(final SkinResolver fallback, final Logger logger) {
        this.fallback = Objects.requireNonNull(fallback, "fallback");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    @Override
    public @Nullable String resolveSkin(final Player player) {
        final String url = fromSkinRestorer(player);
        return url != null ? url : fallback.resolveSkin(player);
    }

    private @Nullable String fromSkinRestorer(final Player player) {
        try {
            final Optional<SkinProperty> property = SkinsRestorerProvider.get()
                .getPlayerStorage()
                .getSkinForPlayer(player.getUniqueId(), player.getUsername(), player.isOnlineMode());
            if (property.isEmpty() || property.get().getValue().isBlank()) {
                return null;
            }
            return SkinTextures.normalizeUrl(PropertyUtils.getSkinTextureUrl(property.get()));
        } catch (final DataRequestException error) {
            logger.warn("SkinsRestorer не смог получить скин игрока {}: {}", player.getUsername(), error.getMessage());
            return null;
        } catch (final IllegalStateException error) {
            if (apiUnavailableLogged.compareAndSet(false, true)) {
                logger.warn("SkinsRestorer API недоступен — скины берутся из GameProfile игроков: {}", error.getMessage());
            }
            return null;
        } catch (final RuntimeException error) {
            logger.warn("Ошибка интеграции со SkinsRestorer для игрока {}: {}", player.getUsername(), error.getMessage());
            return null;
        }
    }
}
