package lumona.world.stats.velocity.rpc;

import lumona.world.enginevelocity.api.integration.RedisChannel;
import lumona.world.enginevelocity.api.integration.RedisRequest;

/**
 * RPC-запрос лидерборда по канонической метрике.
 */
@RedisChannel("request/stats/leaderboard")
public record LeaderboardRequest(
    String metric,
    int limit,
    int offset
) implements RedisRequest {
}
