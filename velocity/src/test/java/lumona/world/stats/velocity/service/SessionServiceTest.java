package lumona.world.stats.velocity.service;

import lumona.world.stats.velocity.config.StatsVelocityConfig;
import lumona.world.stats.velocity.model.DayState;
import lumona.world.stats.velocity.model.JoinData;
import lumona.world.stats.velocity.model.OpenSession;
import lumona.world.stats.velocity.model.PlayerRecord;
import lumona.world.stats.velocity.testsupport.FakeStatsStore;
import lumona.world.stats.velocity.testsupport.PlayerBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SessionServiceTest {

    private static final UUID PLAYER_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String PLAYER_UUID = "11111111-1111-1111-1111-111111111111";

    @TempDir
    Path tempDir;

    @Test
    void joinServerChangeAndLeaveTrackSessionAndPlaytime() {
        final FakeStatsStore store = new FakeStatsStore();
        final AtomicLong clock = new AtomicLong(1_000_000L);
        final SessionService service = service(store, clock);

        service.recordJoin(PLAYER_ID, "Alex", "");
        assertEquals(1, service.openSessionCount());
        assertEquals(1, store.openRows().size());
        final FakeStatsStore.SessionRow row = store.openRows().getFirst();
        assertEquals("", row.server);
        assertEquals(1_000_000L, row.joinedAt);
        assertEquals(1_000_000L, row.heartbeat);
        PlayerRecord player = store.player(PLAYER_UUID);
        assertTrue(player.online());
        assertEquals("Alex", player.player());
        assertEquals(1_000_000L, player.firstJoin());
        assertEquals(1_000_000L, player.lastSeen());
        assertEquals(1_000_000L, player.heartbeat());
        assertEquals(1, player.activeDays());
        assertEquals(1, player.streak());
        assertEquals(1, player.bestStreak());
        assertEquals(1L, player.revision());
        final OpenSession open = service.find(PLAYER_UUID.toUpperCase()).orElseThrow();
        assertEquals(row.id, open.sessionId());
        assertEquals(1_000_000L, open.joinedAt());

        clock.set(1_065_000L);
        service.recordServerChange(PLAYER_ID, "lobby");
        assertEquals("lobby", row.server);
        player = store.player(PLAYER_UUID);
        assertEquals("lobby", player.server());
        assertEquals(2L, player.revision());
        service.recordServerChange(PLAYER_ID, "lobby");
        assertEquals(2L, store.player(PLAYER_UUID).revision());
        assertEquals(1, store.openRows().size());

        clock.set(1_075_000L);
        service.recordLeave(PLAYER_ID);
        assertEquals(0, service.openSessionCount());
        assertEquals(1_075_000L, row.leftAt);
        assertEquals(75L, row.durationSeconds);
        assertEquals("quit", row.closeReason);
        player = store.player(PLAYER_UUID);
        assertFalse(player.online());
        assertEquals(75L, player.playtimeSeconds());
        assertEquals(1_075_000L, player.lastSeen());
        assertEquals(3L, player.revision());

        final int changes = store.changes.size();
        service.recordLeave(PLAYER_ID);
        assertEquals(changes, store.changes.size());
        assertEquals(75L, store.player(PLAYER_UUID).playtimeSeconds());
        assertTrue(service.find(PLAYER_UUID).isEmpty());
    }

    @Test
    void reconnectClosesOldSessionAsReconnectAndStartsNewOne() {
        final FakeStatsStore store = new FakeStatsStore();
        final AtomicLong clock = new AtomicLong(1_000_000L);
        final SessionService service = service(store, clock);

        service.recordJoin(PLAYER_ID, "Alex", "");
        final FakeStatsStore.SessionRow firstRow = store.openRows().getFirst();
        clock.set(1_010_000L);
        service.recordJoin(PLAYER_ID, "Alex", "main");

        assertEquals(1, service.openSessionCount());
        assertEquals(1, store.openRows().size());
        final FakeStatsStore.SessionRow secondRow = store.openRows().getFirst();
        assertTrue(secondRow.id != firstRow.id);
        assertEquals(1_010_000L, firstRow.leftAt);
        assertEquals(10L, firstRow.durationSeconds);
        assertEquals("reconnect", firstRow.closeReason);
        assertEquals("main", secondRow.server);
        assertEquals(1_010_000L, secondRow.joinedAt);

        final PlayerRecord player = store.player(PLAYER_UUID);
        assertTrue(player.online());
        assertEquals("main", player.server());
        assertEquals(10L, player.playtimeSeconds());
        assertEquals(1, player.activeDays());
        assertEquals(1_000_000L, player.firstJoin());
        assertEquals(3L, player.revision());
    }

    @Test
    void heartbeatUpdatesMemorySavesByIntervalAndCountsMoscowMidnight() {
        final FakeStatsStore store = new FakeStatsStore();
        final long start = Instant.parse("2026-12-30T20:59:50Z").toEpochMilli();
        final AtomicLong clock = new AtomicLong(start);
        final SessionService service = service(store, clock);

        service.recordJoin(PLAYER_ID, "Alex", "");
        final FakeStatsStore.SessionRow row = store.openRows().getFirst();
        final long firstDay = lumona.world.stats.velocity.util.MoscowDay.dayNumber(start);
        assertEquals(1, store.player(PLAYER_UUID).activeDays());

        clock.set(start + 5_000L);
        service.heartbeat();
        assertEquals(start + 5_000L, service.find(PLAYER_UUID).orElseThrow().heartbeat());
        assertEquals(start, store.player(PLAYER_UUID).heartbeat());
        assertEquals(start, row.heartbeat);
        assertEquals(1, store.player(PLAYER_UUID).activeDays());

        // 21:00 UTC = 00:00 по Москве: новый день засчитывается онлайн-игроку без переподключения
        clock.set(start + 20_000L);
        service.heartbeat();
        PlayerRecord player = store.player(PLAYER_UUID);
        assertEquals(2, player.activeDays());
        assertEquals((int) firstDay + 1, player.lastActiveDay());
        assertEquals(2, player.streak());
        assertEquals(2, player.bestStreak());
        assertEquals(2L, player.revision());
        assertEquals(start + 20_000L, service.find(PLAYER_UUID).orElseThrow().heartbeat());
        // heartbeat в БД ещё не сохранялся: с входа прошло 20 с < 30 с
        assertEquals(start, player.heartbeat());
        assertEquals(start, row.heartbeat);

        clock.set(start + 30_000L);
        service.heartbeat();
        player = store.player(PLAYER_UUID);
        assertEquals(start + 30_000L, player.heartbeat());
        assertEquals(start + 30_000L, player.lastSeen());
        assertEquals(start + 30_000L, row.heartbeat);
        assertEquals(30L, row.durationSeconds);
        assertEquals(30L, player.playtimeSeconds());
        assertEquals(3L, player.revision());
    }

    @Test
    void heartbeatCreditsPlaytimeIncrementallyAndCloseAddsOnlyRemainder() {
        final FakeStatsStore store = new FakeStatsStore();
        final AtomicLong clock = new AtomicLong(1_000_000L);
        final SessionService service = service(store, clock);

        service.recordJoin(PLAYER_ID, "Alex", "main");
        final FakeStatsStore.SessionRow row = store.openRows().getFirst();

        clock.set(1_010_000L);
        service.heartbeat();
        assertEquals(0L, store.player(PLAYER_UUID).playtimeSeconds());
        assertEquals(0L, row.durationSeconds);

        clock.set(1_031_000L);
        service.heartbeat();
        PlayerRecord player = store.player(PLAYER_UUID);
        assertEquals(31L, player.playtimeSeconds());
        assertEquals(31L, row.durationSeconds);
        assertEquals(1_031_000L, row.heartbeat);
        assertEquals(2L, player.revision());

        clock.set(1_035_000L);
        service.recordLeave(PLAYER_ID);
        player = store.player(PLAYER_UUID);
        assertEquals(35L, player.playtimeSeconds());
        assertEquals(35L, row.durationSeconds);
        assertEquals(1_035_000L, row.leftAt);
        assertEquals("quit", row.closeReason);
        assertEquals(3L, player.revision());
    }

    @Test
    void recoverStaleSessionsClosesByHeartbeatAsCrash() {
        final FakeStatsStore store = new FakeStatsStore();
        store.putPlayer(PlayerBuilder.named(PLAYER_UUID, "Alex").online(true).playtime(130L).revision(5L).build());
        store.putPlayer(PlayerBuilder.named("22222222-2222-2222-2222-222222222222", "Bob")
            .online(true).playtime(0L).revision(1L).build());
        final long firstSession = store.startSession(new JoinData(
            PLAYER_UUID, "Alex", "", 100_000L, 100_000L, DayState.EMPTY)).join();
        final long secondSession = store.startSession(new JoinData(
            "22222222-2222-2222-2222-222222222222", "Bob", "", 200_000L, 200_000L, DayState.EMPTY)).join();
        store.sessions.get(firstSession).heartbeat = 160_000L;
        store.sessions.get(firstSession).durationSeconds = 30L;
        store.sessions.get(secondSession).heartbeat = 0L;

        final AtomicLong clock = new AtomicLong(500_000L);
        final SessionService service = service(store, clock);

        assertEquals(2, service.recoverStaleSessions().join().intValue());
        assertEquals(0, store.openRows().size());
        final FakeStatsStore.SessionRow first = store.sessions.get(firstSession);
        assertEquals(160_000L, first.leftAt);
        assertEquals(60L, first.durationSeconds);
        assertEquals("crash", first.closeReason);
        final FakeStatsStore.SessionRow second = store.sessions.get(secondSession);
        assertEquals(200_000L, second.leftAt);
        assertEquals(0L, second.durationSeconds);
        assertEquals("crash", second.closeReason);

        final PlayerRecord alex = store.player(PLAYER_UUID);
        assertFalse(alex.online());
        assertEquals(160L, alex.playtimeSeconds());
        assertEquals(7L, alex.revision());
        final PlayerRecord bob = store.player("22222222-2222-2222-2222-222222222222");
        assertFalse(bob.online());
        assertEquals(0L, bob.playtimeSeconds());
        assertEquals(3L, bob.revision());

        assertEquals(0, service.recoverStaleSessions().join().intValue());
    }

    @Test
    void shutdownClosesOpenSessionsAndResetLiveTimeRestartsAccounting() {
        final FakeStatsStore store = new FakeStatsStore();
        final AtomicLong clock = new AtomicLong(1_000_000L);
        final SessionService service = service(store, clock);

        service.recordJoin(PLAYER_ID, "Alex", "");
        clock.set(1_010_000L);
        service.resetLiveTime(PLAYER_UUID);
        final OpenSession reset = service.find(PLAYER_UUID).orElseThrow();
        assertEquals(1_010_000L, reset.joinedAt());
        assertEquals(1_010_000L, reset.heartbeat());

        clock.set(1_015_000L);
        service.shutdown().join();
        assertEquals(0, service.openSessionCount());
        final FakeStatsStore.SessionRow row = store.sessions.values().iterator().next();
        assertEquals(1_015_000L, row.leftAt);
        assertEquals(5L, row.durationSeconds);
        assertEquals("shutdown", row.closeReason);
        final PlayerRecord player = store.player(PLAYER_UUID);
        assertFalse(player.online());
        assertEquals(5L, player.playtimeSeconds());
    }

    @Test
    void storageErrorsDoNotThrowFromEventMethodsAndKeepMemoryState() {
        final FakeStatsStore store = new FakeStatsStore();
        store.writeFailure = new IllegalStateException("db down");
        final AtomicLong clock = new AtomicLong(1_000_000L);
        final SessionService service = service(store, clock);

        service.recordJoin(PLAYER_ID, "Alex", "");
        assertEquals(1, service.openSessionCount());
        clock.set(1_040_000L);
        service.heartbeat();
        service.recordServerChange(PLAYER_ID, "lobby");
        service.recordLeave(PLAYER_ID);

        assertEquals(0, service.openSessionCount());
        assertEquals(0, service.pendingWrites());
        assertEquals(0, service.flush().join().intValue());

        store.writeFailure = null;
        store.available = false;
        service.recordJoin(PLAYER_ID, "Alex", "");
        assertEquals(1, service.openSessionCount());
        assertNotNull(service.find(PLAYER_UUID).orElse(null));
        assertFalse(service.recoverStaleSessions().join() > 0);
    }

    private SessionService service(final FakeStatsStore store, final AtomicLong clock) {
        final StatsVelocityConfig config = new StatsVelocityConfig(
            tempDir, LoggerFactory.getLogger(SessionServiceTest.class));
        return new SessionService(
            store,
            config,
            new SessionEventPublisher(() -> null, LoggerFactory.getLogger(SessionServiceTest.class)),
            LoggerFactory.getLogger(SessionServiceTest.class),
            clock::get);
    }
}
