package lumona.world.stats.velocity.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class ChannelUtilTest {

    @Test
    void buildsServerScopedEndpointChannelWithoutPluginNamespace() {
        assertEquals("velocity:request/stats/online", ChannelUtil.endpoint("velocity", "request/stats/online"));
        assertEquals("main:request/stats/player", ChannelUtil.endpoint("main", "request/stats/player"));
    }

    @Test
    void omitsServerPrefixWhenEmpty() {
        assertEquals("request/stats/leaderboard", ChannelUtil.endpoint("", "request/stats/leaderboard"));
        assertEquals("events/session/join", ChannelUtil.endpoint(null, "events/session/join"));
        assertEquals("events/session/leave", ChannelUtil.endpoint("   ", "events/session/leave"));
    }
}
