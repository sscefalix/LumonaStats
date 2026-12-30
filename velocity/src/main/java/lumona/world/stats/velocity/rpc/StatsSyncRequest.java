package lumona.world.stats.velocity.rpc;

import lumona.world.enginevelocity.api.integration.RedisChannel;
import lumona.world.enginevelocity.api.integration.RedisRequest;

/**
 * RPC-запрос инкрементальной синхронизации статистики.
 */
@RedisChannel("request/stats/sync")
public record StatsSyncRequest(
    long cursor,
    int limit
) implements RedisRequest {
}
