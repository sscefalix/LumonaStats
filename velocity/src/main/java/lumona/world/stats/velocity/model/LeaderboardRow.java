package lumona.world.stats.velocity.model;

/**
 * Строка выборки лидерборда: сырое значение колонки метрики (до перевода в единицы).
 */
public record LeaderboardRow(
    String uuid,
    String player,
    long value
) {
}
