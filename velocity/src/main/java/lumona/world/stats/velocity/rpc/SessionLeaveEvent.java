package lumona.world.stats.velocity.rpc;

import lumona.world.enginevelocity.api.integration.RedisChannel;
import lumona.world.enginevelocity.api.integration.RedisEvent;

/**
 * Событие выхода игрока с прокси (уведомление для UI/кэша).
 */
@RedisChannel("events/session/leave")
public record SessionLeaveEvent(
    String uuid,
    String player,
    String server,
    long at,
    long seconds
) implements RedisEvent {
}
