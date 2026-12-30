package lumona.world.stats.velocity.rpc;

import lumona.world.enginevelocity.api.integration.RedisResponse;
import lumona.world.stats.common.model.LeaderboardEntry;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * RPC-ответ лидерборда.
 */
public record LeaderboardResponse(
    String metric,
    List<LeaderboardEntry> entries,
    int total,
    @Nullable String error
) implements RedisResponse {

    public LeaderboardResponse {
        entries = entries == null ? List.of() : List.copyOf(entries);
    }
}
