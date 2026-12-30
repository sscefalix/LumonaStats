package lumona.world.stats.velocity.storage;

import lumona.world.stats.common.model.StatsMetric;
import lumona.world.stats.velocity.model.DayState;
import lumona.world.stats.velocity.model.JoinData;
import lumona.world.stats.velocity.model.LeaderboardRow;
import lumona.world.stats.velocity.model.OpenSessionRecord;
import lumona.world.stats.velocity.model.PlayerRecord;
import lumona.world.stats.velocity.model.ResetScope;
import lumona.world.stats.velocity.model.SessionClose;
import lumona.world.stats.velocity.model.SyncBatch;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Контракт хранилища LumonaStats для сервисов и тестов.
 * <p>
 * Все методы асинхронны. Если SQL-хранилище недоступно, методы возвращают уже
 * завершённые future с безопасным пустым значением (а не бросают исключение);
 * сервисы и RPC-эндпоинты дополнительно проверяют {@link #available()}.
 */
public interface StatsStore {

    /**
     * @return {@code true}, если SQL-хранилище подключено
     */
    boolean available();

    /**
     * @return запись игрока по UUID или {@code null}
     */
    CompletableFuture<PlayerRecord> findByUuid(String uuid);

    /**
     * @return запись игрока по нику без учёта регистра или {@code null}
     */
    CompletableFuture<PlayerRecord> findByNickname(String nickname);

    /**
     * Открывает сессию: обновляет/создаёт игрока ({@code online=true}, дни/серия,
     * {@code first_join}, {@code revision++}), вставляет открытую сессию и изменение.
     *
     * @return ID созданной сессии или {@code 0}
     */
    CompletableFuture<Long> startSession(JoinData data);

    /**
     * Закрывает сессию и прибавляет оставшуюся длительность ({@code playtimeDeltaSeconds})
     * к {@code playtime_seconds} игрока ({@code online=false}, {@code revision++}, изменение).
     */
    CompletableFuture<Void> closeSession(SessionClose close);

    /**
     * Обновляет backend-сервер открытой сессии и игрока ({@code revision++}, изменение).
     */
    CompletableFuture<Void> updateServer(String uuid, long sessionId, String server, long at);

    /**
     * Сохраняет heartbeat открытой сессии и игрока, а также начисляет
     * {@code playtimeDeltaSeconds} секунд к {@code playtime_seconds} игрока.
     * Если дельта положительна — увеличивает {@code revision} и пишет изменение.
     *
     * @param durationSeconds      суммарная длительность открытой сессии на момент heartbeat
     * @param playtimeDeltaSeconds сколько секунд добавить к времени игры
     */
    CompletableFuture<Void> saveHeartbeat(
        String uuid,
        long sessionId,
        long at,
        long durationSeconds,
        long playtimeDeltaSeconds
    );

    /**
     * Применяет новые активные дни/серию игрока ({@code revision++}, изменение).
     */
    CompletableFuture<Void> applyDayActivity(String uuid, DayState day, long at);

    /**
     * @return все открытые сессии в БД (для восстановления после сбоя)
     */
    CompletableFuture<List<OpenSessionRecord>> findOpenSessions();

    /**
     * Закрывает зависшую сессию как {@code crash} и прибавляет оставшуюся
     * длительность ({@code playtimeDeltaSeconds}) игроку.
     *
     * @return {@code true}, если сессия была открыта и закрыта этим вызовом
     */
    CompletableFuture<Boolean> closeCrashedSession(
        long sessionId,
        String uuid,
        long leftAt,
        long durationSeconds,
        long playtimeDeltaSeconds,
        long at
    );

    /**
     * Страница лидерборда: сырые значения колонки метрики, сортировка
     * {@code value DESC, lower(player) ASC, uuid ASC}.
     */
    CompletableFuture<List<LeaderboardRow>> topPlayers(StatsMetric metric, int limit, int offset);

    /**
     * @return общее количество игроков в таблице
     */
    CompletableFuture<Integer> countPlayers();

    /**
     * Страница изменений с {@code seq > cursor}: последние версии затронутых игроков
     * без дубликатов, новый курсор и признак продолжения.
     */
    CompletableFuture<SyncBatch> sync(long cursor, int limit);

    /**
     * Сбрасывает счётчики/время/всё для игрока ({@code revision++}, изменение).
     *
     * @return {@code true}, если запись игрока обновлена
     */
    CompletableFuture<Boolean> reset(String uuid, ResetScope scope, long at);

    /**
     * Удаляет закрытые сессии старше {@code sessionsBefore} и изменения старше
     * {@code changesBefore}.
     *
     * @return суммарное число удалённых строк
     */
    CompletableFuture<Integer> cleanup(long sessionsBefore, long changesBefore);
}
