package lumona.world.stats.velocity.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class SessionMathTest {

    @Test
    void durationFloorsToWholeSecondsAndNeverNegative() {
        assertEquals(65L, SessionMath.durationSeconds(100_000L, 165_900L));
        assertEquals(0L, SessionMath.durationSeconds(100_000L, 100_999L));
        assertEquals(0L, SessionMath.durationSeconds(200_000L, 100_000L));
    }

    @Test
    void crashClosesAtHeartbeatOrJoinedAtWhenHeartbeatMissing() {
        assertEquals(160_000L, SessionMath.crashLeftAt(100_000L, 160_000L));
        assertEquals(100_000L, SessionMath.crashLeftAt(100_000L, 0L));
        assertEquals(60L, SessionMath.durationSeconds(100_000L, SessionMath.crashLeftAt(100_000L, 160_000L)));
        assertEquals(0L, SessionMath.durationSeconds(100_000L, SessionMath.crashLeftAt(100_000L, 0L)));
    }

    @Test
    void truncatesValuesToColumnLength() {
        assertEquals("", SessionMath.truncate(null, 5));
        assertEquals("abc", SessionMath.truncate("abc", 5));
        assertEquals("abcde", SessionMath.truncate("abcdefgh", 5));
    }
}
