package lumona.world.stats.paper.service;

import lumona.world.stats.common.model.PlayerStats;
import lumona.world.stats.paper.model.AdvancementEntry;
import lumona.world.stats.paper.model.AdvancementInsertResult;
import lumona.world.stats.paper.model.CounterDelta;
import lumona.world.stats.paper.model.CounterType;
import lumona.world.stats.paper.model.FlushResult;
import lumona.world.stats.paper.storage.StatsStore;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatsCollectionServiceTest {

    private static final UUID PLAYER = UUID.fromString("11111111-2222-3333-4444-555555555555");

    @Test
    void accumulatesCountersAndFlushIsIdempotent() throws Exception {
        final FakeStatsStore store = new FakeStatsStore();
        final AtomicLong clock = new AtomicLong(1000L);
        final StatsCollectionService service = service(store, clock);

        service.addCounter(PLAYER, "Alice", CounterType.BLOCKS_MINED, 3);
        service.addCounter(PLAYER, "Alice", CounterType.BLOCKS_PLACED, 1);
        service.addCounter(PLAYER, "Alice", CounterType.DEATHS, 2);
        service.addCounter(PLAYER, "Alice", CounterType.PLAYER_KILLS, 1);
        service.addCounter(PLAYER, "Alice", CounterType.MOB_KILLS, 4);
        service.addCounter(PLAYER, "Alice", CounterType.DISTANCE_CM, 500);
        assertTrue(service.recordAdvancement(PLAYER, "Alice", "minecraft:story/root"));
        assertFalse(service.recordAdvancement(PLAYER, "Alice", "minecraft:story/root"));

        assertEquals(1, service.queueSize());
        assertEquals(1, service.pendingAdvancements());

        final FlushResult first = service.flush().get(2, TimeUnit.SECONDS);
        assertEquals(0, first.failed());
        assertFalse(first.skipped());
        assertFalse(first.unavailable());
        assertEquals(1, first.players());
        assertEquals(1, first.advancements());
        assertEquals(0, service.queueSize());
        assertEquals(0, service.pendingAdvancements());

        assertEquals(1, store.advancementCalls.size());
        assertEquals(1, store.advancementCalls.getFirst().entries.size());
        assertEquals("minecraft:story/root", store.advancementCalls.getFirst().entries.getFirst().advancementId());
        assertEquals(1000L, store.advancementCalls.getFirst().entries.getFirst().at());

        assertEquals(1, store.applyCalls.size());
        final ApplyCall call = store.applyCalls.getFirst();
        assertEquals(PLAYER, call.uuid);
        assertEquals("Alice", call.playerName);
        assertEquals(1000L, call.updatedAt);
        assertEquals(new CounterDelta(3, 1, 2, 1, 4, 500, 1), call.delta);

        // Повторный flush без новых событий ничего не пишет и не удваивает счётчики.
        final FlushResult second = service.flush().get(2, TimeUnit.SECONDS);
        assertEquals(0, second.players());
        assertEquals(0, second.advancements());
        assertEquals(1, store.applyCalls.size());
        assertEquals(1, store.advancementCalls.size());
    }

    @Test
    void eventsDuringFlushAreAccumulatedIntoNextBatch() throws Exception {
        final FakeStatsStore store = new FakeStatsStore();
        final CompletableFuture<Void> gate = new CompletableFuture<>();
        store.applyHandler = call -> gate;
        final StatsCollectionService service = service(store, new AtomicLong(2000L));

        service.addCounter(PLAYER, "Alice", CounterType.BLOCKS_MINED, 2);
        final CompletableFuture<FlushResult> firstFlush = service.flush();

        // Пока запись заблокирована, приходит новое событие того же игрока.
        service.addCounter(PLAYER, "Alice", CounterType.BLOCKS_MINED, 5);
        assertEquals(1, service.queueSize());

        final FlushResult skipped = service.flush().get(2, TimeUnit.SECONDS);
        assertTrue(skipped.skipped());
        assertEquals(1, store.applyCalls.size());
        assertEquals(2L, store.applyCalls.getFirst().delta.blocksMined());

        gate.complete(null);
        final FlushResult first = firstFlush.get(2, TimeUnit.SECONDS);
        assertEquals(1, first.players());
        assertEquals(0, first.failed());
        assertEquals(1, service.queueSize());

        store.applyHandler = call -> CompletableFuture.completedFuture(null);
        final FlushResult second = service.flush().get(2, TimeUnit.SECONDS);
        assertEquals(1, second.players());
        assertEquals(0, second.failed());
        assertEquals(0, service.queueSize());
        assertEquals(2, store.applyCalls.size());
        assertEquals(5L, store.applyCalls.get(1).delta.blocksMined());
    }

    @Test
    void failedCounterWriteRestoresDeltasForRetry() throws Exception {
        final FakeStatsStore store = new FakeStatsStore();
        store.applyHandler = call -> CompletableFuture.failedFuture(new IllegalStateException("db down"));
        final StatsCollectionService service = service(store, new AtomicLong(3000L));

        service.addCounter(PLAYER, "Alice", CounterType.BLOCKS_MINED, 4);
        service.addCounter(PLAYER, "Alice", CounterType.DISTANCE_CM, 250);

        final FlushResult failed = service.flush().get(2, TimeUnit.SECONDS);
        assertEquals(1, failed.players());
        assertEquals(1, failed.failed());
        assertEquals(1, service.queueSize());
        assertEquals(1, store.applyCalls.size());

        store.applyHandler = call -> CompletableFuture.completedFuture(null);
        final FlushResult retried = service.flush().get(2, TimeUnit.SECONDS);
        assertEquals(1, retried.players());
        assertEquals(0, retried.failed());
        assertEquals(0, service.queueSize());
        assertEquals(2, store.applyCalls.size());
        // Дельта повторена ровно один раз, без удвоения.
        assertEquals(store.applyCalls.get(0).delta, store.applyCalls.get(1).delta);
        assertEquals(4L, store.applyCalls.get(1).delta.blocksMined());
        assertEquals(250L, store.applyCalls.get(1).delta.distanceCm());

        assertEquals(0, service.flush().get(2, TimeUnit.SECONDS).players());
        assertEquals(2, store.applyCalls.size());
    }

    @Test
    void advancementsAreCountedOnlyWhenInserted() throws Exception {
        final FakeStatsStore store = new FakeStatsStore();
        // Из двух достижений реально вставлено только одно (второе уже было в БД).
        store.advancementHandler = entries -> new AdvancementInsertResult(1, List.of(), null);
        final StatsCollectionService service = service(store, new AtomicLong(4000L));

        service.addCounter(PLAYER, "Alice", CounterType.BLOCKS_MINED, 1);
        assertTrue(service.recordAdvancement(PLAYER, "Alice", "minecraft:story/a"));
        assertTrue(service.recordAdvancement(PLAYER, "Alice", "minecraft:story/b"));

        final FlushResult result = service.flush().get(2, TimeUnit.SECONDS);
        assertEquals(1, result.players());
        assertEquals(1, result.advancements());
        assertEquals(0, result.failed());
        assertEquals(1, store.applyCalls.size());
        assertEquals(1L, store.applyCalls.getFirst().delta.advancements());
        assertEquals(1L, store.applyCalls.getFirst().delta.blocksMined());
        assertEquals(0, service.queueSize());

        // Повторное событие уже учтённого достижения игнорируется (O(1) в памяти).
        assertFalse(service.recordAdvancement(PLAYER, "Alice", "minecraft:story/a"));
        assertTrue(service.recordAdvancement(PLAYER, "Alice", "minecraft:story/c"));

        // Если БД вернула 0 вставленных, счётчик advancements не растёт и applyDeltas не вызывается.
        store.advancementHandler = entries -> new AdvancementInsertResult(0, List.of(), null);
        final FlushResult conflict = service.flush().get(2, TimeUnit.SECONDS);
        assertEquals(1, conflict.players());
        assertEquals(0, conflict.advancements());
        assertEquals(0, conflict.failed());
        assertEquals(1, store.applyCalls.size());
        assertEquals(0, service.queueSize());
    }

    @Test
    void failedAdvancementInsertIsRestoredAndRetried() throws Exception {
        final FakeStatsStore store = new FakeStatsStore();
        store.advancementHandler = entries -> AdvancementInsertResult.failure(
            entries, new IllegalStateException("insert failed"));
        final StatsCollectionService service = service(store, new AtomicLong(5000L));

        assertTrue(service.recordAdvancement(PLAYER, "Alice", "minecraft:story/root"));
        final FlushResult failed = service.flush().get(2, TimeUnit.SECONDS);
        assertEquals(1, failed.failed());
        assertEquals(0, failed.advancements());
        assertEquals(0, store.applyCalls.size());
        assertEquals(1, service.queueSize());
        assertEquals(1, service.pendingAdvancements());

        store.advancementHandler = entries -> new AdvancementInsertResult(entries.size(), List.of(), null);
        final FlushResult retried = service.flush().get(2, TimeUnit.SECONDS);
        assertEquals(0, retried.failed());
        assertEquals(1, retried.advancements());
        assertEquals(2, store.advancementCalls.size());
        assertEquals(1, store.applyCalls.size());
        assertEquals(1L, store.applyCalls.getFirst().delta.advancements());
        assertEquals(0, service.queueSize());
    }

    @Test
    void partialAdvancementFailureRestoresOnlyFailedEntries() throws Exception {
        final FakeStatsStore store = new FakeStatsStore();
        store.advancementHandler = entries -> {
            if (entries.size() == 2) {
                final AdvancementEntry second = entries.get(1);
                return new AdvancementInsertResult(1, List.of(second), new IllegalStateException("one failed"));
            }
            return new AdvancementInsertResult(entries.size(), List.of(), null);
        };
        final StatsCollectionService service = service(store, new AtomicLong(6000L));
        assertTrue(service.recordAdvancement(PLAYER, "Alice", "minecraft:story/a"));
        assertTrue(service.recordAdvancement(PLAYER, "Alice", "minecraft:story/b"));

        final FlushResult partial = service.flush().get(2, TimeUnit.SECONDS);
        assertEquals(1, partial.failed());
        assertEquals(1, partial.advancements());
        assertEquals(1, store.applyCalls.size());
        assertEquals(1L, store.applyCalls.getFirst().delta.advancements());
        assertEquals(1, service.queueSize());
        assertEquals(1, service.pendingAdvancements());

        final FlushResult retried = service.flush().get(2, TimeUnit.SECONDS);
        assertEquals(0, retried.failed());
        assertEquals(1, retried.advancements());
        assertEquals(2, store.applyCalls.size());
        assertEquals(1L, store.applyCalls.get(1).delta.advancements());
        assertEquals(0, service.queueSize());
    }

    @Test
    void unavailableStoreIgnoresCollectionAndFlush() throws Exception {
        final FakeStatsStore store = new FakeStatsStore();
        store.available = false;
        final StatsCollectionService service = service(store, new AtomicLong(7000L));

        service.addCounter(PLAYER, "Alice", CounterType.BLOCKS_MINED, 10);
        assertFalse(service.recordAdvancement(PLAYER, "Alice", "minecraft:story/root"));
        assertEquals(0, service.queueSize());
        final FlushResult result = service.flush().get(2, TimeUnit.SECONDS);
        assertTrue(result.unavailable());
        assertEquals(0, store.applyCalls.size());
        assertEquals(0, store.advancementCalls.size());
    }

    @Test
    void resetClearsMemoryStateAndDelegatesToStore() throws Exception {
        final FakeStatsStore store = new FakeStatsStore();
        final StatsCollectionService service = service(store, new AtomicLong(8000L));

        service.addCounter(PLAYER, "Alice", CounterType.DEATHS, 1);
        assertTrue(service.recordAdvancement(PLAYER, "Alice", "minecraft:story/a"));
        service.resetCounters(PLAYER);
        assertEquals(0, service.queueSize());
        assertEquals(0, service.pendingAdvancements());
        // После сброса памяти достижение с тем же ID может быть принято снова.
        assertTrue(service.recordAdvancement(PLAYER, "Alice", "minecraft:story/a"));
        service.resetCounters(PLAYER);

        store.resetResult = CompletableFuture.completedFuture(Optional.of(PLAYER));
        service.addCounter(PLAYER, "Alice", CounterType.BLOCKS_MINED, 7);
        final Optional<UUID> reset = service.resetPlayer(" Alice ", "admin", 9000L)
            .get(2, TimeUnit.SECONDS);
        assertTrue(reset.isPresent());
        assertEquals(PLAYER, reset.get());
        assertEquals(1, store.resetCalls.size());
        assertEquals("Alice", store.resetCalls.getFirst().name());
        assertEquals(9000L, store.resetCalls.getFirst().at());
        assertEquals(0, service.queueSize());

        // Игрока нет в БД, но есть в памяти: сбрасываем по нику без учёта регистра.
        store.resetResult = CompletableFuture.completedFuture(Optional.empty());
        service.addCounter(PLAYER, "Bob", CounterType.BLOCKS_MINED, 3);
        final Optional<UUID> fallback = service.resetPlayer("bob", "admin", 9100L)
            .get(2, TimeUnit.SECONDS);
        assertTrue(fallback.isPresent());
        assertEquals(PLAYER, fallback.get());
        assertEquals(0, service.queueSize());
    }

    private static StatsCollectionService service(final FakeStatsStore store, final AtomicLong clock) {
        final Logger logger = Logger.getLogger("test-lumonastats-" + UUID.randomUUID());
        logger.setUseParentHandlers(false);
        logger.setLevel(Level.OFF);
        return new StatsCollectionService(store, logger, clock::get);
    }

    private record AdvancementCall(UUID uuid, List<AdvancementEntry> entries) {
    }

    private record ResetCall(String name, long at) {
    }

    private record ApplyCall(UUID uuid, String playerName, CounterDelta delta, long updatedAt) {
    }

    private static final class FakeStatsStore implements StatsStore {

        boolean available = true;
        final List<AdvancementCall> advancementCalls = new CopyOnWriteArrayList<>();
        final List<ApplyCall> applyCalls = new CopyOnWriteArrayList<>();
        final List<ResetCall> resetCalls = new CopyOnWriteArrayList<>();
        final List<String> findCalls = new CopyOnWriteArrayList<>();

        Function<List<AdvancementEntry>, AdvancementInsertResult> advancementHandler =
            entries -> new AdvancementInsertResult(entries.size(), List.of(), null);
        Function<ApplyCall, CompletableFuture<Void>> applyHandler =
            call -> CompletableFuture.completedFuture(null);
        CompletableFuture<Optional<PlayerStats>> findResult =
            CompletableFuture.completedFuture(Optional.empty());
        CompletableFuture<Optional<UUID>> resetResult =
            CompletableFuture.completedFuture(Optional.empty());

        @Override
        public boolean available() {
            return available;
        }

        @Override
        public CompletableFuture<Void> initialize() {
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<AdvancementInsertResult> insertAdvancements(
            final UUID uuid,
            final List<AdvancementEntry> advancements
        ) {
            final List<AdvancementEntry> copy = List.copyOf(advancements);
            advancementCalls.add(new AdvancementCall(uuid, copy));
            return CompletableFuture.completedFuture(advancementHandler.apply(copy));
        }

        @Override
        public CompletableFuture<Void> applyDeltas(
            final UUID uuid,
            final String playerName,
            final CounterDelta delta,
            final long updatedAt
        ) {
            final ApplyCall call = new ApplyCall(uuid, playerName, delta, updatedAt);
            applyCalls.add(call);
            return applyHandler.apply(call);
        }

        @Override
        public CompletableFuture<Optional<PlayerStats>> findPlayer(final String playerName) {
            findCalls.add(playerName);
            return findResult;
        }

        @Override
        public CompletableFuture<Optional<UUID>> resetPlayer(final String playerName, final long updatedAt) {
            resetCalls.add(new ResetCall(playerName, updatedAt));
            return resetResult;
        }
    }
}
