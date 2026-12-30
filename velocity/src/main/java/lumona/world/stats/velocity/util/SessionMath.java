package lumona.world.stats.velocity.util;

/**
 * Чистые вычисления длительности и восстановления сессий.
 */
public final class SessionMath {

    private SessionMath() {
    }

    /**
     * Длительность сессии в секундах (floor, не меньше нуля).
     */
    public static long durationSeconds(final long joinedAt, final long leftAt) {
        return Math.max(0L, leftAt - joinedAt) / 1000L;
    }

    /**
     * Момент закрытия зависшей сессии после сбоя: последний heartbeat, а если его не было —
     * момент входа.
     */
    public static long crashLeftAt(final long joinedAt, final long heartbeat) {
        return heartbeat > 0 ? heartbeat : joinedAt;
    }

    /**
     * Обрезает строку до допустимой длины колонки БД; {@code null} превращает в пустую строку.
     */
    public static String truncate(final String value, final int maxLength) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
