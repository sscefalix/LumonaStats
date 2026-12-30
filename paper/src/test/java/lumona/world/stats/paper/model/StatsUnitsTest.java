package lumona.world.stats.paper.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StatsUnitsTest {

    @Test
    void distanceCmIsConvertedToMetersRoundedToTenth() {
        assertEquals(0.0, StatsUnits.distanceMeters(0L));
        assertEquals(1.0, StatsUnits.distanceMeters(100L));
        assertEquals(1.0, StatsUnits.distanceMeters(104L));
        assertEquals(1.1, StatsUnits.distanceMeters(105L));
        assertEquals(123.5, StatsUnits.distanceMeters(12345L));
    }

    @Test
    void statisticDeltaIgnoresNegativeAndZeroIncrements() {
        assertEquals(15L, StatsUnits.nonNegativeDelta(10, 25));
        assertEquals(0L, StatsUnits.nonNegativeDelta(25, 10));
        assertEquals(0L, StatsUnits.nonNegativeDelta(5, 5));
        assertEquals((long) Integer.MAX_VALUE, StatsUnits.nonNegativeDelta(0, Integer.MAX_VALUE));
        assertEquals(0L, StatsUnits.nonNegativeDelta(Integer.MAX_VALUE, 0));
    }
}
