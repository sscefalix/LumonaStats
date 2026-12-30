package lumona.world.stats.velocity.rpc;

import lumona.world.stats.common.model.LeaderboardEntry;
import lumona.world.stats.common.model.OnlinePlayerInfo;
import lumona.world.stats.common.model.ServerOnlineInfo;
import lumona.world.stats.velocity.config.StatsVelocityConfig;
import lumona.world.stats.velocity.model.OnlineSnapshot;
import lumona.world.stats.velocity.service.SessionLookup;
import lumona.world.stats.velocity.service.StatsService;
import lumona.world.stats.velocity.testsupport.FakeStatsStore;
import lumona.world.stats.velocity.testsupport.PlayerBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class StatsRpcHandlerTest {

    private static final String ALEX_UUID = "11111111-1111-1111-1111-111111111111";
    private static final SessionLookup NO_SESSIONS = uuid -> Optional.empty();

    @TempDir
    Path tempDir;

    @Test
    void onlineRunsThroughAsyncDispatcherAndMapsErrors() {
        final List<Runnable> queue = new ArrayList<>();
        final OnlineSnapshot snapshot = new OnlineSnapshot(
            2, 50,
            List.of(new OnlinePlayerInfo(ALEX_UUID, "Alex", "https://skin", "lobby")),
            List.of(new ServerOnlineInfo("lobby", 1)));
        final StatsRpcHandler handler = new StatsRpcHandler(
            () -> snapshot, stats(new FakeStatsStore()), queue::add, logger());
        final java.util.concurrent.CompletableFuture<OnlineResponse> pending = handler.handleOnline(new OnlineRequest());
        assertFalse(pending.isDone());
        assertEquals(1, queue.size());
        queue.getFirst().run();
        final OnlineResponse response = pending.join();
        assertEquals(2, response.count());
        assertEquals(50, response.max());
        assertEquals(1, response.players().size());
        assertEquals(1, response.servers().size());
        assertNull(response.error());

        final StatsRpcHandler failing = new StatsRpcHandler(
            () -> {
                throw new IllegalStateException("skin backend down");
            },
            stats(new FakeStatsStore()), Runnable::run, logger());
        final OnlineResponse error = failing.handleOnline(new OnlineRequest()).join();
        assertEquals(0, error.count());
        assertEquals(0, error.max());
        assertTrue(error.players().isEmpty());
        assertTrue(error.servers().isEmpty());
        assertEquals(StatsRpcHandler.INTERNAL_ERROR, error.error());

        final StatsRpcHandler rejected = new StatsRpcHandler(
            () -> snapshot, stats(new FakeStatsStore()),
            task -> {
                throw new RejectedExecutionException("shut down");
            }, logger());
        assertEquals(StatsRpcHandler.INTERNAL_ERROR, rejected.handleOnline(new OnlineRequest()).join().error());
        assertEquals(StatsRpcHandler.INTERNAL_ERROR, rejected.handleOnline(null).join().error());
    }

    @Test
    void playerRequestValidatesMapsNotFoundDisabledStorageAndErrors() {
        final FakeStatsStore store = new FakeStatsStore();
        store.putPlayer(PlayerBuilder.named(ALEX_UUID, "Alex").playtime(120L).build());
        final StatsRpcHandler handler = handler(store);

        final PlayerStatsResponse nullRequest = handler.handlePlayer(null).join();
        assertFalse(nullRequest.found());
        assertNull(nullRequest.stats());
        assertEquals(StatsRpcHandler.INVALID_REQUEST, nullRequest.error());

        assertEquals(StatsRpcHandler.INVALID_REQUEST, handler.handlePlayer(new PlayerStatsRequest("   ")).join().error());
        assertEquals(StatsRpcHandler.INVALID_REQUEST, handler.handlePlayer(new PlayerStatsRequest("bad name")).join().error());

        final PlayerStatsResponse byNick = handler.handlePlayer(new PlayerStatsRequest("  alex ")).join();
        assertTrue(byNick.found());
        assertEquals("Alex", byNick.stats().player());
        assertNull(byNick.error());

        final PlayerStatsResponse byUuid = handler.handlePlayer(new PlayerStatsRequest(ALEX_UUID.toUpperCase())).join();
        assertTrue(byUuid.found());
        assertEquals(ALEX_UUID, byUuid.stats().uuid());

        final PlayerStatsResponse missing = handler.handlePlayer(new PlayerStatsRequest("nobody")).join();
        assertFalse(missing.found());
        assertNull(missing.stats());
        assertNull(missing.error());

        store.available = false;
        final PlayerStatsResponse disabled = handler.handlePlayer(new PlayerStatsRequest("Alex")).join();
        assertFalse(disabled.found());
        assertNull(disabled.stats());
        assertEquals(StatsRpcHandler.STORAGE_DISABLED, disabled.error());

        store.available = true;
        store.readFailure = new IllegalStateException("secret db error");
        final PlayerStatsResponse failed = handler.handlePlayer(new PlayerStatsRequest("Alex")).join();
        assertFalse(failed.found());
        assertNull(failed.stats());
        assertEquals(StatsRpcHandler.INTERNAL_ERROR, failed.error());
        assertFalse(failed.error().contains("secret"));
    }

    @Test
    void leaderboardRequestValidatesMetricClampsAndMapsErrors() {
        final FakeStatsStore store = new FakeStatsStore();
        store.putPlayer(PlayerBuilder.named("u1", "Alice").counters(0, 0, 0, 0, 0, 12_345L, 0).build());
        store.putPlayer(PlayerBuilder.named("u2", "Bob").counters(0, 0, 0, 0, 0, 500L, 0).build());
        final StatsRpcHandler handler = handler(store);

        assertEquals(StatsRpcHandler.INVALID_REQUEST, handler.handleLeaderboard(null).join().error());
        final LeaderboardResponse unknown = handler.handleLeaderboard(new LeaderboardRequest("unknown", 10, 0)).join();
        assertEquals(StatsRpcHandler.UNKNOWN_METRIC, unknown.error());
        assertTrue(unknown.entries().isEmpty());
        assertEquals(0, unknown.total());
        final LeaderboardResponse nullMetric = handler.handleLeaderboard(new LeaderboardRequest(null, 10, 0)).join();
        assertEquals(StatsRpcHandler.UNKNOWN_METRIC, nullMetric.error());

        store.available = false;
        final LeaderboardResponse disabled = handler.handleLeaderboard(new LeaderboardRequest("distance", 10, 0)).join();
        assertEquals(StatsRpcHandler.STORAGE_DISABLED, disabled.error());
        assertTrue(disabled.entries().isEmpty());

        store.available = true;
        final LeaderboardResponse page = handler.handleLeaderboard(new LeaderboardRequest("distance", 10, 0)).join();
        assertNull(page.error());
        assertEquals("distance", page.metric());
        assertEquals(2, page.total());
        assertEquals(List.of(1, 2), page.entries().stream().map(LeaderboardEntry::rank).toList());
        assertEquals(List.of("Alice", "Bob"), page.entries().stream().map(LeaderboardEntry::player).toList());
        assertEquals(List.of(123.45, 5.0), page.entries().stream().map(LeaderboardEntry::value).toList());

        final LeaderboardResponse offsetPage = handler.handleLeaderboard(new LeaderboardRequest("distance", 1, 1)).join();
        assertEquals(1, offsetPage.entries().size());
        assertEquals(2, offsetPage.entries().getFirst().rank());
        assertEquals("Bob", offsetPage.entries().getFirst().player());
        assertEquals(2, offsetPage.total());

        store.readFailure = new IllegalStateException("db down");
        // Другой limit — другой ключ кэша, поэтому запрос идёт в хранилище и возвращает ошибку.
        final LeaderboardResponse failed = handler.handleLeaderboard(new LeaderboardRequest("distance", 9, 0)).join();
        assertEquals(StatsRpcHandler.INTERNAL_ERROR, failed.error());
        assertTrue(failed.entries().isEmpty());
        assertEquals(0, failed.total());
    }

    @Test
    void syncRequestValidatesPreservesCursorAndMapsErrors() {
        final FakeStatsStore store = new FakeStatsStore();
        store.putPlayer(PlayerBuilder.named("u1", "Alice").playtime(90L).build());
        store.addChange("u1", 100L);
        final StatsRpcHandler handler = handler(store);

        assertEquals(StatsRpcHandler.INVALID_REQUEST, handler.handleSync(null).join().error());

        store.available = false;
        final StatsSyncResponse disabled = handler.handleSync(new StatsSyncRequest(7L, 10)).join();
        assertEquals(StatsRpcHandler.STORAGE_DISABLED, disabled.error());
        assertEquals(7L, disabled.cursor());
        assertFalse(disabled.hasMore());
        assertTrue(disabled.players().isEmpty());

        store.available = true;
        final StatsSyncResponse page = handler.handleSync(new StatsSyncRequest(-5L, 0)).join();
        assertNull(page.error());
        assertEquals(1L, page.cursor());
        assertFalse(page.hasMore());
        assertEquals(1, page.players().size());
        assertEquals("Alice", page.players().getFirst().player());

        final StatsSyncResponse empty = handler.handleSync(new StatsSyncRequest(1L, 10)).join();
        assertNull(empty.error());
        assertEquals(1L, empty.cursor());
        assertFalse(empty.hasMore());
        assertTrue(empty.players().isEmpty());

        store.readFailure = new IllegalStateException("db down");
        final StatsSyncResponse failed = handler.handleSync(new StatsSyncRequest(9L, 10)).join();
        assertEquals(StatsRpcHandler.INTERNAL_ERROR, failed.error());
        assertEquals(9L, failed.cursor());
        assertFalse(failed.hasMore());
        assertTrue(failed.players().isEmpty());
    }

    private StatsRpcHandler handler(final FakeStatsStore store) {
        return new StatsRpcHandler(
            () -> new OnlineSnapshot(0, 0, List.of(), List.of()),
            stats(store), Runnable::run, logger());
    }

    private StatsService stats(final FakeStatsStore store) {
        return new StatsService(
            store,
            NO_SESSIONS,
            new StatsVelocityConfig(tempDir, logger()),
            () -> 5_000L,
            logger());
    }

    private static org.slf4j.Logger logger() {
        return LoggerFactory.getLogger(StatsRpcHandlerTest.class);
    }
}
