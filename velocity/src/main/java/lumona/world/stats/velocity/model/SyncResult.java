package lumona.world.stats.velocity.model;

import lumona.world.stats.common.model.PlayerStats;

import java.util.List;

/**
 * Страница синхронизации, готовая к отдаче по RPC.
 */
public record SyncResult(
    long cursor,
    boolean hasMore,
    List<PlayerStats> players
) {
}
