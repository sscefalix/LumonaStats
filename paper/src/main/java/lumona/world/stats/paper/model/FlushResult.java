package lumona.world.stats.paper.model;

/**
 * Итог одного запуска flush.
 *
 * @param players      число обработанных снимков игроков
 * @param advancements число реально вставленных достижений
 * @param failed       число игроков, чьи данные не удалось записать (будут повторены)
 * @param skipped      запись уже выполняется другим вызовом
 * @param unavailable  хранилище недоступно (SQL выключен или схема не готова)
 */
public record FlushResult(
    int players,
    int advancements,
    int failed,
    boolean skipped,
    boolean unavailable
) {

    public static FlushResult empty() {
        return new FlushResult(0, 0, 0, false, false);
    }

    public static FlushResult skippedResult() {
        return new FlushResult(0, 0, 0, true, false);
    }

    public static FlushResult unavailableResult() {
        return new FlushResult(0, 0, 0, false, true);
    }
}
