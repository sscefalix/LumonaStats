package lumona.world.stats.paper.service;

import lumona.world.stats.common.model.PlayerStats;
import lumona.world.stats.paper.model.AdvancementEntry;
import lumona.world.stats.paper.model.AdvancementInsertResult;
import lumona.world.stats.paper.model.CounterDelta;
import lumona.world.stats.paper.model.CounterType;
import lumona.world.stats.paper.model.FlushResult;
import lumona.world.stats.paper.model.PlayerFlush;
import lumona.world.stats.paper.storage.StatsStore;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Сервис накопления и батч-записи игровых счётчиков.
 * <p>
 * Не зависит от Bukkit: слушатели передают примитивы (UUID, ник, тип счётчика,
 * приращение, ID достижения). Состояние хранится в полях экземпляра
 * ({@link ConcurrentHashMap}), а не в статических полях. Обработчики событий
 * выполняют O(1)-операции, синхронного SQL нет: запись идёт через
 * {@link StatsStore} асинхронными future.
 * <p>
 * Во время {@link #flush()} накопленные дельты атомарно снимаются и обнуляются
 * в состоянии игрока; события, пришедшие во время записи, попадают в следующую
 * дельту и не теряются. При ошибке записи снятые дельты возвращаются в очередь
 * для повтора на следующем flush.
 */
public final class StatsCollectionService {

    private final StatsStore store;
    private final Logger logger;
    private final LongSupplier clock;
    private final ConcurrentHashMap<UUID, PlayerState> states = new ConcurrentHashMap<>();
    private final AtomicBoolean flushing = new AtomicBoolean(false);

    public StatsCollectionService(final StatsStore store, final Logger logger) {
        this(store, logger, System::currentTimeMillis);
    }

    public StatsCollectionService(final StatsStore store, final Logger logger, final LongSupplier clock) {
        this.store = Objects.requireNonNull(store, "store");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * @return {@code true}, если PostgreSQL доступен и сбор активен
     */
    public boolean isAvailable() {
        return store.available();
    }

    /**
     * Добавляет приращение игрового счётчика в память (O(1)).
     * Если хранилище недоступно или приращение не положительное — игнорируется.
     */
    public void addCounter(final UUID uuid, final String playerName, final CounterType type, final long amount) {
        if (uuid == null || type == null || amount <= 0L || !store.available()) {
            return;
        }
        state(uuid).addCounter(type, amount, normalizeName(playerName));
    }

    /**
     * Регистрирует полученное достижение. Повторный ID для того же игрока
     * в рамках текущего включения игнорируется.
     *
     * @return {@code true}, если достижение принято в очередь
     */
    public boolean recordAdvancement(final UUID uuid, final String playerName, final String advancementId) {
        if (uuid == null || advancementId == null || advancementId.isBlank() || !store.available()) {
            return false;
        }
        return state(uuid).addAdvancement(advancementId, clock.getAsLong(), normalizeName(playerName));
    }

    /**
     * Запускает асинхронную запись накопленных дельт.
     *
     * @return future с итогом flush (never fails: ошибки отражаются в результате и логе)
     */
    public CompletableFuture<FlushResult> flush() {
        if (!store.available()) {
            return CompletableFuture.completedFuture(FlushResult.unavailableResult());
        }
        if (!flushing.compareAndSet(false, true)) {
            return CompletableFuture.completedFuture(FlushResult.skippedResult());
        }

        final List<PlayerFlush> snapshots;
        try {
            snapshots = snapshotAll();
        } catch (final RuntimeException e) {
            flushing.set(false);
            logger.log(Level.WARNING, "Не удалось подготовить снимок статистики LumonaStats для flush", e);
            return CompletableFuture.completedFuture(FlushResult.empty());
        }
        if (snapshots.isEmpty()) {
            flushing.set(false);
            return CompletableFuture.completedFuture(FlushResult.empty());
        }

        final long now = clock.getAsLong();
        final AtomicInteger processed = new AtomicInteger();
        final AtomicInteger advancements = new AtomicInteger();
        final AtomicInteger failed = new AtomicInteger();
        final AtomicReference<Throwable> lastError = new AtomicReference<>();

        CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
        for (final PlayerFlush snapshot : snapshots) {
            chain = chain.thenCompose(ignored -> flushSingle(snapshot, now))
                .thenAccept(outcome -> {
                    processed.incrementAndGet();
                    advancements.addAndGet(outcome.advancements());
                    if (outcome.failed()) {
                        failed.incrementAndGet();
                        if (outcome.error() != null) {
                            lastError.compareAndSet(null, outcome.error());
                        }
                    }
                });
        }

        final CompletableFuture<FlushResult> resultFuture = chain.handle((ignored, error) -> {
            if (error != null) {
                failed.incrementAndGet();
                lastError.compareAndSet(null, unwrap(error));
            }
            return new FlushResult(processed.get(), advancements.get(), failed.get(), false, false);
        });

        return resultFuture.whenComplete((result, error) -> {
            flushing.set(false);
            if (failed.get() > 0) {
                logger.log(Level.WARNING, "Не удалось записать статистику LumonaStats для " + failed.get()
                    + " игрок(ов); данные остаются в очереди (" + queueSize()
                    + ") и будут повторены на следующем flush.", lastError.get());
            }
        });
    }

    /**
     * @return число игроков с несохранёнными дельтами/достижениями
     */
    public int queueSize() {
        int count = 0;
        for (final PlayerState state : states.values()) {
            if (state.hasPending()) {
                count++;
            }
        }
        return count;
    }

    /**
     * @return суммарное число достижений, ожидающих вставки
     */
    public long pendingAdvancements() {
        long count = 0L;
        for (final PlayerState state : states.values()) {
            count += state.pendingAdvancementCount();
        }
        return count;
    }

    /**
     * Сбрасывает всё накопленное в памяти для игрока (счётчики, ожидающие
     * достижения и множество уже учтённых ID).
     */
    public void resetCounters(final UUID uuid) {
        if (uuid != null) {
            states.remove(uuid);
        }
    }

    /**
     * Ищет игрока по нику без учёта регистра (асинхронно, через хранилище).
     */
    public CompletableFuture<Optional<PlayerStats>> findPlayer(final String playerName) {
        if (!store.available()) {
            return CompletableFuture.failedFuture(new IllegalStateException("PostgreSQL LumonaStats недоступен"));
        }
        try {
            final CompletableFuture<Optional<PlayerStats>> future =
                store.findPlayer(playerName == null ? "" : playerName.trim());
            if (future == null) {
                return CompletableFuture.failedFuture(new IllegalStateException("StatsStore вернул null"));
            }
            return future.thenApply(result -> result == null ? Optional.empty() : result);
        } catch (final RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    /**
     * Сбрасывает игровые счётчики и достижения игрока в БД и в памяти,
     * пишет запись аудита в лог.
     *
     * @return UUID сброшенного игрока или пустой Optional, если игрок не найден
     */
    public CompletableFuture<Optional<UUID>> resetPlayer(
        final String playerName,
        final String actor,
        final long at
    ) {
        if (!store.available()) {
            return CompletableFuture.failedFuture(new IllegalStateException("PostgreSQL LumonaStats недоступен"));
        }
        final String target = playerName == null ? "" : playerName.trim();
        final CompletableFuture<Optional<UUID>> future;
        try {
            future = store.resetPlayer(target, at);
        } catch (final RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
        if (future == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("StatsStore вернул null"));
        }
        return future.thenApply(result -> {
            final Optional<UUID> fromDatabase = result == null ? Optional.empty() : result;
            if (fromDatabase.isPresent()) {
                resetCounters(fromDatabase.get());
                logResetAudit(target, fromDatabase.get(), actor);
                return fromDatabase;
            }
            final Optional<UUID> fromMemory = findStateByName(target);
            if (fromMemory.isPresent()) {
                resetCounters(fromMemory.get());
                logResetAudit(target, fromMemory.get(), actor);
            }
            return fromMemory;
        });
    }

    private void logResetAudit(final String target, final UUID uuid, final String actor) {
        logger.info("[audit] Сброс игровых счётчиков и достижений игрока " + target
            + " (uuid=" + uuid + ") выполнил " + (actor == null || actor.isBlank() ? "unknown" : actor));
    }

    private Optional<UUID> findStateByName(final String target) {
        if (target.isEmpty()) {
            return Optional.empty();
        }
        for (final Map.Entry<UUID, PlayerState> entry : states.entrySet()) {
            if (entry.getValue().playerName().equalsIgnoreCase(target)) {
                return Optional.of(entry.getKey());
            }
        }
        return Optional.empty();
    }

    private PlayerState state(final UUID uuid) {
        return states.computeIfAbsent(uuid, ignored -> new PlayerState());
    }

    private List<PlayerFlush> snapshotAll() {
        final List<PlayerFlush> snapshots = new ArrayList<>();
        for (final Map.Entry<UUID, PlayerState> entry : states.entrySet()) {
            final PlayerFlush snapshot = entry.getValue().snapshot(entry.getKey());
            if (snapshot != null) {
                snapshots.add(snapshot);
            }
        }
        return snapshots;
    }

    private CompletableFuture<PlayerOutcome> flushSingle(final PlayerFlush flush, final long now) {
        final AtomicBoolean countersRestored = new AtomicBoolean(false);
        final AtomicReference<CounterDelta> restoreAmount = new AtomicReference<>(flush.counters());

        final CompletableFuture<AdvancementInsertResult> advFuture;
        try {
            advFuture = insertAdvancements(flush);
        } catch (final RuntimeException e) {
            restoreAdvancements(flush.uuid(), flush.advancements());
            restoreCountersOnce(flush.uuid(), restoreAmount.get(), countersRestored);
            return CompletableFuture.completedFuture(new PlayerOutcome(0, true, e));
        }

        return advFuture.thenCompose(advResult -> {
            if (!advResult.failed().isEmpty()) {
                restoreAdvancements(flush.uuid(), advResult.failed());
            }
            final CounterDelta counters = flush.counters()
                .withAdvancements(flush.counters().advancements() + advResult.inserted());
            final boolean advFailed = !advResult.failed().isEmpty();
            final Throwable advError = advResult.error();
            if (counters.isEmpty()) {
                return CompletableFuture.completedFuture(
                    new PlayerOutcome(advResult.inserted(), advFailed, advError));
            }
            restoreAmount.set(counters);

            final CompletableFuture<Void> applyFuture;
            try {
                applyFuture = applyDeltas(flush, counters, now);
            } catch (final RuntimeException e) {
                restoreCountersOnce(flush.uuid(), counters, countersRestored);
                return CompletableFuture.completedFuture(
                    new PlayerOutcome(advResult.inserted(), true, e));
            }
            return applyFuture.handle((ignored, error) -> {
                if (error != null) {
                    restoreCountersOnce(flush.uuid(), counters, countersRestored);
                    return new PlayerOutcome(advResult.inserted(), true, unwrap(error));
                }
                return new PlayerOutcome(advResult.inserted(), advFailed, advError);
            });
        }).exceptionally(error -> {
            restoreCountersOnce(flush.uuid(), restoreAmount.get(), countersRestored);
            return new PlayerOutcome(0, true, unwrap(error));
        });
    }

    private CompletableFuture<AdvancementInsertResult> insertAdvancements(final PlayerFlush flush) {
        final List<AdvancementEntry> entries = flush.advancements();
        if (entries.isEmpty()) {
            return CompletableFuture.completedFuture(AdvancementInsertResult.empty());
        }
        try {
            final CompletableFuture<AdvancementInsertResult> future =
                store.insertAdvancements(flush.uuid(), entries);
            if (future == null) {
                return CompletableFuture.completedFuture(AdvancementInsertResult.failure(
                    entries, new IllegalStateException("StatsStore вернул null")));
            }
            return future.handle((result, error) -> {
                if (error != null) {
                    return AdvancementInsertResult.failure(entries, unwrap(error));
                }
                if (result == null) {
                    return AdvancementInsertResult.failure(
                        entries, new IllegalStateException("StatsStore вернул null"));
                }
                return result;
            });
        } catch (final RuntimeException e) {
            return CompletableFuture.completedFuture(AdvancementInsertResult.failure(entries, e));
        }
    }

    private CompletableFuture<Void> applyDeltas(final PlayerFlush flush, final CounterDelta counters, final long now) {
        final CompletableFuture<Void> future = store.applyDeltas(flush.uuid(), flush.playerName(), counters, now);
        if (future == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("StatsStore вернул null"));
        }
        return future;
    }

    private void restoreCountersOnce(final UUID uuid, final CounterDelta delta, final AtomicBoolean restored) {
        if (delta == null || delta.isEmpty()) {
            return;
        }
        if (restored.compareAndSet(false, true)) {
            state(uuid).addCounters(delta);
        }
    }

    private void restoreAdvancements(final UUID uuid, final List<AdvancementEntry> entries) {
        if (entries != null && !entries.isEmpty()) {
            state(uuid).restoreAdvancements(entries);
        }
    }

    private static String normalizeName(final String playerName) {
        return playerName == null ? "" : playerName.trim();
    }

    private static Throwable unwrap(final Throwable error) {
        Throwable current = error;
        while ((current instanceof CompletionException || current instanceof ExecutionException)
            && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private record PlayerOutcome(int advancements, boolean failed, Throwable error) {
    }

    /**
     * Изменяемое состояние одного игрока; все обращения синхронизированы,
     * чтобы снимок и события во время flush не теряли приращения.
     */
    private static final class PlayerState {

        private long blocksMined;
        private long blocksPlaced;
        private long deaths;
        private long playerKills;
        private long mobKills;
        private long distanceCm;
        private long advancements;
        private String playerName = "";
        private final LinkedHashMap<String, AdvancementEntry> pendingAdvancements = new LinkedHashMap<>();
        private final Set<String> seenAdvancements = new HashSet<>();

        synchronized void addCounter(final CounterType type, final long amount, final String name) {
            if (!name.isEmpty()) {
                playerName = name;
            }
            switch (type) {
                case BLOCKS_MINED -> blocksMined += amount;
                case BLOCKS_PLACED -> blocksPlaced += amount;
                case DEATHS -> deaths += amount;
                case PLAYER_KILLS -> playerKills += amount;
                case MOB_KILLS -> mobKills += amount;
                case DISTANCE_CM -> distanceCm += amount;
            }
        }

        synchronized boolean addAdvancement(final String advancementId, final long at, final String name) {
            if (!name.isEmpty()) {
                playerName = name;
            }
            if (!seenAdvancements.add(advancementId)) {
                return false;
            }
            pendingAdvancements.put(advancementId, new AdvancementEntry(advancementId, at));
            return true;
        }

        synchronized void addCounters(final CounterDelta delta) {
            blocksMined += delta.blocksMined();
            blocksPlaced += delta.blocksPlaced();
            deaths += delta.deaths();
            playerKills += delta.playerKills();
            mobKills += delta.mobKills();
            distanceCm += delta.distanceCm();
            advancements += delta.advancements();
        }

        synchronized void restoreAdvancements(final List<AdvancementEntry> entries) {
            for (final AdvancementEntry entry : entries) {
                if (entry == null || entry.advancementId() == null) {
                    continue;
                }
                seenAdvancements.add(entry.advancementId());
                pendingAdvancements.putIfAbsent(entry.advancementId(), entry);
            }
        }

        synchronized PlayerFlush snapshot(final UUID uuid) {
            final boolean hasCounters = blocksMined != 0L || blocksPlaced != 0L || deaths != 0L
                || playerKills != 0L || mobKills != 0L || distanceCm != 0L || advancements != 0L;
            if (!hasCounters && pendingAdvancements.isEmpty()) {
                return null;
            }
            final CounterDelta counters = new CounterDelta(
                blocksMined, blocksPlaced, deaths, playerKills, mobKills, distanceCm, advancements);
            blocksMined = 0L;
            blocksPlaced = 0L;
            deaths = 0L;
            playerKills = 0L;
            mobKills = 0L;
            distanceCm = 0L;
            advancements = 0L;
            final List<AdvancementEntry> entries = pendingAdvancements.isEmpty()
                ? List.of()
                : List.copyOf(pendingAdvancements.values());
            pendingAdvancements.clear();
            return new PlayerFlush(uuid, playerName, counters, entries);
        }

        synchronized boolean hasPending() {
            return blocksMined != 0L || blocksPlaced != 0L || deaths != 0L
                || playerKills != 0L || mobKills != 0L || distanceCm != 0L
                || advancements != 0L || !pendingAdvancements.isEmpty();
        }

        synchronized int pendingAdvancementCount() {
            return pendingAdvancements.size();
        }

        synchronized String playerName() {
            return playerName;
        }
    }
}
