package lumona.world.stats.velocity.model;

import lumona.world.stats.common.model.LeaderboardEntry;

import java.util.List;

/**
 * Готовая страница лидерборда с рангами и общим числом игроков.
 */
public record LeaderboardResult(
    List<LeaderboardEntry> entries,
    int total
) {
}
