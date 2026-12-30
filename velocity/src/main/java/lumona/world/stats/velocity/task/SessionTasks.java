package lumona.world.stats.velocity.task;

import com.velocitypowered.api.scheduler.ScheduledTask;
import lumona.world.enginevelocity.api.reload.Reloadable;
import lumona.world.enginevelocity.api.task.TaskManager;
import lumona.world.stats.velocity.config.StatsVelocityConfig;
import lumona.world.stats.velocity.service.SessionService;
import lumona.world.stats.velocity.storage.StatsStore;
import lumona.world.stats.velocity.util.ThrowableUtil;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Периодические задачи LumonaStats: heartbeat сессий (с проверкой смены московского
 * дня) и очистка устаревших сессий/изменений. Таймеры создаются через
 * {@link TaskManager} и отменяются при выключении.
 */
public final class SessionTasks implements Reloadable {

    private static final long DAY_MILLIS = TimeUnit.DAYS.toMillis(1);

    private final TaskManager tasks;
    private final SessionService sessionService;
    private final StatsStore store;
    private final StatsVelocityConfig config;
    private final Logger logger;
    private final LongSupplier nowMillis;
    private volatile @Nullable ScheduledTask heartbeatTimer;
    private volatile @Nullable ScheduledTask cleanupTimer;

    public SessionTasks(
        final TaskManager tasks,
        final SessionService sessionService,
        final StatsStore store,
        final StatsVelocityConfig config,
        final Logger logger,
        final LongSupplier nowMillis
    ) {
        this.tasks = Objects.requireNonNull(tasks, "tasks");
        this.sessionService = Objects.requireNonNull(sessionService, "sessionService");
        this.store = Objects.requireNonNull(store, "store");
        this.config = Objects.requireNonNull(config, "config");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.nowMillis = Objects.requireNonNull(nowMillis, "nowMillis");
    }

    /**
     * Запускает таймеры heartbeat и очистки.
     */
    public synchronized void start() {
        restartTimers();
    }

    /**
     * Перезапускает таймеры с актуальными интервалами из конфига
     * (вызывается при {@code /enginevelocity reload}).
     */
    @Override
    public synchronized void reload() {
        restartTimers();
    }

    private void restartTimers() {
        cancelTimers();
        final Duration heartbeatPeriod = Duration.ofSeconds(config.heartbeatSeconds());
        heartbeatTimer = tasks.runTimerAsync(heartbeatPeriod, heartbeatPeriod, this::heartbeatTick);
        final Duration cleanupPeriod = Duration.ofMinutes(config.cleanupIntervalMinutes());
        cleanupTimer = tasks.runTimerAsync(cleanupPeriod, cleanupPeriod, this::cleanupTick);
    }

    /**
     * Отменяет таймеры (вызывается при выключении плагина).
     */
    public synchronized void close() {
        cancelTimers();
    }

    private void cancelTimers() {
        if (heartbeatTimer != null) {
            tasks.cancel(heartbeatTimer);
            heartbeatTimer = null;
        }
        if (cleanupTimer != null) {
            tasks.cancel(cleanupTimer);
            cleanupTimer = null;
        }
    }

    private void heartbeatTick() {
        try {
            sessionService.heartbeat();
        } catch (final RuntimeException error) {
            logger.warn("Ошибка задачи heartbeat сессий LumonaStats: {}", ThrowableUtil.message(error));
        }
    }

    private void cleanupTick() {
        try {
            if (!store.available()) {
                return;
            }
            final long now = nowMillis.getAsLong();
            final long sessionsBefore = now - config.sessionRetentionDays() * DAY_MILLIS;
            final long changesBefore = now - config.changesRetentionDays() * DAY_MILLIS;
            store.cleanup(sessionsBefore, changesBefore).whenComplete((deleted, error) -> {
                if (error != null) {
                    logger.warn("Не удалось очистить устаревшие сессии/изменения LumonaStats: {}",
                        ThrowableUtil.message(error));
                } else if (deleted != null && deleted > 0) {
                    logger.info("Очищено устаревших записей LumonaStats: {}", deleted);
                }
            });
        } catch (final RuntimeException error) {
            logger.warn("Ошибка задачи очистки LumonaStats: {}", ThrowableUtil.message(error));
        }
    }
}
