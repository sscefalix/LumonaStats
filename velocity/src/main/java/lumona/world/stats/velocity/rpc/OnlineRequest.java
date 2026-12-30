package lumona.world.stats.velocity.rpc;

import lumona.world.enginevelocity.api.integration.RedisChannel;
import lumona.world.enginevelocity.api.integration.RedisRequest;

/**
 * RPC-запрос текущего онлайна прокси.
 */
@RedisChannel("request/stats/online")
public record OnlineRequest() implements RedisRequest {
}
