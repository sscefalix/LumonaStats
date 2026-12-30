package lumona.world.stats.velocity.model;

import java.util.List;

/**
 * Страница инкрементальной синхронизации из хранилища.
 */
public record SyncBatch(
    long cursor,
    boolean hasMore,
    List<PlayerRecord> players
) {
}
