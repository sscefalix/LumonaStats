package lumona.world.stats.common.model;

/**
 * Строка лидерборда. {@code value} передаётся в единицах метрики.
 */
public record LeaderboardEntry(
    int rank,
    String uuid,
    String player,
    double value
) {
}
