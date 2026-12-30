package lumona.world.stats.velocity.service;

import lumona.world.stats.velocity.config.StatsVelocityConfig;
import lumona.world.stats.velocity.model.DayState;
import lumona.world.stats.velocity.model.JoinData;
import lumona.world.stats.velocity.model.OpenSession;
import lumona.world.stats.velocity.model.OpenSessionRecord;
import lumona.world.stats.velocity.model.SessionClose;
import lumona.world.stats.velocity.storage.StatsStore;
import lumona.world.stats.velocity.util.DayMath;
import lumona.world.stats.velocity.util.MoscowDay;
import lumona.world.stats.velocity.util.SessionMath;
import lumona.world.stats.velocity.util.ThrowableUtil;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Ведёт сессии игроков на уровне прокси: вход, смена backend-сервера, выход,
 * heartbeat, активные дни/серии и восстановление зависших сессий после сбоя.
 * <p>
 * Состояние открытых сессий хранится в памяти ({@link ConcurrentHashMap}), а все
 * обращения к БД выполняются асинхронно и сериализуются по UUID игрока, чтобы
 * события входа/смены сервера/выхода не нарушали порядок записи. Методы никогда
 * не блокируют event-loop.
 */
public final class SessionService implements SessionLookup {

    private final StatsStore store;
    private final StatsVelocityConfig config;
    private final SessionEventPublisher events;
    private final Logger logger;
    private final LongSupplier nowMillis;
    private final ConcurrentHashMap<String, SessionState> sessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CompletableFuture<Void>> writeTails = new ConcurrentHashMap<>();
    private final AtomicInteger pendingWrites = new AtomicInteger();
    private volatile CompletableFuture<Void> recovery = CompletableFuture.completedFuture(null);

    public SessionService(
        final StatsStore store,
        final StatsVelocityConfig config,
        final SessionEventPublisher events,
        final Logger logger,
        final LongSupplier nowMillis
    ) {
        this.store = Objects.requireNonNull(store, "store");
        this.config = Objects.requireNonNull(config, "config");
        this.events = Objects.requireNonNull(events, "events");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.nowMillis = Objects.requireNonNull(nowMillis, "nowMillis");
    }

    /**
     * Обрабатывает вход игрока на прокси: создаёт сессию в памяти и асинхронно
     * открывает её в БД. Если у игрока оставалась открытая сессия (аномалия),
     * она закрывается с причиной {@code reconnect}.
     */
    public synchronized void recordJoin(final UUID playerId, final String username, final String server) {
        Objects.requireNonNull(playerId, "playerId");
        final long now = nowMillis.getAsLong();
        final String uuid = canonical(playerId.toString());
        final String player = SessionMath.truncate(username == null ? "" : username, 32);
        final String initialServer = SessionMath.truncate(server == null ? "" : server.trim(), 64);
        final SessionState previous = sessions.remove(uuid);
        if (previous != null) {
            closeState(previous, now, "reconnect");
        }
        final SessionState state = new SessionState(uuid, player, initialServer, now);
        sessions.put(uuid, state);
        enqueue(uuid, "открыть сессию игрока " + player, () -> openSession(state, initialServer, now));
        if (!store.available()) {
            logger.warn("PostgreSQL недоступен — сессия игрока {} учитывается только в памяти.", player);
        }
        events.publishJoin(uuid, player, initialServer, now);
    }

    /**
     * Обновляет backend-сервер открытой сессии, не разрывая её.
     */
    public synchronized void recordServerChange(final UUID playerId, final String server) {
        if (playerId == null) {
            return;
        }
        final String uuid = canonical(playerId.toString());
        final SessionState state = sessions.get(uuid);
        if (state == null || state.closed.get()) {
            return;
        }
        final String next = SessionMath.truncate(server == null ? "" : server.trim(), 64);
        synchronized (state) {
            if (state.server.equals(next)) {
                return;
            }
            state.server = next;
        }
        final long now = nowMillis.getAsLong();
        enqueue(uuid, "обновить сервер игрока " + state.player,
            () -> store.updateServer(uuid, state.sessionId, next, now));
    }

    /**
     * Обрабатывает выход игрока с прокси: закрывает сессию ({@code quit}),
     * прибавляет длительность к времени игры и снимает игрока с онлайна.
     * Повторный вызов для уже закрытой сессии игнорируется.
     */
    public synchronized void recordLeave(final UUID playerId) {
        if (playerId == null) {
            return;
        }
        final SessionState state = sessions.remove(canonical(playerId.toString()));
        if (state != null) {
            closeState(state, nowMillis.getAsLong(), "quit");
        }
    }

    /**
     * Периодический heartbeat: обновляет heartbeat в памяти, сохраняет его в БД
     * не чаще {@code storage.heartbeat-save-interval-seconds} и засчитывает новый
     * московский день для онлайн-игроков (в том числе в полночь без переподключения).
     */
    public void heartbeat() {
        final List<SessionState> snapshot = new ArrayList<>(sessions.values());
        if (snapshot.isEmpty()) {
            return;
        }
        final long now = nowMillis.getAsLong();
        final int today = (int) MoscowDay.dayNumber(now);
        final long saveIntervalMillis = Math.max(1L, config.heartbeatSaveIntervalSeconds() * 1000L);
        for (final SessionState state : snapshot) {
            if (state.closed.get() || sessions.get(state.uuid) != state) {
                continue;
            }
            state.heartbeat = now;
            if (!state.initialized) {
                continue;
            }
            if (state.day.lastActiveDay() != today) {
                state.day = DayMath.applyDay(state.day, today);
                state.dayDirty = true;
            }
            if (state.dayDirty) {
                final DayState daySnapshot = state.day;
                state.dayDirty = false;
                if (state.closed.get() || sessions.get(state.uuid) != state) {
                    continue;
                }
                enqueue(state.uuid, "обновить активный день игрока " + state.player,
                    () -> store.applyDayActivity(state.uuid, daySnapshot, now))
                    .whenComplete((ignored, error) -> {
                        if (error != null && state.day.lastActiveDay() == daySnapshot.lastActiveDay()) {
                            state.dayDirty = true;
                        }
                    });
            }
            if (state.lastSavedHeartbeat == 0L || now - state.lastSavedHeartbeat >= saveIntervalMillis) {
                state.lastSavedHeartbeat = now;
                enqueue(state.uuid, "сохранить heartbeat игрока " + state.player,
                    () -> persistProgress(state, now))
                    .whenComplete((ignored, error) -> {
                        if (error != null) {
                            state.lastSavedHeartbeat = 0L;
                        }
                    });
            }
        }
    }

    /**
     * Принудительно сохраняет heartbeat всех открытых сессий (команда flush).
     *
     * @return future с числом сессий, для которых heartbeat поставлен в очередь записи
     */
    public CompletableFuture<Integer> flush() {
        if (!store.available()) {
            return CompletableFuture.completedFuture(0);
        }
        final long now = nowMillis.getAsLong();
        final List<CompletableFuture<Void>> steps = new ArrayList<>();
        for (final SessionState state : new ArrayList<>(sessions.values())) {
            if (state.closed.get() || sessions.get(state.uuid) != state) {
                continue;
            }
            state.heartbeat = now;
            state.lastSavedHeartbeat = now;
            steps.add(enqueue(state.uuid, "сохранить heartbeat игрока " + state.player,
                () -> persistProgress(state, now)));
        }
        return CompletableFuture.allOf(steps.toArray(CompletableFuture[]::new))
            .thenApply(ignored -> steps.size());
    }

    /**
     * Закрывает все открытые сессии с причиной {@code shutdown}.
     *
     * @return future завершения всех поставленных в очередь записей
     */
    public synchronized CompletableFuture<Void> shutdown() {
        final long now = nowMillis.getAsLong();
        final List<CompletableFuture<Void>> steps = new ArrayList<>();
        for (final String uuid : List.copyOf(sessions.keySet())) {
            final SessionState state = sessions.remove(uuid);
            if (state != null) {
                steps.add(closeState(state, now, "shutdown"));
            }
        }
        // Дожидаемся также ранее поставленных в очередь записей (например, недавних
        // выходов и смен сервера), чтобы при выключении не потерять изменения.
        steps.addAll(writeTails.values());
        return CompletableFuture.allOf(steps.toArray(CompletableFuture[]::new));
    }

    /**
     * Закрывает в БД все открытые сессии, оставшиеся после сбоя прокси: причина
     * {@code crash}, {@code left_at = heartbeat} (или {@code joined_at}, если heartbeat
     * не записан), длительность прибавляется к времени игры игрока.
     *
     * @return future с числом закрытых сессий
     */
    public synchronized CompletableFuture<Integer> recoverStaleSessions() {
        if (!store.available()) {
            return CompletableFuture.completedFuture(0);
        }
        final long now = nowMillis.getAsLong();
        final CompletableFuture<Integer> work;
        try {
            work = store.findOpenSessions().thenCompose(openSessions -> {
                    if (openSessions == null || openSessions.isEmpty()) {
                        return CompletableFuture.completedFuture(0);
                    }
                    final List<CompletableFuture<Boolean>> futures = new ArrayList<>(openSessions.size());
                    for (final OpenSessionRecord session : openSessions) {
                        final long leftAt = SessionMath.crashLeftAt(session.joinedAt(), session.heartbeat());
                        final long duration = SessionMath.durationSeconds(session.joinedAt(), leftAt);
                        final long credited = Math.min(duration, Math.max(0L, session.durationSeconds()));
                        final long playtimeDelta = Math.max(0L, duration - credited);
                        futures.add(store.closeCrashedSession(
                            session.id(), session.uuid(), leftAt, duration, playtimeDelta, now));
                    }
                    return CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).thenApply(ignored -> {
                        int recovered = 0;
                        for (final CompletableFuture<Boolean> future : futures) {
                            if (Boolean.TRUE.equals(future.getNow(false))) {
                                recovered++;
                            }
                        }
                        return recovered;
                    });
                })
                .whenComplete((recovered, error) -> {
                    if (error != null) {
                        logger.warn("Не удалось восстановить зависшие сессии LumonaStats: {}",
                            ThrowableUtil.message(error));
                    } else if (recovered != null && recovered > 0) {
                        logger.info("Закрыто зависших сессий LumonaStats после сбоя: {}", recovered);
                    }
                });
        } catch (final RuntimeException error) {
            logger.warn("Не удалось запустить восстановление сессий LumonaStats: {}", ThrowableUtil.message(error));
            return CompletableFuture.completedFuture(0);
        }
        // Новые сессии ждут завершения восстановления, чтобы recovery не закрыл только что открытую сессию
        recovery = work.handle((recovered, error) -> null);
        return work;
    }

    /**
     * @return количество открытых сессий в памяти
     */
    public int openSessionCount() {
        return sessions.size();
    }

    /**
     * @return приблизительное число незавершённых операций записи в БД (очередь)
     */
    public int pendingWrites() {
        return pendingWrites.get();
    }

    @Override
    public Optional<OpenSession> find(final String uuid) {
        if (uuid == null) {
            return Optional.empty();
        }
        final SessionState state = sessions.get(canonical(uuid));
        if (state == null || state.closed.get()) {
            return Optional.empty();
        }
        return Optional.of(new OpenSession(
            state.uuid, state.player, state.server, state.sessionId,
            state.joinedAt, state.heartbeat, state.creditedSeconds));
    }

    @Override
    public synchronized void resetLiveTime(final String uuid) {
        if (uuid == null) {
            return;
        }
        final SessionState state = sessions.get(canonical(uuid));
        if (state == null || state.closed.get()) {
            return;
        }
        final long now = nowMillis.getAsLong();
        state.joinedAt = now;
        state.heartbeat = now;
        state.lastSavedHeartbeat = now;
        state.creditedSeconds = 0L;
        state.day = DayState.EMPTY;
        state.dayDirty = false;
    }

    private CompletableFuture<Void> openSession(
        final SessionState state,
        final String initialServer,
        final long joinedAt
    ) {
        final CompletableFuture<Void> recoveryWait = recovery;
        return recoveryWait.thenCompose(ignored -> store.findByUuid(state.uuid).thenCompose(existing -> {
            final long dayNumber = MoscowDay.dayNumber(joinedAt);
            final DayState base = existing == null ? DayState.EMPTY : existing.dayState();
            final DayState nextDay = DayMath.applyDay(base, dayNumber);
            final long firstJoin = existing == null || existing.firstJoin() <= 0L
                ? joinedAt
                : Math.min(existing.firstJoin(), joinedAt);
            state.day = nextDay;
            state.initialized = true;
            final JoinData data = new JoinData(state.uuid, state.player, initialServer, joinedAt, firstJoin, nextDay);
            return store.startSession(data).thenApply(sessionId -> {
                state.sessionId = sessionId == null ? 0L : sessionId;
                return null;
            });
        }));
    }

    private CompletableFuture<Void> closeState(final SessionState state, final long leftAt, final String reason) {
        if (!state.closed.compareAndSet(false, true)) {
            return CompletableFuture.completedFuture(null);
        }
        final long duration = SessionMath.durationSeconds(state.joinedAt, leftAt);
        final String server = state.server;
        final CompletableFuture<Void> step = enqueue(state.uuid, "закрыть сессию игрока " + state.player, () -> {
            final long credited = Math.min(duration, Math.max(0L, state.creditedSeconds));
            final long finalDuration = Math.max(duration, credited);
            final long playtimeDelta = finalDuration - credited;
            final SessionClose close = new SessionClose(
                state.uuid, state.sessionId, leftAt, finalDuration, playtimeDelta, reason);
            return store.closeSession(close)
                .thenRun(() -> state.creditedSeconds = Math.max(state.creditedSeconds, finalDuration));
        });
        events.publishLeave(state.uuid, state.player, server, leftAt, duration);
        return step;
    }

    /**
     * Сохраняет heartbeat и начисляет в БД время, прошедшее с прошлого начисления.
     * Вызывается только внутри очереди записей игрока, поэтому creditedSeconds
     * меняется последовательно и время не задваивается при ошибке/повторе.
     */
    private CompletableFuture<Void> persistProgress(final SessionState state, final long now) {
        final long elapsed = SessionMath.durationSeconds(state.joinedAt, now);
        final long credited = Math.max(0L, state.creditedSeconds);
        final long duration = Math.max(elapsed, credited);
        final long delta = Math.max(0L, duration - credited);
        return store.saveHeartbeat(state.uuid, state.sessionId, now, duration, delta)
            .thenRun(() -> {
                if (duration > state.creditedSeconds) {
                    state.creditedSeconds = duration;
                }
            });
    }

    /**
     * Ставит операцию в очередь записей игрока: следующая операция для того же
     * UUID выполняется только после завершения предыдущей.
     */
    private CompletableFuture<Void> enqueue(
        final String uuid,
        final String action,
        final Supplier<CompletableFuture<Void>> stepSupplier
    ) {
        final CompletableFuture<Void> step = new CompletableFuture<>();
        pendingWrites.incrementAndGet();
        writeTails.compute(uuid, (key, tail) -> {
            final CompletableFuture<Void> base = tail == null ? CompletableFuture.completedFuture(null) : tail;
            base.whenComplete((ignored, previousError) -> {
                final CompletableFuture<Void> operation;
                try {
                    final CompletableFuture<Void> result = stepSupplier.get();
                    operation = result == null ? CompletableFuture.completedFuture(null) : result;
                } catch (final RuntimeException error) {
                    step.completeExceptionally(error);
                    return;
                }
                operation.whenComplete((result, error) -> {
                    if (error != null) {
                        step.completeExceptionally(error);
                    } else {
                        step.complete(null);
                    }
                });
            });
            return step;
        });
        step.whenComplete((ignored, error) -> {
            pendingWrites.decrementAndGet();
            if (error != null) {
                logger.warn("Не удалось {}: {}", action, ThrowableUtil.message(error));
            }
            writeTails.remove(uuid, step);
        });
        return step;
    }

    private static String canonical(final String uuid) {
        return uuid == null ? "" : uuid.trim().toLowerCase(Locale.ROOT);
    }

    private static final class SessionState {
        private final String uuid;
        private final String player;
        private final AtomicBoolean closed = new AtomicBoolean();
        private volatile String server;
        private volatile long sessionId;
        private volatile long joinedAt;
        private volatile long heartbeat;
        private volatile long lastSavedHeartbeat;
        private volatile long creditedSeconds;
        private volatile DayState day = DayState.EMPTY;
        private volatile boolean initialized;
        private volatile boolean dayDirty;

        private SessionState(final String uuid, final String player, final String server, final long joinedAt) {
            this.uuid = uuid;
            this.player = player;
            this.server = server;
            this.joinedAt = joinedAt;
            this.heartbeat = joinedAt;
            this.lastSavedHeartbeat = joinedAt;
        }
    }
}
