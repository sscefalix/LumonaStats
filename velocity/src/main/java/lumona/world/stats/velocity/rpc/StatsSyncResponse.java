package lumona.world.stats.velocity.rpc;

import lumona.world.enginevelocity.api.integration.RedisResponse;
import lumona.world.stats.common.model.PlayerStats;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * RPC-ответ инкрементальной синхронизации статистики.
 */
public record StatsSyncResponse(
    long cursor,
    boolean hasMore,
    List<PlayerStats> players,
    @Nullable String error
) implements RedisResponse {

    public StatsSyncResponse {
        players = players == null ? List.of() : List.copyOf(players);
    }
}
