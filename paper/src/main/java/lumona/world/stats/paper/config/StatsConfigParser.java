package lumona.world.stats.paper.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Чистые функции валидации и нормализации значений конфигурации Paper-модуля.
 * Не зависят от Bukkit, чтобы их можно было тестировать без запуска сервера.
 */
public final class StatsConfigParser {

    private StatsConfigParser() {
    }

    /**
     * Нормализует {@code server-name}: пустое значение заменяется на {@code unknown}
     * с записью проблемы.
     */
    public static String normalizeServerName(final String raw, final List<String> problems) {
        final String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) {
            problems.add("server-name пустой — используется 'unknown'");
            return "unknown";
        }
        if (value.length() > 64) {
            problems.add("server-name длиннее 64 символов — обрезан до 64");
            return value.substring(0, 64);
        }
        return value;
    }

    /**
     * Нормализует список имён сущностей: регистр, дефисы/пробелы и префикс
     * {@code namespace:} приводятся к каноническому имени enum; неизвестные
     * значения пропускаются с предупреждением.
     */
    public static Set<String> normalizeEntities(
        final List<String> raw,
        final Set<String> knownEntities,
        final List<String> problems
    ) {
        final Set<String> result = new LinkedHashSet<>();
        if (raw == null) {
            return Set.of();
        }
        for (final String item : raw) {
            final String normalized = normalizeKey(item);
            if (normalized.isEmpty()) {
                problems.add("пустое значение в stats.ignored-entities — пропущено");
                continue;
            }
            if (knownEntities == null || !knownEntities.contains(normalized)) {
                problems.add("неизвестная сущность в stats.ignored-entities: "
                    + (item == null ? "" : item.trim()) + " — пропущена");
                continue;
            }
            result.add(normalized);
        }
        return Collections.unmodifiableSet(result);
    }

    /**
     * Нормализует префиксы игнорируемых достижений (нижний регистр, trim).
     */
    public static List<String> normalizePrefixes(final List<String> raw, final List<String> problems) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        final List<String> result = new ArrayList<>();
        for (final String item : raw) {
            final String value = item == null ? "" : item.trim().toLowerCase(Locale.ROOT);
            if (value.isEmpty()) {
                problems.add("пустой префикс в stats.ignored-advancement-prefixes — пропущен");
                continue;
            }
            result.add(value);
        }
        return List.copyOf(result);
    }

    /**
     * Нормализует список статистик дистанции; неизвестные значения пропускаются
     * с предупреждением.
     */
    public static Set<String> normalizeStatistics(
        final List<String> raw,
        final Set<String> knownStatistics,
        final List<String> problems
    ) {
        final Set<String> result = new LinkedHashSet<>();
        if (raw == null) {
            return Set.of();
        }
        for (final String item : raw) {
            final String normalized = normalizeKey(item);
            if (normalized.isEmpty()) {
                problems.add("пустое значение в stats.distance-statistics — пропущено");
                continue;
            }
            if (knownStatistics == null || !knownStatistics.contains(normalized)) {
                problems.add("неизвестная статистика в stats.distance-statistics: "
                    + (item == null ? "" : item.trim()) + " — пропущена");
                continue;
            }
            result.add(normalized);
        }
        return Collections.unmodifiableSet(result);
    }

    /**
     * Проверяет интервал flush: значение должно быть больше нуля, иначе
     * используется значение по умолчанию и фиксируется проблема.
     */
    public static int normalizeFlushInterval(
        final int raw,
        final int fallback,
        final List<String> problems
    ) {
        if (raw <= 0) {
            problems.add("storage.flush-interval-seconds должен быть > 0 (получено "
                + raw + ") — используется " + fallback);
            return fallback;
        }
        return raw;
    }

    private static String normalizeKey(final String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            return "";
        }
        final int colon = value.indexOf(':');
        if (colon >= 0 && colon + 1 < value.length()) {
            value = value.substring(colon + 1);
        }
        return value.trim()
            .replace('-', '_')
            .replace(' ', '_')
            .toUpperCase(Locale.ROOT);
    }
}
