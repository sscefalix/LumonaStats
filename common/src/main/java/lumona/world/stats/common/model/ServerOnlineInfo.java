package lumona.world.stats.common.model;

/**
 * Количество игроков на одном backend-сервере.
 */
public record ServerOnlineInfo(
    String name,
    int count
) {
}
