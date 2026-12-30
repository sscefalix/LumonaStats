package lumona.world.stats.paper.config;

import lumona.world.engine.api.config.AbstractConfig;
import lumona.world.engine.api.config.ConfigField;
import org.bukkit.Statistic;
import org.bukkit.entity.EntityType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Конфигурация Paper-модуля LumonaStats ({@code config.yml} генерируется из кода).
 * <p>
 * Имена сущностей и статистик проверяются при каждой загрузке/перезагрузке:
 * неизвестные значения пропускаются с предупреждением, сервер не падает.
 */
public final class StatsPaperConfig extends AbstractConfig {

    public static final String DEFAULT_SERVER_NAME = "main";
    public static final int DEFAULT_FLUSH_INTERVAL_SECONDS = 30;

    @ConfigField(path = "server-name", def = "main",
        desc = {"Имя Paper-сервера в сети (обязательно, не пустое)"})
    private String serverName;

    @ConfigField(path = "stats.blocks", def = "true",
        desc = {"Считать сломанные и поставленные блоки"})
    private boolean blocks;

    @ConfigField(path = "stats.deaths", def = "true",
        desc = {"Считать смерти игроков"})
    private boolean deaths;

    @ConfigField(path = "stats.kills", def = "true",
        desc = {"Считать убийства игроков и мобов"})
    private boolean kills;

    @ConfigField(path = "stats.distance", def = "true",
        desc = {"Считать пройденную дистанцию"})
    private boolean distance;

    @ConfigField(path = "stats.advancements", def = "true",
        desc = {"Считать уникальные достижения"})
    private boolean advancements;

    @ConfigField(path = "stats.ignored-entities", def = "ARMOR_STAND",
        desc = {"Сущности, убийства которых не учитываются (имена EntityType)"})
    private List<String> ignoredEntities;

    @ConfigField(path = "stats.ignored-advancement-prefixes", def = "minecraft:recipes/",
        desc = {"Префиксы ID достижений, которые не учитываются"})
    private List<String> ignoredAdvancementPrefixes;

    @ConfigField(path = "stats.distance-statistics",
        def = "WALK_ONE_CM, SPRINT_ONE_CM, SWIM_ONE_CM, FLY_ONE_CM, AVIATE_ONE_CM",
        desc = {"Статистики перемещения, суммируемые в distance_cm (имена Statistic)"})
    private List<String> distanceStatistics;

    @ConfigField(path = "storage.flush-interval-seconds", def = "30",
        desc = {"Интервал периодической записи накопленных счётчиков в секундах (> 0)"})
    private int flushIntervalSeconds;

    private volatile StatsSettings settings;

    public StatsPaperConfig(final Plugin plugin) {
        super(plugin, "config.yml");
    }

    @Override
    public void reload() {
        super.reload();
        this.settings = buildSettings();
    }

    /**
     * @return проверенный неизменяемый снимок настроек
     */
    public StatsSettings settings() {
        final StatsSettings current = settings;
        if (current == null) {
            throw new IllegalStateException("Настройки LumonaStats ещё не загружены.");
        }
        return current;
    }

    private StatsSettings buildSettings() {
        final List<String> problems = new ArrayList<>();

        final String resolvedServer = StatsConfigParser.normalizeServerName(serverName, problems);

        final Set<String> knownEntities = Arrays.stream(EntityType.values())
            .map(Enum::name)
            .collect(Collectors.toUnmodifiableSet());
        final Set<String> entities = StatsConfigParser.normalizeEntities(ignoredEntities, knownEntities, problems);

        final List<String> prefixes = StatsConfigParser.normalizePrefixes(ignoredAdvancementPrefixes, problems);

        final Set<String> knownStatistics = Arrays.stream(Statistic.values())
            .map(Enum::name)
            .collect(Collectors.toUnmodifiableSet());
        final Set<String> statistics = StatsConfigParser.normalizeStatistics(
            distanceStatistics, knownStatistics, problems);

        final int interval = StatsConfigParser.normalizeFlushInterval(
            flushIntervalSeconds, DEFAULT_FLUSH_INTERVAL_SECONDS, problems);

        for (final String problem : problems) {
            plugin.getLogger().warning("Конфиг LumonaStats: " + problem);
        }

        return new StatsSettings(
            resolvedServer,
            blocks,
            deaths,
            kills,
            distance,
            advancements,
            entities,
            prefixes,
            statistics,
            interval,
            problems
        );
    }
}
