package lumona.world.stats.paper.storage;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatsSqlTest {

    @Test
    void upsertSqlSurvivesEngineTableRewriter() throws Exception {
        final String rewritten = rewrite(StatsSql.UPSERT_PLAYER);

        assertTrue(rewritten.contains("INSERT INTO lumonastats_players AS p"));
        assertTrue(rewritten.contains("ON CONFLICT (uuid) DO UPDATE/*lumonastats*/ SET"));
        assertFalse(rewritten.contains("lumonastats_SET"));
        assertTrue(rewritten.contains("blocks_mined = p.blocks_mined + EXCLUDED.blocks_mined"));
        assertTrue(rewritten.contains("advancements = p.advancements + EXCLUDED.advancements"));
        assertTrue(rewritten.contains("revision = p.revision + 1"));
        assertTrue(rewritten.contains("updated_at = EXCLUDED.updated_at"));
        assertTrue(rewritten.contains("CASE WHEN EXCLUDED.player <> '' THEN EXCLUDED.player ELSE p.player END"));
        // Колонки Velocity не должны упоминаться в upsert Paper-модуля.
        assertFalse(StatsSql.UPSERT_PLAYER.contains("server"));
        assertFalse(StatsSql.UPSERT_PLAYER.contains("online"));
        assertFalse(StatsSql.UPSERT_PLAYER.contains("playtime_seconds"));
        assertFalse(StatsSql.UPSERT_PLAYER.contains("streak"));
    }

    @Test
    void allStatementsAreNamespacedAndRewriterSafe() throws Exception {
        assertTrue(rewrite(StatsSql.INSERT_ADVANCEMENT)
            .contains("INSERT INTO lumonastats_advancements (uuid, advancement_id, at)"));
        assertTrue(rewrite(StatsSql.INSERT_ADVANCEMENT)
            .contains("ON CONFLICT (uuid, advancement_id) DO NOTHING"));
        assertTrue(rewrite(StatsSql.INSERT_CHANGE)
            .contains("INSERT INTO lumonastats_changes (uuid, changed_at) VALUES (?, ?)"));

        final String find = rewrite(StatsSql.FIND_PLAYER);
        assertTrue(find.contains("FROM lumonastats_players WHERE lower(player) = lower(?)"));
        assertFalse(find.contains("lumonastats_lumonastats"));
        assertTrue(find.contains("distance_cm"));

        final String findUuid = rewrite(StatsSql.FIND_UUID_BY_NAME);
        assertTrue(findUuid.startsWith("SELECT uuid FROM lumonastats_players "));

        final String reset = rewrite(StatsSql.RESET_PLAYER);
        assertTrue(reset.startsWith("UPDATE lumonastats_players SET "));
        assertTrue(reset.contains("advancements = 0"));
        assertTrue(reset.contains("revision = revision + 1"));
        assertTrue(reset.contains("updated_at = ? WHERE uuid = ?"));

        assertTrue(rewrite(StatsSql.DELETE_ADVANCEMENTS)
            .startsWith("DELETE FROM lumonastats_advancements WHERE uuid = ?"));
    }

    @Test
    void schemaDefinitionsAndIndexesMatchContract() throws Exception {
        for (final String column : List.of(
            "uuid", "player", "server", "online", "first_join", "last_seen", "heartbeat",
            "playtime_seconds", "active_days", "last_active_day", "streak", "best_streak",
            "blocks_mined", "blocks_placed", "deaths", "player_kills", "mob_kills",
            "distance_cm", "advancements", "revision", "updated_at"
        )) {
            assertTrue(StatsSql.PLAYERS_COLUMNS.contains(column + " "), "players." + column);
        }
        assertTrue(StatsSql.PLAYERS_COLUMNS.contains("uuid VARCHAR(36) PRIMARY KEY"));
        assertTrue(StatsSql.PLAYERS_COLUMNS.contains("online BOOLEAN NOT NULL DEFAULT FALSE"));
        assertTrue(StatsSql.PLAYERS_COLUMNS.contains("advancements INT NOT NULL DEFAULT 0"));
        assertTrue(StatsSql.PLAYERS_COLUMNS.contains("revision BIGINT NOT NULL DEFAULT 0"));
        assertTrue(StatsSql.PLAYERS_COLUMNS.contains("updated_at BIGINT NOT NULL DEFAULT 0"));

        for (final String column : List.of(
            "id", "uuid", "player", "server", "joined_at", "left_at", "heartbeat",
            "duration_seconds", "close_reason"
        )) {
            assertTrue(StatsSql.SESSIONS_COLUMNS.contains(column + " "), "sessions." + column);
        }
        assertTrue(StatsSql.SESSIONS_COLUMNS.contains("id BIGSERIAL PRIMARY KEY"));
        assertTrue(StatsSql.SESSIONS_COLUMNS.contains("left_at BIGINT NULL"));

        assertTrue(StatsSql.CHANGES_COLUMNS.contains("seq BIGSERIAL PRIMARY KEY"));
        assertTrue(StatsSql.CHANGES_COLUMNS.contains("changed_at BIGINT NOT NULL"));

        assertTrue(StatsSql.ADVANCEMENTS_COLUMNS.contains("advancement_id VARCHAR(255) NOT NULL"));
        assertTrue(StatsSql.ADVANCEMENTS_COLUMNS.contains("PRIMARY KEY (uuid, advancement_id)"));

        final List<String> indexes = StatsSql.indexStatements(
            "lumonastats", "lumonastats_players", "lumonastats_sessions", "lumonastats_changes");
        assertEquals(15, indexes.size());
        for (final String indexSql : indexes) {
            assertTrue(indexSql.startsWith("CREATE INDEX IF NOT EXISTS lumonastats_"),
                "индекс должен иметь префикс lumonastats: " + indexSql);
            assertFalse(indexSql.contains("\""));
            assertFalse(indexSql.toUpperCase().contains(" WITH "));
            // Индексы уже содержат полные имена таблиц, переписчик не должен их менять.
            assertEquals(indexSql, rewrite(indexSql));
        }
        assertTrue(indexes.contains(
            "CREATE INDEX IF NOT EXISTS lumonastats_players_lower_player "
                + "ON lumonastats_players (lower(player))"));
        assertTrue(indexes.contains(
            "CREATE INDEX IF NOT EXISTS lumonastats_sessions_left_at_heartbeat "
                + "ON lumonastats_sessions (left_at, heartbeat)"));
        assertTrue(indexes.contains(
            "CREATE INDEX IF NOT EXISTS lumonastats_changes_changed_at "
                + "ON lumonastats_changes (changed_at)"));
        assertTrue(indexes.stream().anyMatch(sql ->
            sql.contains("lumonastats_players_distance_cm") && sql.endsWith("ON lumonastats_players (distance_cm)")));
    }

    private static String rewrite(final String sql) throws Exception {
        final Class<?> type = Class.forName("lumona.world.engine.api.storage.SqlStorage");
        final Method method = type.getDeclaredMethod("namespaceTables", String.class, String.class);
        method.setAccessible(true);
        return (String) method.invoke(null, sql, "lumonastats");
    }
}
