package lumona.world.stats.velocity.model;

/**
 * Данные для открытия новой сессии игрока.
 *
 * @param uuid      UUID игрока в каноническом нижнем регистре
 * @param player    ник игрока
 * @param server    начальный backend-сервер (может быть пустым)
 * @param at        момент входа, epoch ms
 * @param firstJoin первый вход игрока (минимум из известного и текущего), epoch ms
 * @param day       пересчитанное состояние дней и серии
 */
public record JoinData(
    String uuid,
    String player,
    String server,
    long at,
    long firstJoin,
    DayState day
) {
}
