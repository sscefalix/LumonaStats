package lumona.world.stats.paper.task;

import lumona.world.stats.paper.LumonaStatsPaperPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.logging.Level;

/**
 * Периодический асинхронный flush накопленных счётчиков.
 * <p>
 * Интервал берётся из {@code storage.flush-interval-seconds} (минимум 1 секунда).
 * Исключения из задачи не выходят наружу — логируются.
 */
public final class StatsFlushTask {

    private final LumonaStatsPaperPlugin plugin;
    private BukkitTask task;

    public StatsFlushTask(final LumonaStatsPaperPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Запускает таймер (или перезапускает с актуальным интервалом).
     */
    public synchronized void start() {
        restart();
    }

    /**
     * Перезапускает таймер с интервалом из текущего конфига.
     */
    public synchronized void restart() {
        cancelCurrent();
        final int seconds = Math.max(1, plugin.config().settings().flushIntervalSeconds());
        final long periodTicks = seconds * 20L;
        task = plugin.tasks().runTimerAsync(periodTicks, periodTicks, this::runFlush);
    }

    /**
     * Останавливает таймер.
     */
    public synchronized void stop() {
        cancelCurrent();
    }

    private void cancelCurrent() {
        if (task == null) {
            return;
        }
        try {
            plugin.tasks().cancel(task);
        } catch (final RuntimeException e) {
            try {
                task.cancel();
            } catch (final RuntimeException ignored) {
                // таймер уже мог быть отменён движком при выключении
            }
        }
        task = null;
    }

    private void runFlush() {
        try {
            plugin.service().flush().whenComplete((result, error) -> {
                if (error != null) {
                    plugin.getLogger().log(Level.WARNING, "Ошибка планового flush статистики LumonaStats", error);
                }
            });
        } catch (final Throwable error) {
            plugin.getLogger().log(Level.WARNING, "Ошибка планового flush статистики LumonaStats", error);
        }
    }
}
