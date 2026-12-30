package lumona.world.stats.common.model;

/**
 * Полная статистика игрока для RPC-ответов и синхронизации.
 */
public record PlayerStats(
    String uuid,
    String player,
    String server,
    boolean online,
    long firstJoin,
    long lastSeen,
    long playtimeSeconds,
    int activeDays,
    int streak,
    int bestStreak,
    long blocksMined,
    long blocksPlaced,
    long deaths,
    long playerKills,
    long mobKills,
    double distanceMeters,
    int advancements,
    long revision
) {
}
