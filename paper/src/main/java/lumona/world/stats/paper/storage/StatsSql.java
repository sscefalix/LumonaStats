package lumona.world.stats.paper.storage;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * SQL-шаблоны Paper-модуля LumonaStats (общая схема с Velocity-модулем).
 * <p>
 * Имена таблиц в сырых запросах пишутся без префикса — движок
 * ({@code SqlStorage}) сам подставляет namespace {@code lumonastats_}.
 * В {@code CREATE INDEX ... ON} используется полное имя из
 * {@code SqlTable#fullName()} (переписчик именах таблиц не трогает {@code ON}).
 * <p>
 * Важно: переписчик движка считает слово после {@code UPDATE} именем таблицы,
 * поэтому в {@code ON CONFLICT ... DO UPDATE SET} между {@code UPDATE} и
 * {@code SET} стоит комментарий, а цель обновления адресуется через псевдоним
 * {@code p} (иначе {@code players.col} не был бы переписан и стал бы ссылкой
 * на несуществующую таблицу {@code players}). Семантика upsert сохранена.
 */
final class StatsSql {

    private StatsSql() {
    }

    static final String PLAYERS_COLUMNS =
        "uuid VARCHAR(36) PRIMARY KEY, "
            + "player VARCHAR(32) NOT NULL DEFAULT '', "
            + "server VARCHAR(64) NOT NULL DEFAULT '', "
            + "online BOOLEAN NOT NULL DEFAULT FALSE, "
            + "first_join BIGINT NOT NULL DEFAULT 0, "
            + "last_seen BIGINT NOT NULL DEFAULT 0, "
            + "heartbeat BIGINT NOT NULL DEFAULT 0, "
            + "playtime_seconds BIGINT NOT NULL DEFAULT 0, "
            + "active_days INT NOT NULL DEFAULT 0, "
            + "last_active_day INT NOT NULL DEFAULT 0, "
            + "streak INT NOT NULL DEFAULT 0, "
            + "best_streak INT NOT NULL DEFAULT 0, "
            + "blocks_mined BIGINT NOT NULL DEFAULT 0, "
            + "blocks_placed BIGINT NOT NULL DEFAULT 0, "
            + "deaths BIGINT NOT NULL DEFAULT 0, "
            + "player_kills BIGINT NOT NULL DEFAULT 0, "
            + "mob_kills BIGINT NOT NULL DEFAULT 0, "
            + "distance_cm BIGINT NOT NULL DEFAULT 0, "
            + "advancements INT NOT NULL DEFAULT 0, "
            + "revision BIGINT NOT NULL DEFAULT 0, "
            + "updated_at BIGINT NOT NULL DEFAULT 0";

    static final String SESSIONS_COLUMNS =
        "id BIGSERIAL PRIMARY KEY, "
            + "uuid VARCHAR(36) NOT NULL, "
            + "player VARCHAR(32) NOT NULL DEFAULT '', "
            + "server VARCHAR(64) NOT NULL DEFAULT '', "
            + "joined_at BIGINT NOT NULL, "
            + "left_at BIGINT NULL, "
            + "heartbeat BIGINT NOT NULL DEFAULT 0, "
            + "duration_seconds BIGINT NOT NULL DEFAULT 0, "
            + "close_reason VARCHAR(16) NOT NULL DEFAULT ''";

    static final String CHANGES_COLUMNS =
        "seq BIGSERIAL PRIMARY KEY, "
            + "uuid VARCHAR(36) NOT NULL, "
            + "changed_at BIGINT NOT NULL";

    static final String ADVANCEMENTS_COLUMNS =
        "uuid VARCHAR(36) NOT NULL, "
            + "advancement_id VARCHAR(255) NOT NULL, "
            + "at BIGINT NOT NULL, "
            + "PRIMARY KEY (uuid, advancement_id)";

    /**
     * Атомарный инкремент только игровых колонок. Колонки Velocity не затрагиваются;
     * ник обновляется только непустым значением.
     */
    static final String UPSERT_PLAYER =
        "INSERT INTO players AS p ("
            + "uuid, player, blocks_mined, blocks_placed, deaths, player_kills, mob_kills, "
            + "distance_cm, advancements, revision, updated_at"
            + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?) "
            + "ON CONFLICT (uuid) DO UPDATE/*lumonastats*/ SET "
            + "player = CASE WHEN EXCLUDED.player <> '' THEN EXCLUDED.player ELSE p.player END, "
            + "blocks_mined = p.blocks_mined + EXCLUDED.blocks_mined, "
            + "blocks_placed = p.blocks_placed + EXCLUDED.blocks_placed, "
            + "deaths = p.deaths + EXCLUDED.deaths, "
            + "player_kills = p.player_kills + EXCLUDED.player_kills, "
            + "mob_kills = p.mob_kills + EXCLUDED.mob_kills, "
            + "distance_cm = p.distance_cm + EXCLUDED.distance_cm, "
            + "advancements = p.advancements + EXCLUDED.advancements, "
            + "revision = p.revision + 1, "
            + "updated_at = EXCLUDED.updated_at";

    static final String INSERT_ADVANCEMENT =
        "INSERT INTO advancements (uuid, advancement_id, at) VALUES (?, ?, ?) "
            + "ON CONFLICT (uuid, advancement_id) DO NOTHING";

    static final String INSERT_CHANGE =
        "INSERT INTO changes (uuid, changed_at) VALUES (?, ?)";

    static final String FIND_PLAYER =
        "SELECT uuid, player, server, online, first_join, last_seen, playtime_seconds, "
            + "active_days, streak, best_streak, blocks_mined, blocks_placed, deaths, "
            + "player_kills, mob_kills, distance_cm, advancements, revision "
            + "FROM players WHERE lower(player) = lower(?) "
            + "ORDER BY updated_at DESC LIMIT 1";

    static final String FIND_UUID_BY_NAME =
        "SELECT uuid FROM players WHERE lower(player) = lower(?) "
            + "ORDER BY updated_at DESC LIMIT 1";

    static final String RESET_PLAYER =
        "UPDATE players SET blocks_mined = 0, blocks_placed = 0, deaths = 0, "
            + "player_kills = 0, mob_kills = 0, distance_cm = 0, advancements = 0, "
            + "revision = revision + 1, updated_at = ? WHERE uuid = ?";

    static final String DELETE_ADVANCEMENTS =
        "DELETE FROM advancements WHERE uuid = ?";

    static final List<String> PLAYERS_LEADERBOARD_INDEX_COLUMNS = List.of(
        "playtime_seconds",
        "player_kills",
        "mob_kills",
        "deaths",
        "blocks_mined",
        "blocks_placed",
        "distance_cm",
        "active_days",
        "best_streak",
        "advancements"
    );

    /**
     * Собирает идемпотентные {@code CREATE INDEX IF NOT EXISTS} для всех таблиц схемы.
     *
     * @param namespace      namespace модуля (префикс имён индексов)
     * @param playersTable   полное имя таблицы players
     * @param sessionsTable  полное имя таблицы sessions
     * @param changesTable   полное имя таблицы changes
     * @return список DDL-запросов индексов
     */
    static List<String> indexStatements(
        final String namespace,
        final String playersTable,
        final String sessionsTable,
        final String changesTable
    ) {
        String prefix = namespace == null ? "" : namespace.trim().toLowerCase(Locale.ROOT);
        if (prefix.isEmpty()) {
            prefix = "lumonastats";
        }
        final String idxPrefix = prefix + "_";
        final List<String> statements = new ArrayList<>();
        statements.add(createIndex(idxPrefix + "players_lower_player", playersTable, "lower(player)"));
        for (final String column : PLAYERS_LEADERBOARD_INDEX_COLUMNS) {
            statements.add(createIndex(idxPrefix + "players_" + column, playersTable, column));
        }
        statements.add(createIndex(idxPrefix + "sessions_uuid_joined_at", sessionsTable, "uuid, joined_at"));
        statements.add(createIndex(idxPrefix + "sessions_left_at", sessionsTable, "left_at"));
        statements.add(createIndex(idxPrefix + "sessions_left_at_heartbeat", sessionsTable, "left_at, heartbeat"));
        statements.add(createIndex(idxPrefix + "changes_changed_at", changesTable, "changed_at"));
        return List.copyOf(statements);
    }

    static String createIndex(final String indexName, final String fullTableName, final String columnsExpression) {
        return "CREATE INDEX IF NOT EXISTS " + indexName + " ON " + fullTableName + " (" + columnsExpression + ")";
    }
}
