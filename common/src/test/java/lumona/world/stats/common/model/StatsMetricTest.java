package lumona.world.stats.common.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class StatsMetricTest {

    @Test
    void findsMetricCaseInsensitively() {
        assertEquals(StatsMetric.PLAYTIME, StatsMetric.fromKey("playtime").orElseThrow());
        assertEquals(StatsMetric.PLAYER_KILLS, StatsMetric.fromKey(" Player_Kills ").orElseThrow());
        assertEquals(StatsMetric.DISTANCE, StatsMetric.fromKey("DISTANCE").orElseThrow());
    }

    @Test
    void returnsEmptyForUnknownMetric() {
        assertTrue(StatsMetric.fromKey("unknown").isEmpty());
        assertTrue(StatsMetric.fromKey(null).isEmpty());
    }

    @Test
    void mapsColumnsAndMultipliers() {
        assertEquals("playtime_seconds", StatsMetric.PLAYTIME.column());
        assertEquals("best_streak", StatsMetric.STREAK.column());
        assertEquals("distance_cm", StatsMetric.DISTANCE.column());
        assertEquals(0.01, StatsMetric.DISTANCE.multiplier());
    }
}
