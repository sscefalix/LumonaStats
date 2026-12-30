package lumona.world.stats.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.plugin.Dependency;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import lumona.world.enginevelocity.LumonaEngine;
import lumona.world.stats.velocity.command.StatsCommand;
import lumona.world.stats.velocity.config.StatsVelocityConfig;
import lumona.world.stats.velocity.hook.SkinRestorerHook;
import lumona.world.stats.velocity.lang.StatsVelocityMessages;
import lumona.world.stats.velocity.listener.ProxySessionListener;
import lumona.world.stats.velocity.rpc.StatsRpcEndpoint;
import lumona.world.stats.velocity.service.GameProfileSkinResolver;
import lumona.world.stats.velocity.service.OnlineService;
import lumona.world.stats.velocity.service.SessionEventPublisher;
import lumona.world.stats.velocity.service.SessionService;
import lumona.world.stats.velocity.service.SkinResolver;
import lumona.world.stats.velocity.service.StatsService;
import lumona.world.stats.velocity.storage.StatsRepository;
import lumona.world.stats.velocity.task.SessionTasks;
import lumona.world.stats.velocity.util.ThrowableUtil;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Velocity-модуль LumonaStats: онлайн со скинами, сессии/время игры/дни/серии,
 * чтение статистики и лидербордов из PostgreSQL, RPC-сервер в Redis.
 */
@Plugin(
    id = "lumonastatsvelocity",
    name = "LumonaStatsVelocity",
    version = "1.0.0",
    description = "Статистика игроков Lumona: онлайн, сессии, лидерборды и RPC",
    authors = {"Lumona"},
    dependencies = {
        @Dependency(id = "lumonaenginevelocity"),
        @Dependency(id = "skinsrestorer", optional = true)
    }
)
public final class LumonaStatsVelocityPlugin extends LumonaEngine<LumonaStatsVelocityPlugin> {

    private StatsVelocityConfig config;
    private StatsVelocityMessages messages;
    private StatsRepository repository;
    private OnlineService onlineService;
    private SessionService sessionService;
    private StatsService statsService;
    private StatsRpcEndpoint rpcEndpoint;
    private SessionTasks sessionTasks;

    @Inject
    public LumonaStatsVelocityPlugin(
        final ProxyServer proxy,
        final Logger logger,
        @DataDirectory final Path dataFolder
    ) {
        super(proxy, logger, dataFolder);
    }

    @Override
    public LumonaStatsVelocityPlugin self() {
        return this;
    }

    /**
     * Пространство имён общих таблиц PostgreSQL и ключей остаётся
     * {@code lumonastats} — тем же, что у Paper-плагина {@code LumonaStats},
     * чтобы оба модуля работали с таблицами {@code lumonastats_*}. RPC-эндпоинты
     * при этом серверные, без имени плагина: {@code velocity:request/stats/...}.
     *
     * @return фиксированный namespace {@code lumonastats}
     */
    @Override
    public String namespace() {
        return "lumonastats";
    }

    @Override
    public void onStartup() {
        config = new StatsVelocityConfig(this);
        messages = new StatsVelocityMessages(this);
        repository = new StatsRepository(this);
        final SkinResolver profileResolver = new GameProfileSkinResolver();
        final SkinResolver skinResolver = proxy().getPluginManager().isLoaded(SkinRestorerHook.PLUGIN_ID)
            ? new SkinRestorerHook(profileResolver, logger())
            : profileResolver;
        onlineService = new OnlineService(proxy(), skinResolver, logger());
        sessionService = new SessionService(
            repository,
            config,
            SessionEventPublisher.forModule(this, logger(), task -> tasks().runAsync(task)),
            logger(),
            System::currentTimeMillis);
        statsService = new StatsService(repository, sessionService, config, System::currentTimeMillis, logger());
        rpcEndpoint = new StatsRpcEndpoint(this);
        sessionTasks = new SessionTasks(tasks(), sessionService, repository, config, logger(), System::currentTimeMillis);

        // Порядок важен: config/messages → tasks (таймеры) → repository → rpcEndpoint
        // (пересоздаёт подписки Redis после переинициализации хранилища).
        reloads().register(config, messages, sessionTasks, repository, rpcEndpoint);
        rpcEndpoint.reload();
        sessionTasks.start();

        // Запускаем восстановление зависших сессий до регистрации слушателей,
        // чтобы новые входы ждали завершения recovery и не были закрыты как crash.
        sessionService.recoverStaleSessions();

        listeners().register(new ProxySessionListener(this));
        commands().register(new StatsCommand(this));
    }

    @Override
    public void onShutdown() {
        final SessionTasks currentTasks = sessionTasks;
        if (currentTasks != null) {
            currentTasks.close();
        }
        final StatsRpcEndpoint endpoint = rpcEndpoint;
        if (endpoint != null) {
            endpoint.close();
        }
        final SessionService sessions = sessionService;
        if (sessions != null) {
            try {
                // Финальный flush при выключении прокси: ждём ограниченное время,
                // чтобы закрыть сессии в БД до остановки пулов ядра.
                sessions.shutdown().get(3, TimeUnit.SECONDS);
            } catch (final InterruptedException error) {
                Thread.currentThread().interrupt();
            } catch (final TimeoutException | ExecutionException | RuntimeException error) {
                logger().warn("Не удалось полностью сохранить сессии LumonaStats при выключении: {}",
                    ThrowableUtil.message(error));
            }
        }
        final StatsVelocityConfig currentConfig = config;
        if (currentConfig != null) {
            currentConfig.save();
        }
    }

    @Override
    protected String updateRepository() {
        return "sscefalix/LumonaStats";
    }

    public StatsVelocityConfig config() {
        return config;
    }

    public StatsVelocityMessages messages() {
        return messages;
    }

    public StatsRepository repository() {
        return repository;
    }

    public OnlineService onlineService() {
        return onlineService;
    }

    public SessionService sessionService() {
        return sessionService;
    }

    public StatsService statsService() {
        return statsService;
    }

    public StatsRpcEndpoint rpcEndpoint() {
        return rpcEndpoint;
    }
}
