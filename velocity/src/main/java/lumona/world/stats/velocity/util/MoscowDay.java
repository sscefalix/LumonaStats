package lumona.world.stats.velocity.util;

/**
 * Календарные дни по Москве (Europe/Moscow, UTC+3 без перехода на летнее время).
 */
public final class MoscowDay {

    private static final long MOSCOW_OFFSET_MILLIS = 3L * 3600L * 1000L;
    private static final long DAY_MILLIS = 24L * 3600L * 1000L;

    private MoscowDay() {
    }

    /**
     * @param epochMillis момент времени, epoch ms UTC
     * @return номер календарного дня по Москве (дни от epoch)
     */
    public static long dayNumber(final long epochMillis) {
        return Math.floorDiv(epochMillis + MOSCOW_OFFSET_MILLIS, DAY_MILLIS);
    }
}
