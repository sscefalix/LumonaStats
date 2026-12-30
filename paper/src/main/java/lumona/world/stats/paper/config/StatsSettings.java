package lumona.world.stats.paper.config;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Проверенный неизменяемый снимок настроек Paper-модуля.
 *
 * @param serverName                   имя Paper-сервера в сети
 * @param blocks                       считать ли блоки
 * @param deaths                       считать ли смерти
 * @param kills                        считать ли убийства (игроков и мобов)
 * @param distance                     считать ли дистанцию
 * @param advancements                 считать ли достижения
 * @param ignoredEntities              канонические имена {@code EntityType}, игнорируемых при убийстве мобов
 * @param ignoredAdvancementPrefixes   префиксы ID достижений, которые не учитываются
 * @param distanceStatistics           канонические имена {@code Statistic} для дистанции
 * @param flushIntervalSeconds         интервал периодического flush в секундах
 * @param problems                     найденные при загрузке проблемы (для лога и {@code /lumonastats info})
 */
public record StatsSettings(
    String serverName,
    boolean blocks,
    boolean deaths,
    boolean kills,
    boolean distance,
    boolean advancements,
    Set<String> ignoredEntities,
    List<String> ignoredAdvancementPrefixes,
    Set<String> distanceStatistics,
    int flushIntervalSeconds,
    List<String> problems
) {

    public StatsSettings {
        ignoredEntities = ignoredEntities == null ? Set.of() : Set.copyOf(ignoredEntities);
        ignoredAdvancementPrefixes = ignoredAdvancementPrefixes == null
            ? List.of() : List.copyOf(ignoredAdvancementPrefixes);
        distanceStatistics = distanceStatistics == null ? Set.of() : Set.copyOf(distanceStatistics);
        problems = problems == null ? List.of() : List.copyOf(problems);
    }

    /**
     * Проверяет, нужно ли игнорировать сущность при подсчёте убийств мобов.
     * {@code ARMOR_STAND} игнорируется всегда.
     *
     * @param entityTypeName имя типа сущности ({@code EntityType#name()})
     * @return {@code true}, если сущность игнорируется
     */
    public boolean ignoresEntity(final String entityTypeName) {
        if (entityTypeName == null || entityTypeName.isEmpty()) {
            return false;
        }
        final String normalized = entityTypeName.toUpperCase(Locale.ROOT);
        return "ARMOR_STAND".equals(normalized) || ignoredEntities.contains(normalized);
    }

    /**
     * Проверяет, относится ли статистика к учитываемой дистанции.
     *
     * @param statisticName имя статистики ({@code Statistic#name()})
     * @return {@code true}, если статистика учитывается
     */
    public boolean countsDistanceStatistic(final String statisticName) {
        return statisticName != null && distanceStatistics.contains(statisticName.toUpperCase(Locale.ROOT));
    }

    /**
     * Проверяет, попадает ли достижение под игнорируемый префикс.
     *
     * @param advancementId идентификатор достижения
     * @return {@code true}, если достижение нужно пропустить
     */
    public boolean ignoresAdvancement(final String advancementId) {
        if (advancementId == null || advancementId.isEmpty()) {
            return true;
        }
        final String normalized = advancementId.toLowerCase(Locale.ROOT);
        for (final String prefix : ignoredAdvancementPrefixes) {
            if (normalized.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
