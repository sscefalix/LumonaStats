package lumona.world.stats.velocity.rpc;

import lumona.world.enginevelocity.api.integration.RedisResponse;
import lumona.world.stats.common.model.OnlinePlayerInfo;
import lumona.world.stats.common.model.ServerOnlineInfo;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * RPC-ответ онлайна прокси.
 */
public record OnlineResponse(
    int count,
    int max,
    List<OnlinePlayerInfo> players,
    List<ServerOnlineInfo> servers,
    @Nullable String error
) implements RedisResponse {

    public OnlineResponse {
        players = players == null ? List.of() : List.copyOf(players);
        servers = servers == null ? List.of() : List.copyOf(servers);
    }
}
