package lumona.world.stats.velocity.service;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

final class SkinTexturesTest {

    @Test
    void extractsSkinUrlFromTexturesValueAndNormalizesMinecraftHost() {
        final String value = encode("{\"timestamp\":1,\"profileName\":\"Alex\","
            + "\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/abc123\"},"
            + "\"CAPE\":{\"url\":\"http://textures.minecraft.net/cape/cape1\"}}}");

        assertEquals("https://textures.minecraft.net/texture/abc123", SkinTextures.textureUrlFromValue(value));
    }

    @Test
    void returnsNullForMissingOrBrokenTextures() {
        assertNull(SkinTextures.textureUrlFromValue(null));
        assertNull(SkinTextures.textureUrlFromValue(""));
        assertNull(SkinTextures.textureUrlFromValue("!!!not-base64!!!"));
        assertNull(SkinTextures.textureUrlFromValue(encode("not json")));
        assertNull(SkinTextures.textureUrlFromValue(encode("{}")));
        assertNull(SkinTextures.textureUrlFromValue(encode("{\"textures\":[]}")));
        assertNull(SkinTextures.textureUrlFromValue(encode("{\"textures\":{\"CAPE\":{\"url\":\"http://textures.minecraft.net/cape/x\"}}}")));
        assertNull(SkinTextures.textureUrlFromValue(encode("{\"textures\":{\"SKIN\":{\"url\":\"javascript:alert(1)\"}}}")));
    }

    @Test
    void normalizesOnlyHttpAndHttpsUrls() {
        assertNull(SkinTextures.normalizeUrl(null));
        assertNull(SkinTextures.normalizeUrl("   "));
        assertNull(SkinTextures.normalizeUrl("javascript:alert(1)"));
        assertNull(SkinTextures.normalizeUrl("textures.minecraft.net/texture/abc"));
        assertEquals("https://textures.minecraft.net/texture/abc",
            SkinTextures.normalizeUrl("  http://textures.minecraft.net/texture/abc  "));
        assertEquals("https://textures.minecraft.net/texture/abc",
            SkinTextures.normalizeUrl("https://textures.minecraft.net/texture/abc"));
        assertEquals("http://cdn.example.com/skin.png",
            SkinTextures.normalizeUrl("http://cdn.example.com/skin.png"));
    }

    private static String encode(final String json) {
        return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}
