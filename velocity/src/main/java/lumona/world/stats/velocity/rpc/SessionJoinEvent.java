package lumona.world.stats.velocity.rpc;

import lumona.world.enginevelocity.api.integration.RedisChannel;
import lumona.world.enginevelocity.api.integration.RedisEvent;

/**
 * Событие входа игрока на прокси (уведомление для UI/кэша).
 */
@RedisChannel("events/session/join")
public record SessionJoinEvent(
    String uuid,
    String player,
    String server,
    long at
) implements RedisEvent {
}
