package lumona.world.stats.velocity.service;

import lumona.world.enginevelocity.Lumona;
import lumona.world.enginevelocity.api.integration.RedisMessage;
import lumona.world.enginevelocity.api.module.LumonaModule;
import lumona.world.enginevelocity.api.storage.RedisStorage;
import lumona.world.stats.velocity.rpc.SessionJoinEvent;
import lumona.world.stats.velocity.rpc.SessionLeaveEvent;
import lumona.world.stats.velocity.util.ThrowableUtil;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Публикация событий сессий {@code events/session/join} и {@code events/session/leave}.
 * <p>
 * Публикация необязательна: если Redis недоступен, событие пропускается без ошибок;
 * ошибки отправки логируются и не влияют на сервис сессий.
 */
public final class SessionEventPublisher {

    private final Supplier<@Nullable RedisStorage> redisSupplier;
    private final Logger logger;

    public SessionEventPublisher(final Supplier<@Nullable RedisStorage> redisSupplier, final Logger logger) {
        this.redisSupplier = Objects.requireNonNull(redisSupplier, "redisSupplier");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Издатель для модуля движка: каждый раз берёт актуальное представление Redis
     * (после reload хранилища представления пересоздаются).
     */
    public static SessionEventPublisher forModule(final LumonaModule module, final Logger logger) {
        Objects.requireNonNull(module, "module");
        return new SessionEventPublisher(() -> {
            try {
                return Lumona.require().storage().redis(module);
            } catch (final RuntimeException error) {
                return null;
            }
        }, logger);
    }

    public void publishJoin(final String uuid, final String player, final String server, final long at) {
        publish(new SessionJoinEvent(uuid, player, server == null ? "" : server, at));
    }

    public void publishLeave(
        final String uuid,
        final String player,
        final String server,
        final long at,
        final long seconds
    ) {
        publish(new SessionLeaveEvent(uuid, player, server == null ? "" : server, at, seconds));
    }

    private void publish(final RedisMessage event) {
        final RedisStorage redis;
        try {
            redis = redisSupplier.get();
        } catch (final RuntimeException error) {
            return;
        }
        if (redis == null) {
            return;
        }
        try {
            redis.publishAsync(event).whenComplete((ignored, error) -> {
                if (error != null) {
                    logger.warn("Не удалось опубликовать событие сессии {}: {}",
                        event.getClass().getSimpleName(), ThrowableUtil.message(error));
                }
            });
        } catch (final RuntimeException error) {
            logger.warn("Не удалось опубликовать событие сессии {}: {}",
                event.getClass().getSimpleName(), ThrowableUtil.message(error));
        }
    }
}
