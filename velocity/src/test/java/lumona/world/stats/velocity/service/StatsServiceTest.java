package lumona.world.stats.velocity.service;

import lumona.world.stats.common.model.LeaderboardEntry;
import lumona.world.stats.common.model.PlayerStats;
import lumona.world.stats.common.model.StatsMetric;
import lumona.world.stats.velocity.config.StatsVelocityConfig;
import lumona.world.stats.velocity.model.LeaderboardResult;
import lumona.world.stats.velocity.model.OpenSession;
import lumona.world.stats.velocity.model.PlayerRecord;
import lumona.world.stats.velocity.model.ResetScope;
import lumona.world.stats.velocity.model.SyncResult;
import lumona.world.stats.velocity.testsupport.FakeStatsStore;
import lumona.world.stats.velocity.testsupport.PlayerBuilder;
import lumona.world.stats.velocity.util.PlayerQuery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class StatsServiceTest {

    private static final String ALEX_UUID = "11111111-1111-1111-1111-111111111111";

    @TempDir
    Path tempDir;

    @Test
    void playerStatsOverlaysLiveSessionAndRoundsDistance() {
        final FakeStatsStore store = new FakeStatsStore();
        store.putPlayer(PlayerBuilder.named(ALEX_UUID, "Alex")
            .server("old")
            .online(true)
            .playtime(100L)
            .days(3, 20_000, 2, 5)
            .counters(10, 20, 3, 4, 5, 12_345L, 6)
            .revision(7L)
            .firstJoin(1000L)
            .lastSeen(2000L)
            .build());
        final FakeSessionLookup sessions = new FakeSessionLookup();
        final long now = 1_000_000L;
        sessions.sessions.put(ALEX_UUID, new OpenSession(
            ALEX_UUID, "Alex", "lobby", 55L, now - 65_000L, now - 5_000L, 60L));
        final StatsService service = new StatsService(store, sessions, config(), () -> now, logger());

        final PlayerStats online = service.playerStats(PlayerQuery.parse("alex").orElseThrow()).join().orElseThrow();
        assertTrue(online.online());
        assertEquals("lobby", online.server());
        assertEquals(105L, online.playtimeSeconds());
        assertEquals(123.5, online.distanceMeters());
        assertEquals(3, online.activeDays());
        assertEquals(2, online.streak());
        assertEquals(5, online.bestStreak());
        assertEquals(4L, online.playerKills());
        assertEquals(7L, online.revision());

        sessions.sessions.clear();
        final PlayerStats offline = service.playerStats(PlayerQuery.parse("alex").orElseThrow()).join().orElseThrow();
        assertFalse(offline.online());
        assertEquals("old", offline.server());
        assertEquals(100L, offline.playtimeSeconds());
        assertEquals(123.5, offline.distanceMeters());
    }

    @Test
    void playerStatsReturnsEmptyForMissingPlayerAndDisabledStorage() {
        final FakeStatsStore store = new FakeStatsStore();
        final StatsService service = new StatsService(store, new FakeSessionLookup(), config(),
            () -> 5_000L, logger());
        final PlayerQuery missing = PlayerQuery.parse("nobody").orElseThrow();

        assertTrue(service.available());
        assertTrue(service.playerStats(missing).join().isEmpty());

        store.available = false;
        assertFalse(service.available());
        assertTrue(service.playerStats(missing).join().isEmpty());
    }

    @Test
    void leaderboardClampsLimitsRanksOffsetAndConvertsUnits() throws IOException {
        final FakeStatsStore store = new FakeStatsStore();
        store.putPlayer(PlayerBuilder.named("u1", "Alice").counters(0, 0, 0, 0, 0, 12_345L, 0).build());
        store.putPlayer(PlayerBuilder.named("u2", "bob").counters(0, 0, 0, 0, 0, 12_345L, 0).build());
        store.putPlayer(PlayerBuilder.named("u3", "Carol").counters(0, 0, 0, 0, 0, 500L, 0).build());
        store.putPlayer(PlayerBuilder.named("u4", "dave").counters(0, 0, 0, 0, 0, 99_999L, 0).build());
        final StatsService service = new StatsService(store, new FakeSessionLookup(), customConfig(
            "leaderboard:\n  default-limit: 2\n  max-limit: 3\n"), () -> 5_000L, logger());

        final LeaderboardResult firstPage = service.leaderboard(StatsMetric.DISTANCE, 0, -5).join();
        assertEquals(2, store.lastLeaderboardLimit);
        assertEquals(0, store.lastLeaderboardOffset);
        assertEquals(4, firstPage.total());
        assertEquals(List.of(1, 2), firstPage.entries().stream().map(LeaderboardEntry::rank).toList());
        assertEquals(List.of("dave", "Alice"), firstPage.entries().stream().map(LeaderboardEntry::player).toList());
        assertEquals(List.of(999.99, 123.45), firstPage.entries().stream().map(LeaderboardEntry::value).toList());

        final LeaderboardResult secondPage = service.leaderboard(StatsMetric.DISTANCE, 999, 1).join();
        assertEquals(3, store.lastLeaderboardLimit);
        assertEquals(1, store.lastLeaderboardOffset);
        assertEquals(List.of(2, 3, 4), secondPage.entries().stream().map(LeaderboardEntry::rank).toList());
        assertEquals(List.of("Alice", "bob", "Carol"), secondPage.entries().stream().map(LeaderboardEntry::player).toList());
        assertEquals(List.of(123.45, 123.45, 5.0), secondPage.entries().stream().map(LeaderboardEntry::value).toList());

        assertEquals(123.5, StatsService.distanceMeters(12_349L));
        assertEquals(0.0, StatsService.distanceMeters(0L));
        assertEquals(123.45, StatsService.metricValue(12_345L, StatsMetric.DISTANCE));
        assertEquals(1.0, StatsService.metricValue(100L, StatsMetric.DISTANCE));
        assertEquals(7.0, StatsService.metricValue(7L, StatsMetric.PLAYTIME));
    }

    @Test
    void leaderboardTieBreaksByNicknameCaseInsensitivelyThenUuid() {
        final FakeStatsStore store = new FakeStatsStore();
        store.putPlayer(PlayerBuilder.named("u2", "Alice").counters(0, 0, 0, 10, 0, 0, 0).build());
        store.putPlayer(PlayerBuilder.named("u1", "alice").counters(0, 0, 0, 10, 0, 0, 0).build());
        store.putPlayer(PlayerBuilder.named("u3", "bob").counters(0, 0, 0, 10, 0, 0, 0).build());
        final StatsService service = new StatsService(store, new FakeSessionLookup(), config(),
            () -> 5_000L, logger());

        final LeaderboardResult result = service.leaderboard(StatsMetric.PLAYER_KILLS, 10, 0).join();

        assertEquals(List.of("u1", "u2", "u3"),
            result.entries().stream().map(LeaderboardEntry::uuid).toList());
        assertEquals(List.of(1, 2, 3), result.entries().stream().map(LeaderboardEntry::rank).toList());
    }

    @Test
    void leaderboardReportsDisabledStorageAndPropagatesStoreErrors() {
        final FakeStatsStore store = new FakeStatsStore();
        final StatsService service = new StatsService(store, new FakeSessionLookup(), config(),
            () -> 5_000L, logger());

        store.available = false;
        final LeaderboardResult disabled = service.leaderboard(StatsMetric.PLAYTIME, 10, 0).join();
        assertEquals(List.of(), disabled.entries());
        assertEquals(0, disabled.total());
        assertEquals(-1, store.lastLeaderboardLimit);

        store.available = true;
        store.readFailure = new IllegalStateException("db down");
        assertThrows(CompletionException.class, () -> service.leaderboard(StatsMetric.PLAYTIME, 10, 0).join());
    }

    @Test
    void syncClampsLimitPreservesCursorAndDeduplicatesPlayers() throws IOException {
        final FakeStatsStore store = new FakeStatsStore();
        store.putPlayer(PlayerBuilder.named("u1", "Alex").build());
        store.putPlayer(PlayerBuilder.named("u2", "Bob").build());
        store.putPlayer(PlayerBuilder.named("u3", "Carol").build());
        store.addChange("u1", 100L);
        store.addChange("u1", 200L);
        store.addChange("u2", 300L);
        store.addChange("u3", 400L);
        final StatsService service = new StatsService(store, new FakeSessionLookup(), customConfig(
            "sync:\n  default-limit: 2\n  max-limit: 3\n"), () -> 5_000L, logger());

        final SyncResult first = service.sync(0L, 0).join();
        assertEquals(2, store.lastSyncLimit);
        assertEquals(2L, first.cursor());
        assertTrue(first.hasMore());
        assertEquals(List.of("Alex"), first.players().stream().map(PlayerStats::player).toList());

        final SyncResult second = service.sync(2L, 999).join();
        assertEquals(3, store.lastSyncLimit);
        assertEquals(4L, second.cursor());
        assertFalse(second.hasMore());
        assertEquals(List.of("Bob", "Carol"), second.players().stream().map(PlayerStats::player).toList());

        final SyncResult empty = service.sync(4L, 10).join();
        assertEquals(4L, empty.cursor());
        assertFalse(empty.hasMore());
        assertTrue(empty.players().isEmpty());

        final SyncResult negativeCursor = service.sync(-10L, 1).join();
        assertEquals(1, store.lastSyncLimit);
        assertEquals(1L, negativeCursor.cursor());
        assertTrue(negativeCursor.hasMore());
        assertEquals(List.of("Alex"), negativeCursor.players().stream().map(PlayerStats::player).toList());
    }

    @Test
    void syncPropagatesStoreErrors() {
        final FakeStatsStore store = new FakeStatsStore();
        store.readFailure = new IllegalStateException("db down");
        final StatsService service = new StatsService(store, new FakeSessionLookup(), config(),
            () -> 5_000L, logger());

        assertThrows(CompletionException.class, () -> service.sync(0L, 10).join());
    }

    @Test
    void leaderboardCachesResultsWithinTtlAndInvalidatesOnReset() throws IOException {
        final FakeStatsStore store = new FakeStatsStore();
        store.putPlayer(PlayerBuilder.named(ALEX_UUID, "Alex").playtime(100L).build());
        final long[] clock = {5_000L};
        final StatsService service = new StatsService(store, new FakeSessionLookup(), customConfig(
            "leaderboard:\n  cache-ttl-seconds: 15\n"), () -> clock[0], logger());

        final LeaderboardResult first = service.leaderboard(StatsMetric.PLAYTIME, 10, 0).join();
        assertEquals(100.0, first.entries().getFirst().value());

        // Данные в БД изменились, но TTL кэша ещё не истёк.
        store.putPlayer(PlayerBuilder.named(ALEX_UUID, "Alex").playtime(200L).build());
        final LeaderboardResult cached = service.leaderboard(StatsMetric.PLAYTIME, 10, 0).join();
        assertEquals(100.0, cached.entries().getFirst().value());

        clock[0] += 15_000L;
        final LeaderboardResult refreshed = service.leaderboard(StatsMetric.PLAYTIME, 10, 0).join();
        assertEquals(200.0, refreshed.entries().getFirst().value());

        // Сброс игрока очищает кэш лидербордов.
        store.putPlayer(PlayerBuilder.named(ALEX_UUID, "Alex").playtime(300L).build());
        assertTrue(service.reset(PlayerQuery.parse("alex").orElseThrow(), ResetScope.COUNTERS).join());
        final LeaderboardResult afterReset = service.leaderboard(StatsMetric.PLAYTIME, 10, 0).join();
        assertEquals(300.0, afterReset.entries().getFirst().value());
    }

    @Test
    void resetUpdatesStoreAndResetsLiveTimeOnlyForTimeScopes() {
        final FakeStatsStore store = new FakeStatsStore();
        store.putPlayer(PlayerBuilder.named(ALEX_UUID, "Alex")
            .playtime(500L)
            .days(4, 20_000, 3, 6)
            .counters(10, 20, 3, 4, 5, 12_345L, 6)
            .build());
        final FakeSessionLookup sessions = new FakeSessionLookup();
        final StatsService service = new StatsService(store, sessions, config(), () -> 9_000L, logger());

        assertTrue(service.reset(PlayerQuery.parse("alex").orElseThrow(), ResetScope.COUNTERS).join());
        assertEquals(ResetScope.COUNTERS, store.resets.getLast().scope());
        assertEquals(0L, store.player(ALEX_UUID).blocksMined());
        assertEquals(500L, store.player(ALEX_UUID).playtimeSeconds());
        assertEquals(4, store.player(ALEX_UUID).activeDays());
        assertTrue(sessions.resetLive.isEmpty());

        assertTrue(service.reset(PlayerQuery.parse(ALEX_UUID.toUpperCase(Locale.ROOT)).orElseThrow(),
            ResetScope.TIME).join());
        assertEquals(0L, store.player(ALEX_UUID).playtimeSeconds());
        assertEquals(0, store.player(ALEX_UUID).activeDays());
        assertEquals(0, store.player(ALEX_UUID).streak());
        assertEquals(0, store.player(ALEX_UUID).bestStreak());
        assertEquals(List.of(ALEX_UUID), sessions.resetLive);

        assertFalse(service.reset(PlayerQuery.parse("nobody").orElseThrow(), ResetScope.ALL).join());
        store.available = false;
        assertFalse(service.reset(PlayerQuery.parse("alex").orElseThrow(), ResetScope.ALL).join());
    }

    private StatsVelocityConfig config() {
        return new StatsVelocityConfig(tempDir, LoggerFactory.getLogger(StatsServiceTest.class));
    }

    private StatsVelocityConfig customConfig(final String yaml) throws IOException {
        Files.writeString(tempDir.resolve("config.yml"), yaml, StandardCharsets.UTF_8);
        return config();
    }

    private static org.slf4j.Logger logger() {
        return LoggerFactory.getLogger(StatsServiceTest.class);
    }

    private static final class FakeSessionLookup implements SessionLookup {
        private final Map<String, OpenSession> sessions = new HashMap<>();
        private final List<String> resetLive = new ArrayList<>();

        @Override
        public Optional<OpenSession> find(final String uuid) {
            return Optional.ofNullable(sessions.get(uuid.toLowerCase(Locale.ROOT)));
        }

        @Override
        public void resetLiveTime(final String uuid) {
            resetLive.add(uuid.toLowerCase(Locale.ROOT));
        }
    }
}
