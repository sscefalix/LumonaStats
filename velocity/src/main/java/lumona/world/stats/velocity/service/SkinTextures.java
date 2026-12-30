package lumona.world.stats.velocity.service;

import lumona.world.enginevelocity.api.integration.Json;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

/**
 * Разбор свойства {@code textures} профиля Minecraft (base64-JSON) и нормализация
 * URL текстуры скина.
 */
public final class SkinTextures {

    /**
     * Имя свойства GameProfile с текстурами скина.
     */
    public static final String TEXTURES_PROPERTY = "textures";

    private static final String HTTP_MINECRAFT = "http://textures.minecraft.net/";
    private static final String HTTPS_MINECRAFT = "https://textures.minecraft.net/";
    private static final String HTTP_PREFIX = "http://";
    private static final String HTTPS_PREFIX = "https://";

    private SkinTextures() {
    }

    /**
     * Достаёт URL скина из значения свойства {@code textures}
     * ({@code {"textures":{"SKIN":{"url":"..."}}}}).
     *
     * @param base64Value значение свойства
     * @return нормализованный URL или {@code null}
     */
    public static @Nullable String textureUrlFromValue(final @Nullable String base64Value) {
        if (base64Value == null || base64Value.isBlank()) {
            return null;
        }
        final String json;
        try {
            json = new String(Base64.getDecoder().decode(base64Value.trim()), StandardCharsets.UTF_8);
        } catch (final IllegalArgumentException error) {
            return null;
        }
        final Map<String, Object> root = Json.parse(json);
        if (root == null) {
            return null;
        }
        final Object textures = root.get("textures");
        if (!(textures instanceof Map<?, ?> texturesMap)) {
            return null;
        }
        final Object skin = texturesMap.get("SKIN");
        if (!(skin instanceof Map<?, ?> skinMap)) {
            return null;
        }
        final Object url = skinMap.get("url");
        return url instanceof String rawUrl ? normalizeUrl(rawUrl) : null;
    }

    /**
     * Нормализует URL текстуры: обрезает пробелы, переводит
     * {@code http://textures.minecraft.net/...} на https и отбрасывает всё,
     * что не является http(s)-ссылкой.
     *
     * @param rawUrl исходный URL
     * @return нормализованный URL или {@code null}
     */
    public static @Nullable String normalizeUrl(final @Nullable String rawUrl) {
        if (rawUrl == null) {
            return null;
        }
        final String url = rawUrl.trim();
        if (url.isEmpty()) {
            return null;
        }
        if (url.startsWith(HTTP_MINECRAFT)) {
            return HTTPS_MINECRAFT + url.substring(HTTP_MINECRAFT.length());
        }
        if (url.startsWith(HTTPS_PREFIX) || url.startsWith(HTTP_PREFIX)) {
            return url;
        }
        return null;
    }
}
