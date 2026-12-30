package lumona.world.stats.velocity.model;

/**
 * Снимок открытой сессии игрока в памяти прокси.
 */
public record OpenSession(
    String uuid,
    String player,
    String server,
    long sessionId,
    long joinedAt,
    long heartbeat,
    long creditedSeconds
) {
}
