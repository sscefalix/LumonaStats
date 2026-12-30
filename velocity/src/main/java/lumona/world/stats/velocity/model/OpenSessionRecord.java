package lumona.world.stats.velocity.model;

/**
 * Открытая сессия из таблицы {@code lumonastats_sessions} (для восстановления после сбоя).
 */
public record OpenSessionRecord(
    long id,
    String uuid,
    long joinedAt,
    long heartbeat,
    long durationSeconds
) {
}
