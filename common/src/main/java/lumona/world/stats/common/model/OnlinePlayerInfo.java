package lumona.world.stats.common.model;

/**
 * Игрок в снимке онлайна прокси.
 */
public record OnlinePlayerInfo(
    String uuid,
    String nickname,
    String skin,
    String server
) {
}
