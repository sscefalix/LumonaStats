package lumona.world.stats.paper.model;

/**
 * Чистые преобразования единиц статистики.
 */
public final class StatsUnits {

    private StatsUnits() {
    }

    /**
     * Переводит сантиметры в метры с округлением до 0.1.
     *
     * @param distanceCm расстояние в сантиметрах (как в колонке {@code distance_cm})
     * @return расстояние в метрах, округлённое до 0.1
     */
    public static double distanceMeters(final long distanceCm) {
        return Math.round(distanceCm / 10.0) / 10.0;
    }

    /**
     * Разница между новым и предыдущим значением статистики; отрицательные
     * и нулевые приращения игнорируются.
     *
     * @param previous предыдущее значение
     * @param current  новое значение
     * @return неотрицательная дельта в единицах статистики (для дистанции — см)
     */
    public static long nonNegativeDelta(final int previous, final int current) {
        final long delta = (long) current - (long) previous;
        return Math.max(0L, delta);
    }
}
