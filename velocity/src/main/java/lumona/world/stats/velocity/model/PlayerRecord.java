package lumona.world.stats.velocity.model;

/**
 * Полная запись игрока из таблицы {@code lumonastats_players}.
 */
public record PlayerRecord(
    String uuid,
    String player,
    String server,
    boolean online,
    long firstJoin,
    long lastSeen,
    long heartbeat,
    long playtimeSeconds,
    int activeDays,
    int lastActiveDay,
    int streak,
    int bestStreak,
    long blocksMined,
    long blocksPlaced,
    long deaths,
    long playerKills,
    long mobKills,
    long distanceCm,
    int advancements,
    long revision,
    long updatedAt
) {

    /**
     * @return состояние дней и серий игрока
     */
    public DayState dayState() {
        return new DayState(activeDays, lastActiveDay, streak, bestStreak);
    }
}
