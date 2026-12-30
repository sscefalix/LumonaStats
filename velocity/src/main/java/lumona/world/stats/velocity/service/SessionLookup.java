package lumona.world.stats.velocity.service;

import lumona.world.stats.velocity.model.OpenSession;

import java.util.Optional;

/**
 * Доступ сервисов к открытым сессиям игроков в памяти прокси.
 */
public interface SessionLookup {

    /**
     * @param uuid UUID игрока (регистр не важен)
     * @return открытая сессия игрока или пусто
     */
    Optional<OpenSession> find(String uuid);

    /**
     * Уведомляет сервис сессий о сбросе времени/дней игрока (чтобы живая сессия
     * не вернула старые значения при следующем heartbeat).
     */
    default void resetLiveTime(final String uuid) {
    }
}
