package lumona.world.stats.paper.storage;

import lumona.world.engine.Lumona;
import lumona.world.engine.api.reload.Reloadable;
import lumona.world.engine.api.storage.SqlStorage;
import lumona.world.engine.api.storage.SqlTable;
import lumona.world.engine.api.storage.StorageManager;
import lumona.world.stats.common.model.PlayerStats;
import lumona.world.stats.paper.model.AdvancementEntry;
import lumona.world.stats.paper.model.AdvancementInsertResult;
import lumona.world.stats.paper.model.CounterDelta;
import lumona.world.stats.paper.model.StatsUnits;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * PostgreSQL-репозиторий Paper-модуля поверх {@code lumonastats-paper} namespace движка.
 * <p>
 * Все операции выполняются только асинхронными методами {@link SqlStorage}
 * и {@link SqlTable}. После {@code /engine reload} представление SQL-хранилища
 * запрашивается заново в {@link #reload()}, схема создаётся идемпотентно.
 */
public final class StatsPaperRepository implements StatsStore, Reloadable {

    private final Plugin module;
    private final Logger logger;
    private final AtomicLong generation = new AtomicLong();

    private volatile @Nullable SqlStorage sql;
    private volatile boolean schemaReady;
    private volatile CompletableFuture<Void> readyFuture = CompletableFuture.completedFuture(null);

    public StatsPaperRepository(final Plugin module) {
        this.module = module;
        this.logger = module.getLogger();
    }

    @Override
    public boolean available() {
        return sql != null && schemaReady;
    }

    /**
     * @return future, завершающийся после окончания текущей инициализации схемы
     */
    public CompletableFuture<Void> whenReady() {
        return readyFuture;
    }

    @Override
    public void reload() {
        final long currentGeneration = generation.incrementAndGet();
        schemaReady = false;

        SqlStorage resolved = null;
        try {
            final StorageManager storage = Lumona.require().storage();
            if (storage == null) {
                logger.severe("PostgreSQL недоступен (storage.sql выключен) — сбор статистики LumonaStats "
                    + "не активирован. Включите storage.sql в config.yml ядра и выполните /engine reload.");
            } else {
                resolved = storage.sql(module);
                if (resolved == null) {
                    logger.severe("PostgreSQL недоступен (storage.sql выключен) — сбор статистики LumonaStats "
                        + "не активирован. Включите storage.sql в config.yml ядра и выполните /engine reload.");
                }
            }
        } catch (final RuntimeException e) {
            logger.log(Level.SEVERE, "Не удалось получить SQL-хранилище LumonaStats — сбор статистики не активирован.", e);
        }
        sql = resolved;

        if (resolved == null) {
            readyFuture = CompletableFuture.completedFuture(null);
            return;
        }
        final SqlStorage active = resolved;

        final CompletableFuture<Void> init = initialize(active).handle((ignored, error) -> {
            if (generation.get() != currentGeneration) {
                return null; // устаревшая инициализация после повторного reload
            }
            if (error != null) {
                schemaReady = false;
                logger.log(Level.SEVERE, "Не удалось создать таблицы LumonaStats в PostgreSQL — "
                    + "сбор статистики не активирован. Проверьте права/доступ к БД и выполните /engine reload.",
                    unwrap(error));
            } else {
                schemaReady = true;
                logger.info("Таблицы LumonaStats готовы, сбор статистики активен (namespace: "
                    + active.namespace() + ").");
            }
            return null;
        });
        readyFuture = init;
    }

    @Override
    public CompletableFuture<Void> initialize() {
        final SqlStorage current = sql;
        if (current == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("PostgreSQL LumonaStats недоступен"));
        }
        return initialize(current);
    }

    private CompletableFuture<Void> initialize(final SqlStorage storage) {
        final SqlTable players = storage.table("players");
        final SqlTable sessions = storage.table("sessions");
        final SqlTable changes = storage.table("changes");
        final SqlTable advancements = storage.table("advancements");

        CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
        chain = chain.thenCompose(ignored -> players.createAsync(StatsSql.PLAYERS_COLUMNS));
        chain = chain.thenCompose(ignored -> sessions.createAsync(StatsSql.SESSIONS_COLUMNS));
        chain = chain.thenCompose(ignored -> changes.createAsync(StatsSql.CHANGES_COLUMNS));
        chain = chain.thenCompose(ignored -> advancements.createAsync(StatsSql.ADVANCEMENTS_COLUMNS));

        final List<String> indexes = StatsSql.indexStatements(
            storage.namespace(), players.fullName(), sessions.fullName(), changes.fullName());
        for (final String indexSql : indexes) {
            chain = chain.thenCompose(ignored ->
                storage.executeAsync(indexSql).thenApply(affected -> null));
        }
        return chain;
    }

    @Override
    public CompletableFuture<AdvancementInsertResult> insertAdvancements(
        final UUID uuid,
        final List<AdvancementEntry> advancements
    ) {
        if (advancements == null || advancements.isEmpty()) {
            return CompletableFuture.completedFuture(AdvancementInsertResult.empty());
        }
        final SqlStorage current;
        try {
            current = requireSql();
        } catch (final RuntimeException e) {
            return CompletableFuture.completedFuture(AdvancementInsertResult.failure(advancements, e));
        }
        final String playerUuid = uuid.toString();

        CompletableFuture<AdvancementInsertResult> chain =
            CompletableFuture.completedFuture(AdvancementInsertResult.empty());
        for (final AdvancementEntry entry : advancements) {
            chain = chain.thenCompose(acc -> {
                CompletableFuture<Integer> insert;
                try {
                    insert = current.executeAsync(
                        StatsSql.INSERT_ADVANCEMENT, playerUuid, entry.advancementId(), entry.at());
                } catch (final RuntimeException e) {
                    insert = CompletableFuture.failedFuture(e);
                }
                return insert.handle((changed, error) -> {
                    final List<AdvancementEntry> failed = new ArrayList<>(acc.failed());
                    Throwable lastError = acc.error();
                    int inserted = acc.inserted();
                    if (error != null) {
                        failed.add(entry);
                        lastError = unwrap(error);
                    } else if (changed != null && changed > 0) {
                        inserted++;
                    }
                    return new AdvancementInsertResult(inserted, failed, lastError);
                });
            });
        }
        return chain;
    }

    @Override
    public CompletableFuture<Void> applyDeltas(
        final UUID uuid,
        final String playerName,
        final CounterDelta delta,
        final long updatedAt
    ) {
        if (delta == null || delta.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        final SqlStorage current;
        try {
            current = requireSql();
        } catch (final RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
        final String playerUuid = uuid.toString();
        final String nick = playerName == null ? "" : playerName;
        final int advancements = (int) Math.min(Integer.MAX_VALUE, Math.max(0L, delta.advancements()));

        final CompletableFuture<Integer> upsert;
        try {
            upsert = current.executeAsync(
                StatsSql.UPSERT_PLAYER,
                playerUuid,
                nick,
                delta.blocksMined(),
                delta.blocksPlaced(),
                delta.deaths(),
                delta.playerKills(),
                delta.mobKills(),
                delta.distanceCm(),
                advancements,
                updatedAt
            );
        } catch (final RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }

        return upsert.thenCompose(affected -> {
            CompletableFuture<Integer> change;
            try {
                change = current.executeAsync(StatsSql.INSERT_CHANGE, playerUuid, updatedAt);
            } catch (final RuntimeException e) {
                logger.log(Level.WARNING, "Счётчики игрока записаны, но запись в changes не добавлена (uuid="
                    + playerUuid + ")", e);
                return CompletableFuture.completedFuture(null);
            }
            return change.handle((changed, error) -> {
                if (error != null) {
                    // Инкременты уже применены — не возвращаем дельты в очередь, чтобы не удвоить счётчики.
                    logger.log(Level.WARNING, "Счётчики игрока записаны, но запись в changes не добавлена (uuid="
                        + playerUuid + ")", unwrap(error));
                }
                return null;
            });
        });
    }

    @Override
    public CompletableFuture<Optional<PlayerStats>> findPlayer(final String playerName) {
        final SqlStorage current;
        try {
            current = requireSql();
        } catch (final RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
        final String name = playerName == null ? "" : playerName.trim();
        final CompletableFuture<PlayerStats> query;
        try {
            query = current.queryOneAsync(StatsSql.FIND_PLAYER, StatsPaperRepository::mapPlayerStats, name);
        } catch (final RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
        return query.thenApply(Optional::ofNullable);
    }

    @Override
    public CompletableFuture<Optional<UUID>> resetPlayer(final String playerName, final long updatedAt) {
        final SqlStorage current;
        try {
            current = requireSql();
        } catch (final RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
        final String name = playerName == null ? "" : playerName.trim();

        final CompletableFuture<String> uuidFuture;
        try {
            uuidFuture = current.queryOneAsync(
                StatsSql.FIND_UUID_BY_NAME, resultSet -> resultSet.getString("uuid"), name);
        } catch (final RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }

        return uuidFuture.thenCompose(uuid -> {
            if (uuid == null) {
                return CompletableFuture.completedFuture(Optional.<UUID>empty());
            }
            final CompletableFuture<Integer> reset;
            try {
                reset = current.executeAsync(StatsSql.RESET_PLAYER, updatedAt, uuid);
            } catch (final RuntimeException e) {
                return CompletableFuture.<Optional<UUID>>failedFuture(e);
            }
            return reset.thenCompose(ignored -> {
                final CompletableFuture<Integer> deleteAdvancements;
                try {
                    deleteAdvancements = current.executeAsync(StatsSql.DELETE_ADVANCEMENTS, uuid);
                } catch (final RuntimeException e) {
                    return CompletableFuture.<Optional<UUID>>failedFuture(e);
                }
                return deleteAdvancements.thenCompose(deleted -> {
                    final CompletableFuture<Integer> change;
                    try {
                        change = current.executeAsync(StatsSql.INSERT_CHANGE, uuid, updatedAt);
                    } catch (final RuntimeException e) {
                        return CompletableFuture.<Optional<UUID>>failedFuture(e);
                    }
                    return change.thenApply(changed -> {
                        try {
                            return Optional.of(UUID.fromString(uuid));
                        } catch (final IllegalArgumentException e) {
                            return Optional.<UUID>empty();
                        }
                    });
                });
            });
        });
    }

    private SqlStorage requireSql() {
        final SqlStorage current = sql;
        if (current == null || !schemaReady) {
            throw new IllegalStateException("PostgreSQL LumonaStats недоступен или схема не готова");
        }
        return current;
    }

    private static PlayerStats mapPlayerStats(final ResultSet resultSet) throws SQLException {
        final long distanceCm = resultSet.getLong("distance_cm");
        return new PlayerStats(
            resultSet.getString("uuid"),
            resultSet.getString("player"),
            resultSet.getString("server"),
            resultSet.getBoolean("online"),
            resultSet.getLong("first_join"),
            resultSet.getLong("last_seen"),
            resultSet.getLong("playtime_seconds"),
            resultSet.getInt("active_days"),
            resultSet.getInt("streak"),
            resultSet.getInt("best_streak"),
            resultSet.getLong("blocks_mined"),
            resultSet.getLong("blocks_placed"),
            resultSet.getLong("deaths"),
            resultSet.getLong("player_kills"),
            resultSet.getLong("mob_kills"),
            StatsUnits.distanceMeters(distanceCm),
            resultSet.getInt("advancements"),
            resultSet.getLong("revision")
        );
    }

    private static Throwable unwrap(final Throwable error) {
        Throwable current = error;
        while ((current instanceof CompletionException || current instanceof ExecutionException)
            && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }
}
