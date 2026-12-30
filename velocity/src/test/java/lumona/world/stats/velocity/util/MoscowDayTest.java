package lumona.world.stats.velocity.util;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class MoscowDayTest {

    @Test
    void shiftsDayAtMoscowMidnight() {
        final long before = Instant.parse("2026-12-30T20:59:59Z").toEpochMilli();
        final long after = Instant.parse("2026-12-30T21:00:00Z").toEpochMilli();
        final long expectedBefore = Math.floorDiv(before + 10_800_000L, 86_400_000L);

        assertEquals(expectedBefore, MoscowDay.dayNumber(before));
        assertEquals(expectedBefore + 1, MoscowDay.dayNumber(after));
    }

    @Test
    void usesFixedUtcPlusThreeWithoutDst() {
        final long winter = Instant.parse("2026-01-15T21:00:00Z").toEpochMilli();
        final long summer = Instant.parse("2026-07-15T21:00:00Z").toEpochMilli();

        assertEquals(MoscowDay.dayNumber(winter), Math.floorDiv(winter + 10_800_000L, 86_400_000L));
        assertEquals(MoscowDay.dayNumber(summer), Math.floorDiv(summer + 10_800_000L, 86_400_000L));
        assertEquals(181L, MoscowDay.dayNumber(summer) - MoscowDay.dayNumber(winter));
    }
}
