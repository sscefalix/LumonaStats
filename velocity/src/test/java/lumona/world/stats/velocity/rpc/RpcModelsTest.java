package lumona.world.stats.velocity.rpc;

import lumona.world.enginevelocity.api.integration.Json;
import lumona.world.enginevelocity.api.integration.RedisMessage;
import lumona.world.stats.common.model.LeaderboardEntry;
import lumona.world.stats.common.model.OnlinePlayerInfo;
import lumona.world.stats.common.model.PlayerStats;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RpcModelsTest {

    @Test
    void channelsMatchContract() {
        assertEquals("request/stats/online", RedisMessage.channelOf(OnlineRequest.class));
        assertEquals("request/stats/player", RedisMessage.channelOf(PlayerStatsRequest.class));
        assertEquals("request/stats/leaderboard", RedisMessage.channelOf(LeaderboardRequest.class));
        assertEquals("request/stats/sync", RedisMessage.channelOf(StatsSyncRequest.class));
        assertEquals("events/session/join", RedisMessage.channelOf(SessionJoinEvent.class));
        assertEquals("events/session/leave", RedisMessage.channelOf(SessionLeaveEvent.class));
    }

    @Test
    void nullFieldsAreOmittedFromJsonAndResponsesRoundTrip() {
        final String onlineJson = Json.write(new OnlineResponse(
            1, 50,
            List.of(new OnlinePlayerInfo("u1", "Alex", "https://skin", "lobby")),
            List.of(),
            null));
        assertFalse(onlineJson.contains("\"error\""));
        final Map<String, Object> onlineMap = Json.parse(onlineJson);
        assertNotNull(onlineMap);
        assertEquals(1.0, ((Number) onlineMap.get("count")).doubleValue());
        assertEquals(50.0, ((Number) onlineMap.get("max")).doubleValue());
        assertEquals(1, ((List<?>) onlineMap.get("players")).size());
        assertEquals(0, ((List<?>) onlineMap.get("servers")).size());

        assertEquals("{\"found\":false}", Json.write(new PlayerStatsResponse(false, null, null)));
        final String errorJson = Json.write(new PlayerStatsResponse(false, null, "INTERNAL_ERROR"));
        assertFalse(errorJson.contains("\"stats\""));
        assertTrue(errorJson.contains("\"error\":\"INTERNAL_ERROR\""));
        final PlayerStatsResponse parsedError = Json.parse(errorJson, PlayerStatsResponse.class);
        assertNotNull(parsedError);
        assertFalse(parsedError.found());
        assertNull(parsedError.stats());
        assertEquals("INTERNAL_ERROR", parsedError.error());

        final PlayerStats stats = new PlayerStats(
            "u1", "Alex", "lobby", true, 1000L, 2000L, 3600L, 5, 2, 7,
            10L, 20L, 3L, 4L, 5L, 12.3, 6, 9L);
        final String foundJson = Json.write(new PlayerStatsResponse(true, stats, null));
        assertFalse(foundJson.contains("\"error\""));
        final PlayerStatsResponse parsedFound = Json.parse(foundJson, PlayerStatsResponse.class);
        assertNotNull(parsedFound);
        assertTrue(parsedFound.found());
        assertEquals(stats, parsedFound.stats());

        final String leaderboardJson = Json.write(new LeaderboardResponse(
            "playtime", List.of(new LeaderboardEntry(1, "u1", "Alex", 3600.0)), 1, null));
        assertFalse(leaderboardJson.contains("\"error\""));
        assertTrue(leaderboardJson.contains("\"metric\":\"playtime\""));
        assertTrue(leaderboardJson.contains("\"rank\":1"));

        final String syncJson = Json.write(new StatsSyncResponse(15L, false, List.of(stats), null));
        assertFalse(syncJson.contains("\"error\""));
        final StatsSyncResponse parsedSync = Json.parse(syncJson, StatsSyncResponse.class);
        assertNotNull(parsedSync);
        assertEquals(15L, parsedSync.cursor());
        assertFalse(parsedSync.hasMore());
        assertEquals(List.of(stats), parsedSync.players());
        assertNull(parsedSync.error());

        final String leaveJson = Json.write(new SessionLeaveEvent("u1", "Alex", "lobby", 5000L, 60L));
        assertEquals("{\"uuid\":\"u1\",\"player\":\"Alex\",\"server\":\"lobby\",\"at\":5000,\"seconds\":60}", leaveJson);
        final SessionLeaveEvent leave = Json.parse(leaveJson, SessionLeaveEvent.class);
        assertNotNull(leave);
        assertEquals(60L, leave.seconds());
        final SessionJoinEvent join = Json.parse(
            Json.write(new SessionJoinEvent("u1", "Alex", "lobby", 4000L)), SessionJoinEvent.class);
        assertNotNull(join);
        assertEquals("lobby", join.server());

        final PlayerStatsRequest request = Json.parse("{\"player\":\"Alex\"}", PlayerStatsRequest.class);
        assertNotNull(request);
        assertEquals("Alex", request.player());
        final LeaderboardRequest leaderboardRequest = Json.parse(
            "{\"metric\":\"distance\",\"limit\":5,\"offset\":10}", LeaderboardRequest.class);
        assertNotNull(leaderboardRequest);
        assertEquals("distance", leaderboardRequest.metric());
        assertEquals(5, leaderboardRequest.limit());
        assertEquals(10, leaderboardRequest.offset());
    }
}
