package lumona.world.stats.velocity.service;

import lumona.world.stats.common.model.OnlinePlayerInfo;
import lumona.world.stats.common.model.ServerOnlineInfo;
import lumona.world.stats.velocity.model.OnlineSnapshot;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class OnlineServiceTest {

    @Test
    void sortsPlayersByNicknameAndAggregatesServers() {
        final List<OnlinePlayerInfo> raw = List.of(
            new OnlinePlayerInfo("u2", "bob", "http://textures.minecraft.net/texture/b", "main"),
            new OnlinePlayerInfo("u1", "Alice", "https://cdn.example.com/a.png", "lobby"),
            new OnlinePlayerInfo("u3", "alice", "javascript:alert(1)", "main"),
            new OnlinePlayerInfo("u4", "Bob", "", ""),
            new OnlinePlayerInfo("u5", "ALICE", null, "lobby"));

        final OnlineSnapshot snapshot = OnlineService.assemble(raw, 42);

        assertEquals(5, snapshot.count());
        assertEquals(42, snapshot.max());
        assertEquals(List.of("ALICE", "Alice", "alice", "Bob", "bob"),
            snapshot.players().stream().map(OnlinePlayerInfo::nickname).toList());
        assertEquals(List.of("", "https://cdn.example.com/a.png", "", "", "https://textures.minecraft.net/texture/b"),
            snapshot.players().stream().map(OnlinePlayerInfo::skin).toList());
        assertEquals("lobby", snapshot.players().get(0).server());
        assertEquals("main", snapshot.players().get(2).server());
        assertEquals(List.of(new ServerOnlineInfo("lobby", 2), new ServerOnlineInfo("main", 2)),
            snapshot.servers());
    }

    @Test
    void emptyOnlineProducesEmptyListsAndNonNegativeMax() {
        final OnlineSnapshot snapshot = OnlineService.assemble(List.of(), -5);

        assertEquals(0, snapshot.count());
        assertEquals(0, snapshot.max());
        assertEquals(List.of(), snapshot.players());
        assertEquals(List.of(), snapshot.servers());
    }
}
