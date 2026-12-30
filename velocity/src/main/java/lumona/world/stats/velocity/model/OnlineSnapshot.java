package lumona.world.stats.velocity.model;

import lumona.world.stats.common.model.OnlinePlayerInfo;
import lumona.world.stats.common.model.ServerOnlineInfo;

import java.util.List;

/**
 * Снимок онлайна прокси: количество игроков, лимит слотов, игроки и агрегат по серверам.
 */
public record OnlineSnapshot(
    int count,
    int max,
    List<OnlinePlayerInfo> players,
    List<ServerOnlineInfo> servers
) {
}
