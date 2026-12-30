package lumona.world.stats.velocity.model;

/**
 * Данные для закрытия сессии игрока.
 *
 * @param uuid            UUID игрока в каноническом нижнем регистре
 * @param sessionId       ID сессии в БД (0 — сессия не была сохранена)
 * @param leftAt          момент выхода, epoch ms
 * @param durationSeconds длительность сессии в секундах
 * @param reason          причина закрытия: {@code quit}, {@code shutdown}, {@code crash}, {@code reconnect}
 */
public record SessionClose(
    String uuid,
    long sessionId,
    long leftAt,
    long durationSeconds,
    String reason
) {
}
