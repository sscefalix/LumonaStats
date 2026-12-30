package lumona.world.stats.paper.model;

import java.util.List;

/**
 * Результат попытки вставить достижения в таблицу {@code advancements}.
 *
 * @param inserted     количество реально вставленных строк (без конфликтов)
 * @param failed       достижения, которые не удалось вставить (нужно повторить)
 * @param error        последняя ошибка вставки или {@code null}
 */
public record AdvancementInsertResult(int inserted, List<AdvancementEntry> failed, Throwable error) {

    public AdvancementInsertResult {
        failed = failed == null ? List.of() : List.copyOf(failed);
    }

    public static AdvancementInsertResult empty() {
        return new AdvancementInsertResult(0, List.of(), null);
    }

    public static AdvancementInsertResult failure(final List<AdvancementEntry> failed, final Throwable error) {
        return new AdvancementInsertResult(0, failed == null ? List.of() : List.copyOf(failed), error);
    }
}
