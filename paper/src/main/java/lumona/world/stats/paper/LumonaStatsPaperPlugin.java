package lumona.world.stats.paper;

import lumona.world.engine.LumonaEngine;
import lumona.world.stats.paper.command.StatsCommand;
import lumona.world.stats.paper.config.StatsPaperConfig;
import lumona.world.stats.paper.lang.StatsPaperMessages;
import lumona.world.stats.paper.listener.StatsListener;
import lumona.world.stats.paper.service.StatsCollectionService;
import lumona.world.stats.paper.storage.StatsPaperRepository;
import lumona.world.stats.paper.task.StatsFlushTask;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Paper-модуль LumonaStats: сбор игровых счётчиков и запись инкрементов в PostgreSQL.
 * <p>
 * Класс выполняет только композицию и регистрацию сервисов; бизнес-логика
 * находится в {@code service/}, SQL — в {@code storage/}, события — в {@code listener/}.
 */
public final class LumonaStatsPaperPlugin extends LumonaEngine<LumonaStatsPaperPlugin> {

    private @Nullable StatsPaperConfig config;
    private @Nullable StatsPaperMessages messages;
    private @Nullable StatsPaperRepository repository;
    private @Nullable StatsCollectionService service;
    private @Nullable StatsFlushTask flushTask;

    @Override
    public LumonaStatsPaperPlugin self() {
        return this;
    }

    @Override
    public void onStartup() {
        config = new StatsPaperConfig(this);
        messages = new StatsPaperMessages(this);
        repository = new StatsPaperRepository(this);
        repository.reload();
        service = new StatsCollectionService(repository, getLogger());
        flushTask = new StatsFlushTask(this);

        // Порядок важен: конфиг/сообщения → репозиторий → отложенный flush после
        // готовности схемы → перезапуск таймера с новым интервалом.
        reloads().register(
            config,
            messages,
            repository,
            () -> repository.whenReady().thenCompose(ignored -> service.flush()),
            flushTask::restart
        );

        listeners().register(new StatsListener(this));
        commands().register(new StatsCommand(this));
        flushTask.start();
    }

    @Override
    public void onShutdown() {
        final StatsFlushTask currentTask = flushTask;
        if (currentTask != null) {
            currentTask.stop();
        }
        final StatsPaperConfig currentConfig = config;
        if (currentConfig != null) {
            currentConfig.save();
        }
        final StatsPaperMessages currentMessages = messages;
        if (currentMessages != null) {
            currentMessages.save();
        }
        final StatsCollectionService currentService = service;
        if (currentService != null) {
            try {
                // Финальный flush с ограниченным ожиданием, чтобы не подвесить выключение при недоступной БД.
                currentService.flush().get(5L, TimeUnit.SECONDS);
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                getLogger().log(Level.WARNING, "Финальный flush статистики LumonaStats прерван", e);
            } catch (final Exception e) {
                getLogger().log(Level.WARNING, "Финальный flush статистики LumonaStats не завершён", e);
            }
        }
        config = null;
        messages = null;
        repository = null;
        service = null;
        flushTask = null;
    }

    @Override
    protected String updateRepository() {
        return "sscefalix/LumonaStats";
    }

    public StatsPaperConfig config() {
        final StatsPaperConfig current = config;
        if (current == null) {
            throw new IllegalStateException("StatsPaperConfig недоступен: плагин ещё не включён.");
        }
        return current;
    }

    public StatsPaperMessages messages() {
        final StatsPaperMessages current = messages;
        if (current == null) {
            throw new IllegalStateException("StatsPaperMessages недоступен: плагин ещё не включён.");
        }
        return current;
    }

    public StatsPaperRepository repository() {
        final StatsPaperRepository current = repository;
        if (current == null) {
            throw new IllegalStateException("StatsPaperRepository недоступен: плагин ещё не включён.");
        }
        return current;
    }

    public StatsCollectionService service() {
        final StatsCollectionService current = service;
        if (current == null) {
            throw new IllegalStateException("StatsCollectionService недоступен: плагин ещё не включён.");
        }
        return current;
    }

    public StatsFlushTask flushTask() {
        final StatsFlushTask current = flushTask;
        if (current == null) {
            throw new IllegalStateException("StatsFlushTask недоступен: плагин ещё не включён.");
        }
        return current;
    }
}
