package lumona.world.stats.velocity.rpc;

import lumona.world.enginevelocity.api.integration.RedisChannel;
import lumona.world.enginevelocity.api.integration.RedisRequest;

/**
 * RPC-запрос статистики игрока по нику (без учёта регистра) или UUID.
 */
@RedisChannel("request/stats/player")
public record PlayerStatsRequest(String player) implements RedisRequest {
}
