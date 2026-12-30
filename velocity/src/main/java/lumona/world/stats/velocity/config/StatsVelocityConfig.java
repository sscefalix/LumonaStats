package lumona.world.stats.velocity.config;

import lumona.world.enginevelocity.api.config.AbstractConfig;
import lumona.world.enginevelocity.api.config.ConfigField;
import lumona.world.enginevelocity.api.module.LumonaModule;
import org.slf4j.Logger;

import java.nio.file.Path;

/**
 * Конфигурация Velocity-модуля LumonaStats.
 * <p>
 * Значения проверяются после загрузки: неположительные интервалы и лимиты заменяются
 * безопасными значениями по умолчанию, {@code default-limit} ограничивается сверху
 * значением {@code max-limit}. Некорректные типы в YAML не роняют запуск плагина.
 */
public final class StatsVelocityConfig extends AbstractConfig {

    private static final String DEFAULT_PROXY_NAME = "velocity";
    private static final int DEFAULT_HEARTBEAT_SECONDS = 30;
    private static final int DEFAULT_HEARTBEAT_SAVE_INTERVAL_SECONDS = 30;
    private static final int DEFAULT_SESSION_RETENTION_DAYS = 90;
    private static final int DEFAULT_CHANGES_RETENTION_DAYS = 30;
    private static final int DEFAULT_CLEANUP_INTERVAL_MINUTES = 60;
    private static final int DEFAULT_LEADERBOARD_CACHE_TTL_SECONDS = 15;
    private static final int DEFAULT_LEADERBOARD_DEFAULT_LIMIT = 10;
    private static final int DEFAULT_LEADERBOARD_MAX_LIMIT = 100;
    private static final int DEFAULT_SYNC_DEFAULT_LIMIT = 50;
    private static final int DEFAULT_SYNC_MAX_LIMIT = 200;
    private static final int DEFAULT_AFK_TIMEOUT_SECONDS = 0;
    private static final int MAX_PROXY_NAME_LENGTH = 64;

    @ConfigField(
        path = "proxy-name",
        def = DEFAULT_PROXY_NAME,
        desc = {"Имя прокси/сессии: используется в логах и как fallback-сервер"}
    )
    private String proxyName;

    @ConfigField(
        path = "storage.heartbeat-seconds",
        def = "30",
        desc = {"Период обновления heartbeat онлайн-сессий в памяти, секунды"}
    )
    private int heartbeatSeconds;

    @ConfigField(
        path = "storage.heartbeat-save-interval-seconds",
        def = "30",
        desc = {"Как часто сохранять heartbeat онлайн-игроков в PostgreSQL, секунды"}
    )
    private int heartbeatSaveIntervalSeconds;

    @ConfigField(
        path = "storage.session-retention-days",
        def = "90",
        desc = {"Сколько дней хранить закрытые сессии"}
    )
    private int sessionRetentionDays;

    @ConfigField(
        path = "storage.changes-retention-days",
        def = "30",
        desc = {"Сколько дней хранить журнал изменений для синхронизации"}
    )
    private int changesRetentionDays;

    @ConfigField(
        path = "storage.cleanup-interval-minutes",
        def = "60",
        desc = {"Период очистки устаревших сессий и изменений, минуты"}
    )
    private int cleanupIntervalMinutes;

    @ConfigField(
        path = "leaderboard.cache-ttl-seconds",
        def = "15",
        desc = {"Резервный TTL кэша лидербордов, секунды"}
    )
    private int leaderboardCacheTtlSeconds;

    @ConfigField(
        path = "leaderboard.default-limit",
        def = "10",
        desc = {"Размер лидерборда по умолчанию"}
    )
    private int leaderboardDefaultLimit;

    @ConfigField(
        path = "leaderboard.max-limit",
        def = "100",
        desc = {"Максимальный размер лидерборда"}
    )
    private int leaderboardMaxLimit;

    @ConfigField(
        path = "sync.default-limit",
        def = "50",
        desc = {"Размер страницы синхронизации по умолчанию"}
    )
    private int syncDefaultLimit;

    @ConfigField(
        path = "sync.max-limit",
        def = "200",
        desc = {"Максимальный размер страницы синхронизации"}
    )
    private int syncMaxLimit;

    @ConfigField(
        path = "afk.timeout-seconds",
        def = "0",
        desc = {"Таймаут AFK в секундах; 0 — выключено"}
    )
    private int afkTimeoutSeconds;

    public StatsVelocityConfig(final LumonaModule module) {
        super(module, "config.yml");
    }

    public StatsVelocityConfig(final Path dataFolder, final Logger logger) {
        super(dataFolder, logger, "config.yml");
    }

    @Override
    public void reload() {
        try {
            super.reload();
        } catch (final IllegalArgumentException error) {
            logger.warn("Некорректное значение в config.yml ({}). Используются безопасные значения по умолчанию.",
                error.getMessage());
            applyDefaults();
        }
        sanitize();
    }

    private void applyDefaults() {
        proxyName = DEFAULT_PROXY_NAME;
        heartbeatSeconds = DEFAULT_HEARTBEAT_SECONDS;
        heartbeatSaveIntervalSeconds = DEFAULT_HEARTBEAT_SAVE_INTERVAL_SECONDS;
        sessionRetentionDays = DEFAULT_SESSION_RETENTION_DAYS;
        changesRetentionDays = DEFAULT_CHANGES_RETENTION_DAYS;
        cleanupIntervalMinutes = DEFAULT_CLEANUP_INTERVAL_MINUTES;
        leaderboardCacheTtlSeconds = DEFAULT_LEADERBOARD_CACHE_TTL_SECONDS;
        leaderboardDefaultLimit = DEFAULT_LEADERBOARD_DEFAULT_LIMIT;
        leaderboardMaxLimit = DEFAULT_LEADERBOARD_MAX_LIMIT;
        syncDefaultLimit = DEFAULT_SYNC_DEFAULT_LIMIT;
        syncMaxLimit = DEFAULT_SYNC_MAX_LIMIT;
        afkTimeoutSeconds = DEFAULT_AFK_TIMEOUT_SECONDS;
    }

    private void sanitize() {
        proxyName = sanitizeProxyName(proxyName);
        heartbeatSeconds = positive("storage.heartbeat-seconds", heartbeatSeconds, DEFAULT_HEARTBEAT_SECONDS);
        heartbeatSaveIntervalSeconds = positive("storage.heartbeat-save-interval-seconds",
            heartbeatSaveIntervalSeconds, DEFAULT_HEARTBEAT_SAVE_INTERVAL_SECONDS);
        sessionRetentionDays = positive("storage.session-retention-days", sessionRetentionDays,
            DEFAULT_SESSION_RETENTION_DAYS);
        changesRetentionDays = positive("storage.changes-retention-days", changesRetentionDays,
            DEFAULT_CHANGES_RETENTION_DAYS);
        cleanupIntervalMinutes = positive("storage.cleanup-interval-minutes", cleanupIntervalMinutes,
            DEFAULT_CLEANUP_INTERVAL_MINUTES);
        leaderboardCacheTtlSeconds = positive("leaderboard.cache-ttl-seconds", leaderboardCacheTtlSeconds,
            DEFAULT_LEADERBOARD_CACHE_TTL_SECONDS);
        leaderboardDefaultLimit = positive("leaderboard.default-limit", leaderboardDefaultLimit,
            DEFAULT_LEADERBOARD_DEFAULT_LIMIT);
        leaderboardMaxLimit = positive("leaderboard.max-limit", leaderboardMaxLimit,
            DEFAULT_LEADERBOARD_MAX_LIMIT);
        if (leaderboardDefaultLimit > leaderboardMaxLimit) {
            logger.warn("Параметр leaderboard.default-limit ({}) больше leaderboard.max-limit ({}): значение ограничено до {}.",
                leaderboardDefaultLimit, leaderboardMaxLimit, leaderboardMaxLimit);
            leaderboardDefaultLimit = leaderboardMaxLimit;
        }
        syncDefaultLimit = positive("sync.default-limit", syncDefaultLimit, DEFAULT_SYNC_DEFAULT_LIMIT);
        syncMaxLimit = positive("sync.max-limit", syncMaxLimit, DEFAULT_SYNC_MAX_LIMIT);
        if (syncDefaultLimit > syncMaxLimit) {
            logger.warn("Параметр sync.default-limit ({}) больше sync.max-limit ({}): значение ограничено до {}.",
                syncDefaultLimit, syncMaxLimit, syncMaxLimit);
            syncDefaultLimit = syncMaxLimit;
        }
        if (afkTimeoutSeconds < 0) {
            logger.warn("Параметр afk.timeout-seconds ({}) не может быть отрицательным: используется 0 (выключено).",
                afkTimeoutSeconds);
            afkTimeoutSeconds = DEFAULT_AFK_TIMEOUT_SECONDS;
        }
    }

    private String sanitizeProxyName(final String raw) {
        if (raw == null || raw.isBlank()) {
            logger.warn("Параметр proxy-name пуст: используется значение по умолчанию '{}'.", DEFAULT_PROXY_NAME);
            return DEFAULT_PROXY_NAME;
        }
        final String trimmed = raw.trim();
        if (trimmed.length() > MAX_PROXY_NAME_LENGTH) {
            logger.warn("Параметр proxy-name длиннее {} символов: значение обрезано.", MAX_PROXY_NAME_LENGTH);
            return trimmed.substring(0, MAX_PROXY_NAME_LENGTH);
        }
        return trimmed;
    }

    private int positive(final String path, final int value, final int fallback) {
        if (value <= 0) {
            logger.warn("Параметр {} должен быть положительным (сейчас {}): используется значение по умолчанию {}.",
                path, value, fallback);
            return fallback;
        }
        return value;
    }

    public String proxyName() {
        return proxyName;
    }

    public int heartbeatSeconds() {
        return heartbeatSeconds;
    }

    public int heartbeatSaveIntervalSeconds() {
        return heartbeatSaveIntervalSeconds;
    }

    public int sessionRetentionDays() {
        return sessionRetentionDays;
    }

    public int changesRetentionDays() {
        return changesRetentionDays;
    }

    public int cleanupIntervalMinutes() {
        return cleanupIntervalMinutes;
    }

    public int leaderboardCacheTtlSeconds() {
        return leaderboardCacheTtlSeconds;
    }

    public int leaderboardDefaultLimit() {
        return leaderboardDefaultLimit;
    }

    public int leaderboardMaxLimit() {
        return leaderboardMaxLimit;
    }

    public int syncDefaultLimit() {
        return syncDefaultLimit;
    }

    public int syncMaxLimit() {
        return syncMaxLimit;
    }

    public int afkTimeoutSeconds() {
        return afkTimeoutSeconds;
    }
}
