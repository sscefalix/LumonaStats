package lumona.world.stats.velocity.util;

import lumona.world.stats.velocity.model.DayState;

/**
 * Чистая логика активных дней и серий посещений.
 */
public final class DayMath {

    private DayMath() {
    }

    /**
     * Засчитывает активность в указанный московский день.
     * <p>
     * Если этот день уже засчитан — состояние не меняется. Если предыдущий активный
     * день был вчера — серия растёт, иначе начинается новая серия с 1. Лучшая серия
     * никогда не уменьшается.
     *
     * @param current текущее состояние
     * @param day     номер календарного дня по Москве
     * @return новое состояние (может быть тем же экземпляром, если день уже засчитан)
     */
    public static DayState applyDay(final DayState current, final long day) {
        // activeDays == 0 означает «дней ещё не было»: даже день 0 (epoch) должен засчитаться
        if (current.activeDays() > 0 && current.lastActiveDay() == day) {
            return current;
        }
        final int activeDays = current.activeDays() + 1;
        final int streak = current.lastActiveDay() == day - 1 ? current.streak() + 1 : 1;
        final int bestStreak = Math.max(current.bestStreak(), streak);
        return new DayState(activeDays, (int) day, streak, bestStreak);
    }
}
