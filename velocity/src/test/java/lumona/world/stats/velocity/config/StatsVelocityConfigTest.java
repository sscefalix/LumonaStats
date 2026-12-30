package lumona.world.stats.velocity.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class StatsVelocityConfigTest {

    @TempDir
    Path tempDir;

    @Test
    void usesDocumentedDefaultsWhenFileIsAbsent() {
        final StatsVelocityConfig config = config();

        assertEquals("velocity", config.proxyName());
        assertEquals(30, config.heartbeatSeconds());
        assertEquals(30, config.heartbeatSaveIntervalSeconds());
        assertEquals(90, config.sessionRetentionDays());
        assertEquals(30, config.changesRetentionDays());
        assertEquals(60, config.cleanupIntervalMinutes());
        assertEquals(15, config.leaderboardCacheTtlSeconds());
        assertEquals(10, config.leaderboardDefaultLimit());
        assertEquals(100, config.leaderboardMaxLimit());
        assertEquals(50, config.syncDefaultLimit());
        assertEquals(200, config.syncMaxLimit());
        assertEquals(0, config.afkTimeoutSeconds());
    }

    @Test
    void sanitizesInvalidValuesAndClampsDefaultsToMaxLimits() throws IOException {
        Files.writeString(tempDir.resolve("config.yml"), """
            proxy-name: "   "
            storage:
              heartbeat-seconds: 0
              heartbeat-save-interval-seconds: -1
              session-retention-days: 0
              changes-retention-days: -7
              cleanup-interval-minutes: 0
            leaderboard:
              cache-ttl-seconds: 0
              default-limit: 500
              max-limit: 100
            sync:
              default-limit: 0
              max-limit: 10
            afk:
              timeout-seconds: -5
            """, StandardCharsets.UTF_8);

        final StatsVelocityConfig config = config();

        assertEquals("velocity", config.proxyName());
        assertEquals(30, config.heartbeatSeconds());
        assertEquals(30, config.heartbeatSaveIntervalSeconds());
        assertEquals(90, config.sessionRetentionDays());
        assertEquals(30, config.changesRetentionDays());
        assertEquals(60, config.cleanupIntervalMinutes());
        assertEquals(15, config.leaderboardCacheTtlSeconds());
        assertEquals(100, config.leaderboardDefaultLimit());
        assertEquals(100, config.leaderboardMaxLimit());
        assertEquals(10, config.syncDefaultLimit());
        assertEquals(10, config.syncMaxLimit());
        assertEquals(0, config.afkTimeoutSeconds());
    }

    @Test
    void fallsBackToDefaultsOnTypeMismatchWithoutThrowing() throws IOException {
        Files.writeString(tempDir.resolve("config.yml"), """
            proxy-name: custom
            storage:
              heartbeat-seconds: not-a-number
            """, StandardCharsets.UTF_8);

        final StatsVelocityConfig config = config();

        assertEquals("velocity", config.proxyName());
        assertEquals(30, config.heartbeatSeconds());
        assertEquals(10, config.leaderboardDefaultLimit());
        assertEquals(200, config.syncMaxLimit());
    }

    private StatsVelocityConfig config() {
        return new StatsVelocityConfig(tempDir, LoggerFactory.getLogger(StatsVelocityConfigTest.class));
    }
}
