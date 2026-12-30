package lumona.world.stats.common.model;

import java.util.Locale;
import java.util.Optional;

/**
 * Канонические метрики лидерборда.
 */
public enum StatsMetric {
    PLAYTIME("playtime", "playtime_seconds", 1.0),
    PLAYER_KILLS("player_kills", "player_kills", 1.0),
    MOB_KILLS("mob_kills", "mob_kills", 1.0),
    DEATHS("deaths", "deaths", 1.0),
    BLOCKS_MINED("blocks_mined", "blocks_mined", 1.0),
    BLOCKS_PLACED("blocks_placed", "blocks_placed", 1.0),
    DISTANCE("distance", "distance_cm", 0.01),
    ACTIVE_DAYS("active_days", "active_days", 1.0),
    STREAK("streak", "best_streak", 1.0),
    ADVANCEMENTS("advancements", "advancements", 1.0);

    private final String key;
    private final String column;
    private final double multiplier;

    StatsMetric(final String key, final String column, final double multiplier) {
        this.key = key;
        this.column = column;
        this.multiplier = multiplier;
    }

    /**
     * @return каноническое имя метрики в RPC
     */
    public String key() {
        return key;
    }

    /**
     * @return колонка таблицы {@code players}
     */
    public String column() {
        return column;
    }

    /**
     * Коэффициент перевода хранимого значения в единицу метрики
     * (например, сантиметры → метры).
     */
    public double multiplier() {
        return multiplier;
    }

    /**
     * Ищет метрику по RPC-ключу без учёта регистра.
     *
     * @param raw ключ из запроса
     * @return метрика или пустой Optional
     */
    public static Optional<StatsMetric> fromKey(final String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        final String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (final StatsMetric metric : values()) {
            if (metric.key.equals(normalized)) {
                return Optional.of(metric);
            }
        }
        return Optional.empty();
    }
}
