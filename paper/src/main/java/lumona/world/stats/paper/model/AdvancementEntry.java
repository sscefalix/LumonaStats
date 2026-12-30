package lumona.world.stats.paper.model;

/**
 * Полученное игроком достижение, ожидающее записи в таблицу {@code advancements}.
 *
 * @param advancementId идентификатор достижения ({@code namespace:path})
 * @param at            момент получения, epoch milliseconds UTC
 */
public record AdvancementEntry(String advancementId, long at) {
}
