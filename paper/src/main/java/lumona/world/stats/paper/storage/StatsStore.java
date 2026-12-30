package lumona.world.stats.paper.storage;

import lumona.world.stats.common.model.PlayerStats;
import lumona.world.stats.paper.model.AdvancementEntry;
import lumona.world.stats.paper.model.AdvancementInsertResult;
import lumona.world.stats.paper.model.CounterDelta;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Абстракция хранилища статистики для сервиса сбора.
 * Реализация по умолчанию — {@link StatsPaperRepository} поверх SQL-хранилища движка;
 * в тестах используется фейк.
 */
public interface StatsStore {

    /**
     * @return {@code true}, если PostgreSQL доступен и схема готова к записи
     */
    boolean available();

    /**
     * Идемпотентно создаёт таблицы и индексы схемы (асинхронно).
     */
    CompletableFuture<Void> initialize();

    /**
     * Вставляет достижения через {@code ON CONFLICT DO NOTHING}.
     * Ошибки отдельных вставок возвращаются в {@link AdvancementInsertResult#failed()},
     * чтобы сервис мог повторить их позже.
     */
    CompletableFuture<AdvancementInsertResult> insertAdvancements(UUID uuid, List<AdvancementEntry> advancements);

    /**
     * Атомарно применяет дельты игровых счётчиков (инкременты), увеличивает
     * {@code revision}, обновляет {@code updated_at} и добавляет запись в {@code changes}.
     * При ошибке на этапе инкремента future завершается исключительно — сервис
     * восстановит дельты для повтора.
     */
    CompletableFuture<Void> applyDeltas(UUID uuid, String playerName, CounterDelta delta, long updatedAt);

    /**
     * Ищет игрока по нику без учёта регистра.
     */
    CompletableFuture<Optional<PlayerStats>> findPlayer(String playerName);

    /**
     * Сбрасывает игровые счётчики и достижения игрока в БД (по нику без учёта регистра).
     *
     * @return UUID сброшенного игрока или пустой Optional, если игрок не найден
     */
    CompletableFuture<Optional<UUID>> resetPlayer(String playerName, long updatedAt);
}
