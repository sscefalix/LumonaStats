package lumona.world.stats.velocity.rpc;

import lumona.world.enginevelocity.api.integration.RedisResponse;
import lumona.world.stats.common.model.PlayerStats;
import org.jetbrains.annotations.Nullable;

/**
 * RPC-ответ статистики игрока.
 */
public record PlayerStatsResponse(
    boolean found,
    @Nullable PlayerStats stats,
    @Nullable String error
) implements RedisResponse {
}
