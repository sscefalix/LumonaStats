package lumona.world.stats.velocity.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PlayerQueryTest {

    @Test
    void parsesTrimmedNicknameCaseInsensitively() {
        final PlayerQuery query = PlayerQuery.parse("  Alex_01  ").orElseThrow();

        assertFalse(query.uuid());
        assertEquals("Alex_01", query.value());
    }

    @Test
    void parsesUppercaseUuidToCanonicalLowercase() {
        final PlayerQuery query = PlayerQuery.parse("550E8400-E29B-41D4-A716-446655440000").orElseThrow();

        assertTrue(query.uuid());
        assertEquals("550e8400-e29b-41d4-a716-446655440000", query.value());
    }

    @Test
    void rejectsEmptyLongAndMalformedQueries() {
        final List<String> invalid = List.of(
            "",
            "   ",
            "bad name",
            "name!",
            "550e8400-e29b-41d4-a716-44665544000z",
            "a".repeat(33),
            "a".repeat(37));
        for (final String raw : invalid) {
            assertTrue(PlayerQuery.parse(raw).isEmpty(), "должно быть отклонено: " + raw);
        }
        assertTrue(PlayerQuery.parse(null).isEmpty());
    }
}
