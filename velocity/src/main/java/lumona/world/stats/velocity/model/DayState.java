package lumona.world.stats.velocity.model;

/**
 * Состояние активных дней и серии посещений игрока.
 *
 * @param activeDays    количество уникальных активных дней
 * @param lastActiveDay номер последнего активного дня по Москве
 * @param streak        текущая серия дней
 * @param bestStreak    лучшая серия дней
 */
public record DayState(
    int activeDays,
    int lastActiveDay,
    int streak,
    int bestStreak
) {

    public static final DayState EMPTY = new DayState(0, 0, 0, 0);
}
