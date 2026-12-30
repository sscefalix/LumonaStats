package lumona.world.stats.velocity.service;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.util.GameProfile;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Берёт URL скина из GameProfile игрока Velocity (свойство {@code textures}).
 * Работает и без SkinsRestorer — например, для лицензионных скинов.
 */
public final class GameProfileSkinResolver implements SkinResolver {

    @Override
    public @Nullable String resolveSkin(final Player player) {
        final List<GameProfile.Property> properties = player.getGameProfileProperties();
        if (properties == null) {
            return null;
        }
        for (final GameProfile.Property property : properties) {
            if (property == null || !SkinTextures.TEXTURES_PROPERTY.equals(property.getName())) {
                continue;
            }
            final String url = SkinTextures.textureUrlFromValue(property.getValue());
            if (url != null) {
                return url;
            }
        }
        return null;
    }
}
