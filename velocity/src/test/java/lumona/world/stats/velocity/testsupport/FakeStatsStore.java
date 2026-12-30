package lumona.world.stats.velocity.testsupport;

import lumona.world.stats.common.model.StatsMetric;
import lumona.world.stats.velocity.model.DayState;
import lumona.world.stats.velocity.model.JoinData;
import lumona.world.stats.velocity.model.LeaderboardRow;
import lumona.world.stats.velocity.model.OpenSessionRecord;
import lumona.world.stats.velocity.model.PlayerRecord;
import lumona.world.stats.velocity.model.ResetScope;
import lumona.world.stats.velocity.model.SessionClose;
import lumona.world.stats.velocity.model.SyncBatch;
import lumona.world.stats.velocity.storage.StatsStore;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Фейковое in-memory хранилище для тестов сервисов без PostgreSQL.
 */
public final class FakeStatsStore implements StatsStore {

    public boolean available = true;
    public RuntimeException readFailure;
    public RuntimeException writeFailure;
    public final Map<String, PlayerRecord> players = new LinkedHashMap<>();
    public final Map<Long, SessionRow> sessions = new LinkedHashMap<>();
    public final List<ChangeRow> changes = new ArrayList<>();
    public final List<ResetCall> resets = new ArrayList<>();
    public long nextSessionId = 1L;
    public long nextSeq = 1L;
    public int lastLeaderboardLimit = -1;
    public int lastLeaderboardOffset = -1;
    public int lastSyncLimit = -1;
    public long lastCleanupSessionsBefore = -1L;
    public long lastCleanupChangesBefore = -1L;

    public static final class SessionRow {
        public final long id;
        public final String uuid;
        public final String player;
        public String server;
        public final long joinedAt;
        public Long leftAt;
        public long heartbeat;
        public long durationSeconds;
        public String closeReason = "";

        SessionRow(final long id, final String uuid, final String player, final String server, final long joinedAt) {
            this.id = id;
            this.uuid = uuid;
            this.player = player;
            this.server = server;
            this.joinedAt = joinedAt;
            this.heartbeat = joinedAt;
        }
    }

    public record ChangeRow(long seq, String uuid, long at) {
    }

    public record ResetCall(String uuid, ResetScope scope, long at) {
    }

    public void putPlayer(final PlayerRecord record) {
        players.put(key(record.uuid()), record);
    }

    public PlayerRecord player(final String uuid) {
        return players.get(key(uuid));
    }

    public List<SessionRow> openRows() {
        final List<SessionRow> open = new ArrayList<>();
        for (final SessionRow row : sessions.values()) {
            if (row.leftAt == null) {
                open.add(row);
            }
        }
        return open;
    }

    @Override
    public boolean available() {
        return available;
    }

    @Override
    public CompletableFuture<PlayerRecord> findByUuid(final String uuid) {
        if (!available) {
            return CompletableFuture.completedFuture(null);
        }
        if (readFailure != null) {
            return CompletableFuture.failedFuture(readFailure);
        }
        return CompletableFuture.completedFuture(players.get(key(uuid)));
    }

    @Override
    public CompletableFuture<PlayerRecord> findByNickname(final String nickname) {
        if (!available) {
            return CompletableFuture.completedFuture(null);
        }
        if (readFailure != null) {
            return CompletableFuture.failedFuture(readFailure);
        }
        if (nickname == null) {
            return CompletableFuture.completedFuture(null);
        }
        for (final PlayerRecord record : players.values()) {
            if (record.player().equalsIgnoreCase(nickname.trim())) {
                return CompletableFuture.completedFuture(record);
            }
        }
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletableFuture<Long> startSession(final JoinData data) {
        if (!available) {
            return CompletableFuture.completedFuture(0L);
        }
        if (writeFailure != null) {
            return CompletableFuture.failedFuture(writeFailure);
        }
        final String uuid = key(data.uuid());
        final PlayerRecord existing = players.get(uuid);
        final long sessionId = nextSessionId++;
        final SessionRow row = new SessionRow(sessionId, uuid, data.player(), data.server(), data.at());
        sessions.put(sessionId, row);
        final PlayerRecord updated;
        if (existing == null) {
            updated = PlayerBuilder.named(uuid, data.player())
                .server(data.server())
                .online(true)
                .firstJoin(data.firstJoin())
                .lastSeen(data.at())
                .heartbeat(data.at())
                .playtime(0L)
                .days(data.day())
                .revision(1L)
                .updatedAt(data.at())
                .build();
        } else {
            final DayState day = data.day();
            updated = PlayerBuilder.from(existing)
                .server(data.server())
                .online(true)
                .firstJoin(data.firstJoin())
                .lastSeen(data.at())
                .heartbeat(data.at())
                .days(day)
                .revision(existing.revision() + 1L)
                .updatedAt(data.at())
                .build();
        }
        players.put(uuid, updated);
        addChange(uuid, data.at());
        return CompletableFuture.completedFuture(sessionId);
    }

    @Override
    public CompletableFuture<Void> closeSession(final SessionClose close) {
        if (!available) {
            return CompletableFuture.completedFuture(null);
        }
        if (writeFailure != null) {
            return CompletableFuture.failedFuture(writeFailure);
        }
        final String uuid = key(close.uuid());
        if (close.sessionId() > 0L) {
            final SessionRow row = sessions.get(close.sessionId());
            if (row == null || row.leftAt != null || !row.uuid.equals(uuid)) {
                return CompletableFuture.completedFuture(null);
            }
            row.leftAt = close.leftAt();
            row.durationSeconds = close.durationSeconds();
            row.closeReason = close.reason();
        }
        final PlayerRecord existing = players.get(uuid);
        if (existing != null) {
            players.put(uuid, PlayerBuilder.from(existing)
                .playtime(existing.playtimeSeconds() + close.playtimeDeltaSeconds())
                .online(false)
                .lastSeen(close.leftAt())
                .heartbeat(Math.max(existing.heartbeat(), close.leftAt()))
                .revision(existing.revision() + 1L)
                .updatedAt(close.leftAt())
                .build());
            addChange(uuid, close.leftAt());
        }
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletableFuture<Void> updateServer(
        final String uuid,
        final long sessionId,
        final String server,
        final long at
    ) {
        if (!available) {
            return CompletableFuture.completedFuture(null);
        }
        if (writeFailure != null) {
            return CompletableFuture.failedFuture(writeFailure);
        }
        final String key = key(uuid);
        final SessionRow row = sessions.get(sessionId);
        if (sessionId > 0L && row != null && row.leftAt == null && row.uuid.equals(key)) {
            row.server = server;
        }
        final PlayerRecord existing = players.get(key);
        if (existing != null) {
            players.put(key, PlayerBuilder.from(existing)
                .server(server)
                .revision(existing.revision() + 1L)
                .updatedAt(at)
                .build());
            addChange(key, at);
        }
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletableFuture<Void> saveHeartbeat(
        final String uuid,
        final long sessionId,
        final long at,
        final long durationSeconds,
        final long playtimeDeltaSeconds
    ) {
        if (!available) {
            return CompletableFuture.completedFuture(null);
        }
        if (writeFailure != null) {
            return CompletableFuture.failedFuture(writeFailure);
        }
        final String key = key(uuid);
        final SessionRow row = sessions.get(sessionId);
        if (sessionId > 0L && row != null && row.leftAt == null && row.uuid.equals(key)) {
            row.heartbeat = at;
            row.durationSeconds = Math.max(0L, durationSeconds);
        }
        final PlayerRecord existing = players.get(key);
        if (existing != null) {
            final PlayerBuilder builder = PlayerBuilder.from(existing)
                .heartbeat(at)
                .lastSeen(at);
            if (playtimeDeltaSeconds > 0L) {
                builder.playtime(existing.playtimeSeconds() + playtimeDeltaSeconds)
                    .revision(existing.revision() + 1L)
                    .updatedAt(at);
            }
            players.put(key, builder.build());
            if (playtimeDeltaSeconds > 0L) {
                addChange(key, at);
            }
        }
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletableFuture<Void> applyDayActivity(final String uuid, final DayState day, final long at) {
        if (!available) {
            return CompletableFuture.completedFuture(null);
        }
        if (writeFailure != null) {
            return CompletableFuture.failedFuture(writeFailure);
        }
        final String key = key(uuid);
        final PlayerRecord existing = players.get(key);
        if (existing != null) {
            players.put(key, PlayerBuilder.from(existing)
                .days(day)
                .revision(existing.revision() + 1L)
                .updatedAt(at)
                .build());
            addChange(key, at);
        }
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletableFuture<List<OpenSessionRecord>> findOpenSessions() {
        if (!available) {
            return CompletableFuture.completedFuture(List.of());
        }
        if (readFailure != null) {
            return CompletableFuture.failedFuture(readFailure);
        }
        final List<OpenSessionRecord> open = new ArrayList<>();
        for (final SessionRow row : sessions.values()) {
            if (row.leftAt == null) {
                open.add(new OpenSessionRecord(
                    row.id, row.uuid, row.joinedAt, row.heartbeat, row.durationSeconds));
            }
        }
        return CompletableFuture.completedFuture(open);
    }

    @Override
    public CompletableFuture<Boolean> closeCrashedSession(
        final long sessionId,
        final String uuid,
        final long leftAt,
        final long durationSeconds,
        final long playtimeDeltaSeconds,
        final long at
    ) {
        if (!available) {
            return CompletableFuture.completedFuture(false);
        }
        if (writeFailure != null) {
            return CompletableFuture.failedFuture(writeFailure);
        }
        final String key = key(uuid);
        final SessionRow row = sessions.get(sessionId);
        if (row == null || row.leftAt != null || !row.uuid.equals(key)) {
            return CompletableFuture.completedFuture(false);
        }
        row.leftAt = leftAt;
        row.durationSeconds = durationSeconds;
        row.closeReason = "crash";
        final PlayerRecord existing = players.get(key);
        if (existing != null) {
            players.put(key, PlayerBuilder.from(existing)
                .playtime(existing.playtimeSeconds() + playtimeDeltaSeconds)
                .online(false)
                .lastSeen(Math.max(existing.lastSeen(), leftAt))
                .revision(existing.revision() + 1L)
                .updatedAt(at)
                .build());
            addChange(key, at);
        }
        return CompletableFuture.completedFuture(true);
    }

    @Override
    public CompletableFuture<List<LeaderboardRow>> topPlayers(
        final StatsMetric metric,
        final int limit,
        final int offset
    ) {
        lastLeaderboardLimit = limit;
        lastLeaderboardOffset = offset;
        if (!available) {
            return CompletableFuture.completedFuture(List.of());
        }
        if (readFailure != null) {
            return CompletableFuture.failedFuture(readFailure);
        }
        final List<PlayerRecord> sorted = new ArrayList<>(players.values());
        sorted.sort(Comparator
            .comparingLong((PlayerRecord record) -> rawValue(record, metric)).reversed()
            .thenComparing(record -> record.player().toLowerCase(Locale.ROOT))
            .thenComparing(record -> record.uuid().toLowerCase(Locale.ROOT)));
        final List<LeaderboardRow> rows = new ArrayList<>();
        for (int i = Math.max(0, offset); i < sorted.size() && rows.size() < limit; i++) {
            final PlayerRecord record = sorted.get(i);
            rows.add(new LeaderboardRow(record.uuid(), record.player(), rawValue(record, metric)));
        }
        return CompletableFuture.completedFuture(rows);
    }

    @Override
    public CompletableFuture<Integer> countPlayers() {
        if (!available) {
            return CompletableFuture.completedFuture(0);
        }
        if (readFailure != null) {
            return CompletableFuture.failedFuture(readFailure);
        }
        return CompletableFuture.completedFuture(players.size());
    }

    @Override
    public CompletableFuture<SyncBatch> sync(final long cursor, final int limit) {
        lastSyncLimit = limit;
        if (!available) {
            return CompletableFuture.completedFuture(new SyncBatch(cursor, false, List.of()));
        }
        if (readFailure != null) {
            return CompletableFuture.failedFuture(readFailure);
        }
        final List<ChangeRow> matching = new ArrayList<>();
        for (final ChangeRow row : changes) {
            if (row.seq() > cursor) {
                matching.add(row);
            }
        }
        matching.sort(Comparator.comparingLong(ChangeRow::seq));
        final boolean hasMore = matching.size() > limit;
        final List<ChangeRow> page = hasMore ? matching.subList(0, limit) : matching;
        if (page.isEmpty()) {
            return CompletableFuture.completedFuture(new SyncBatch(cursor, false, List.of()));
        }
        final long newCursor = page.getLast().seq();
        final LinkedHashSet<String> uuids = new LinkedHashSet<>();
        for (final ChangeRow row : page) {
            uuids.add(row.uuid());
        }
        final List<PlayerRecord> result = new ArrayList<>();
        for (final String uuid : uuids) {
            final PlayerRecord record = players.get(uuid);
            if (record != null) {
                result.add(record);
            }
        }
        return CompletableFuture.completedFuture(new SyncBatch(newCursor, hasMore, result));
    }

    @Override
    public CompletableFuture<Boolean> reset(final String uuid, final ResetScope scope, final long at) {
        final String key = key(uuid);
        resets.add(new ResetCall(key, scope, at));
        if (!available) {
            return CompletableFuture.completedFuture(false);
        }
        if (readFailure != null) {
            return CompletableFuture.failedFuture(readFailure);
        }
        final PlayerRecord existing = players.get(key);
        if (existing == null) {
            return CompletableFuture.completedFuture(false);
        }
        final PlayerBuilder builder = PlayerBuilder.from(existing).revision(existing.revision() + 1L).updatedAt(at);
        if (scope == ResetScope.COUNTERS || scope == ResetScope.ALL) {
            builder.counters(0, 0, 0, 0, 0, 0, 0);
        }
        if (scope == ResetScope.TIME || scope == ResetScope.ALL) {
            builder.playtime(0L).days(0, 0, 0, 0);
        }
        players.put(key, builder.build());
        addChange(key, at);
        return CompletableFuture.completedFuture(true);
    }

    @Override
    public CompletableFuture<Integer> cleanup(final long sessionsBefore, final long changesBefore) {
        lastCleanupSessionsBefore = sessionsBefore;
        lastCleanupChangesBefore = changesBefore;
        if (!available) {
            return CompletableFuture.completedFuture(0);
        }
        if (writeFailure != null) {
            return CompletableFuture.failedFuture(writeFailure);
        }
        int removed = 0;
        final List<Long> removeSessions = new ArrayList<>();
        for (final SessionRow row : sessions.values()) {
            if (row.leftAt != null && row.leftAt < sessionsBefore) {
                removeSessions.add(row.id);
            }
        }
        for (final Long id : removeSessions) {
            sessions.remove(id);
            removed++;
        }
        final List<ChangeRow> removeChanges = new ArrayList<>();
        for (final ChangeRow row : changes) {
            if (row.at() < changesBefore) {
                removeChanges.add(row);
            }
        }
        changes.removeAll(removeChanges);
        removed += removeChanges.size();
        return CompletableFuture.completedFuture(removed);
    }

    public void addChange(final String uuid, final long at) {
        changes.add(new ChangeRow(nextSeq++, key(uuid), at));
    }

    public static long rawValue(final PlayerRecord record, final StatsMetric metric) {
        return switch (metric) {
            case PLAYTIME -> record.playtimeSeconds();
            case PLAYER_KILLS -> record.playerKills();
            case MOB_KILLS -> record.mobKills();
            case DEATHS -> record.deaths();
            case BLOCKS_MINED -> record.blocksMined();
            case BLOCKS_PLACED -> record.blocksPlaced();
            case DISTANCE -> record.distanceCm();
            case ACTIVE_DAYS -> record.activeDays();
            case STREAK -> record.bestStreak();
            case ADVANCEMENTS -> record.advancements();
        };
    }

    private static String key(final String uuid) {
        return uuid == null ? "" : uuid.trim().toLowerCase(Locale.ROOT);
    }
}
