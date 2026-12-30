package lumona.world.stats.paper.model;

import java.util.List;
import java.util.UUID;

/**
 * Снимок накопленных данных одного игрока для записи во время flush.
 *
 * @param uuid         UUID игрока
 * @param playerName   последний известный ник (может быть пустым)
 * @param counters     дельта игровых счётчиков
 * @param advancements достижения, ожидающие вставки
 */
public record PlayerFlush(
    UUID uuid,
    String playerName,
    CounterDelta counters,
    List<AdvancementEntry> advancements
) {
}
