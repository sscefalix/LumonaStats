package lumona.world.stats.paper.config;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatsConfigParserTest {

    @Test
    void normalizesKnownEntitiesAndStatistics() {
        final List<String> problems = new ArrayList<>();
        final Set<String> entities = StatsConfigParser.normalizeEntities(
            List.of(" zombie ", "minecraft:armor_stand"),
            Set.of("ZOMBIE", "ARMOR_STAND"),
            problems
        );
        assertEquals(Set.of("ZOMBIE", "ARMOR_STAND"), entities);
        assertTrue(problems.isEmpty());

        final Set<String> stats = StatsConfigParser.normalizeStatistics(
            List.of("walk_one_cm", "minecraft:sprint-one-cm"),
            Set.of("WALK_ONE_CM", "SPRINT_ONE_CM"),
            problems
        );
        assertEquals(Set.of("WALK_ONE_CM", "SPRINT_ONE_CM"), stats);
        assertTrue(problems.isEmpty());

        final String server = StatsConfigParser.normalizeServerName(" lobby ", problems);
        assertEquals("lobby", server);
        assertEquals(45, StatsConfigParser.normalizeFlushInterval(45, 30, problems));
        assertTrue(problems.isEmpty());
    }

    @Test
    void skipsUnknownEntitiesAndStatisticsWithWarnings() {
        final List<String> problems = new ArrayList<>();
        final Set<String> entities = StatsConfigParser.normalizeEntities(
            List.of("ZOMBIE", "NOT_A_MOB", "", "minecraft:unknown"),
            Set.of("ZOMBIE"),
            problems
        );
        assertEquals(Set.of("ZOMBIE"), entities);
        assertEquals(3, problems.size());
        assertTrue(problems.stream().anyMatch(p -> p.contains("NOT_A_MOB")));

        final List<String> statProblems = new ArrayList<>();
        final Set<String> stats = StatsConfigParser.normalizeStatistics(
            List.of("WALK_ONE_CM", "TELEPORT_CM"),
            Set.of("WALK_ONE_CM"),
            statProblems
        );
        assertEquals(Set.of("WALK_ONE_CM"), stats);
        assertEquals(1, statProblems.size());
        assertTrue(statProblems.getFirst().contains("TELEPORT_CM"));
    }

    @Test
    void normalizesAdvancementPrefixesAndSkipsBlank() {
        final List<String> problems = new ArrayList<>();
        final List<String> prefixes = StatsConfigParser.normalizePrefixes(
            List.of(" Minecraft:Recipes/ ", "", "  "),
            problems
        );
        assertEquals(List.of("minecraft:recipes/"), prefixes);
        assertEquals(2, problems.size());
    }

    @Test
    void fallsBackOnInvalidServerNameAndFlushInterval() {
        final List<String> problems = new ArrayList<>();
        assertEquals("unknown", StatsConfigParser.normalizeServerName("   ", problems));
        assertEquals("unknown", StatsConfigParser.normalizeServerName(null, problems));
        assertEquals(30, StatsConfigParser.normalizeFlushInterval(0, 30, problems));
        assertEquals(30, StatsConfigParser.normalizeFlushInterval(-5, 30, problems));
        assertEquals(4, problems.size());
    }

    @Test
    void settingsFilterEntitiesAdvancementsAndStatistics() {
        final StatsSettings settings = new StatsSettings(
            "main",
            true,
            true,
            true,
            true,
            true,
            Set.of("ZOMBIE"),
            List.of("minecraft:recipes/"),
            Set.of("WALK_ONE_CM"),
            30,
            List.of()
        );

        assertTrue(settings.ignoresEntity("ARMOR_STAND"));
        assertTrue(settings.ignoresEntity("ZOMBIE"));
        assertFalse(settings.ignoresEntity("COW"));
        assertFalse(settings.ignoresEntity(null));

        assertTrue(settings.countsDistanceStatistic("WALK_ONE_CM"));
        assertTrue(settings.countsDistanceStatistic("walk_one_cm"));
        assertFalse(settings.countsDistanceStatistic("FLY_ONE_CM"));
        assertFalse(settings.countsDistanceStatistic(null));

        assertTrue(settings.ignoresAdvancement("minecraft:recipes/building_blocks/stone"));
        assertTrue(settings.ignoresAdvancement("MINECRAFT:RECIPES/foo"));
        assertFalse(settings.ignoresAdvancement("minecraft:story/root"));
        assertTrue(settings.ignoresAdvancement(null));

        assertEquals("main", settings.serverName());
        assertTrue(settings.blocks());
        assertTrue(settings.deaths());
        assertTrue(settings.kills());
        assertTrue(settings.distance());
        assertTrue(settings.advancements());
        assertEquals(30, settings.flushIntervalSeconds());
        assertTrue(settings.problems().isEmpty());
    }
}
