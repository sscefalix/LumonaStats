package lumona.world.stats.velocity.util;

import lumona.world.stats.velocity.model.DayState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

final class DayMathTest {

    @Test
    void countsFirstDayAndIgnoresRepeatedDay() {
        final DayState first = DayMath.applyDay(DayState.EMPTY, 100L);

        assertEquals(new DayState(1, 100, 1, 1), first);
        assertSame(first, DayMath.applyDay(first, 100L));
    }

    @Test
    void growsStreakOnConsecutiveDaysAndResetsAfterGapKeepingBest() {
        final DayState day100 = DayMath.applyDay(DayState.EMPTY, 100L);
        final DayState day101 = DayMath.applyDay(day100, 101L);
        final DayState day102 = DayMath.applyDay(day101, 102L);

        assertEquals(new DayState(2, 101, 2, 2), day101);
        assertEquals(new DayState(3, 102, 3, 3), day102);

        final DayState afterGap = DayMath.applyDay(day102, 105L);
        assertEquals(new DayState(4, 105, 1, 3), afterGap);

        final DayState nextAfterGap = DayMath.applyDay(afterGap, 106L);
        assertEquals(new DayState(5, 106, 2, 3), nextAfterGap);
    }

    @Test
    void firstDayAfterEmptyResetsBrokenStreakButCountsDay() {
        final DayState damaged = new DayState(7, 50, 5, 9);

        final DayState result = DayMath.applyDay(damaged, 100L);

        assertEquals(new DayState(8, 100, 1, 9), result);
    }
}
