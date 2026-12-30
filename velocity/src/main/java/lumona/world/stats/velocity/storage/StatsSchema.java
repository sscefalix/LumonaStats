package lumona.world.stats.velocity.storage;

import lumona.world.enginevelocity.api.storage.SqlStorage;
import lumona.world.enginevelocity.api.storage.SqlTable;
import lumona.world.stats.common.model.StatsMetric;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Идемпотентная схема PostgreSQL модуля LumonaStats (общая с Paper-модулем).
 * <p>
 * Таблицы создаются через {@link SqlTable} (движок сам добавляет префикс
 * namespace), индексы — сырым SQL с полным именем таблицы после {@code ON},
 * потому что rewriter ядра не переписывает имена в этой позиции.
 */
final class StatsSchema {

    static final String PLAYER_COLUMNS = "uuid, player, server, online, first_join, last_seen, heartbeat, "
        + "playtime_seconds, active_days, last_active_day, streak, best_streak, blocks_mined, blocks_placed, deaths, "
        + "player_kills, mob_kills, distance_cm, advancements, revision, updated_at";

    private static final String PLAYERS_DEFINITION = "uuid VARCHAR(36) PRIMARY KEY, "
        + "player VARCHAR(32) NOT NULL DEFAULT '', server VARCHAR(64) NOT NULL DEFAULT '', "
        + "online BOOLEAN NOT NULL DEFAULT FALSE, first_join BIGINT NOT NULL DEFAULT 0, "
        + "last_seen BIGINT NOT NULL DEFAULT 0, heartbeat BIGINT NOT NULL DEFAULT 0, "
        + "playtime_seconds BIGINT NOT NULL DEFAULT 0, active_days INT NOT NULL DEFAULT 0, "
        + "last_active_day INT NOT NULL DEFAULT 0, streak INT NOT NULL DEFAULT 0, "
        + "best_streak INT NOT NULL DEFAULT 0, blocks_mined BIGINT NOT NULL DEFAULT 0, "
        + "blocks_placed BIGINT NOT NULL DEFAULT 0, deaths BIGINT NOT NULL DEFAULT 0, "
        + "player_kills BIGINT NOT NULL DEFAULT 0, mob_kills BIGINT NOT NULL DEFAULT 0, "
        + "distance_cm BIGINT NOT NULL DEFAULT 0, advancements INT NOT NULL DEFAULT 0, "
        + "revision BIGINT NOT NULL DEFAULT 0, updated_at BIGINT NOT NULL DEFAULT 0";

    private static final String SESSIONS_DEFINITION = "id BIGSERIAL PRIMARY KEY, "
        + "uuid VARCHAR(36) NOT NULL, player VARCHAR(32) NOT NULL DEFAULT '', "
        + "server VARCHAR(64) NOT NULL DEFAULT '', joined_at BIGINT NOT NULL, left_at BIGINT NULL, "
        + "heartbeat BIGINT NOT NULL DEFAULT 0, duration_seconds BIGINT NOT NULL DEFAULT 0, "
        + "close_reason VARCHAR(16) NOT NULL DEFAULT ''";

    private static final String CHANGES_DEFINITION = "seq BIGSERIAL PRIMARY KEY, "
        + "uuid VARCHAR(36) NOT NULL, changed_at BIGINT NOT NULL";

    private static final String ADVANCEMENTS_DEFINITION = "uuid VARCHAR(36) NOT NULL, "
        + "advancement_id VARCHAR(255) NOT NULL, at BIGINT NOT NULL, PRIMARY KEY (uuid, advancement_id)";

    private StatsSchema() {
    }

    static CompletableFuture<Void> initialize(final SqlStorage current) {
        final SqlTable players = current.table("players");
        final SqlTable sessions = current.table("sessions");
        final SqlTable changes = current.table("changes");
        final SqlTable advancements = current.table("advancements");
        return players.createAsync(PLAYERS_DEFINITION)
            .thenCompose(ignored -> sessions.createAsync(SESSIONS_DEFINITION))
            .thenCompose(ignored -> changes.createAsync(CHANGES_DEFINITION))
            .thenCompose(ignored -> advancements.createAsync(ADVANCEMENTS_DEFINITION))
            .thenCompose(ignored -> createIndexes(
                current, players.fullName(), sessions.fullName(), changes.fullName()));
    }

    private static CompletableFuture<Void> createIndexes(
        final SqlStorage current,
        final String playersTable,
        final String sessionsTable,
        final String changesTable
    ) {
        final List<String> statements = new ArrayList<>();
        statements.add("CREATE INDEX IF NOT EXISTS lumonastats_players_lower_player ON "
            + playersTable + " (lower(player))");
        for (final StatsMetric metric : StatsMetric.values()) {
            statements.add("CREATE INDEX IF NOT EXISTS lumonastats_players_" + metric.column() + " ON "
                + playersTable + " (" + metric.column() + ")");
        }
        statements.add("CREATE INDEX IF NOT EXISTS lumonastats_sessions_uuid_joined_at ON "
            + sessionsTable + " (uuid, joined_at)");
        statements.add("CREATE INDEX IF NOT EXISTS lumonastats_sessions_left_at ON "
            + sessionsTable + " (left_at)");
        statements.add("CREATE INDEX IF NOT EXISTS lumonastats_sessions_left_at_heartbeat ON "
            + sessionsTable + " (left_at, heartbeat)");
        statements.add("CREATE INDEX IF NOT EXISTS lumonastats_changes_changed_at ON "
            + changesTable + " (changed_at)");
        CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
        for (final String statement : statements) {
            chain = chain.thenCompose(ignored -> current.executeAsync(statement).thenApply(affected -> null));
        }
        return chain;
    }
}
