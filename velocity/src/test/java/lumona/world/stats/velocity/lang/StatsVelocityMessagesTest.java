package lumona.world.stats.velocity.lang;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class StatsVelocityMessagesTest {

    @TempDir
    Path tempDir;

    @Test
    void placeholdersAreInsertedUnparsedAndUnderscoreNamesWork() {
        final StatsVelocityMessages messages = new StatsVelocityMessages(
            tempDir, LoggerFactory.getLogger(StatsVelocityMessagesTest.class));
        final List<Component> sent = new ArrayList<>();
        final Audience audience = new Audience() {
            @Override
            public void sendMessage(final Component message) {
                sent.add(message);
            }

            @Override
            public void sendMessage(final ComponentLike message) {
                sent.add(message.asComponent());
            }
        };

        final String hostileNickname = "<red>Alex &cX \\";
        messages.info(audience, "stats.header", "player", hostileNickname);
        messages.info(audience, "stats.days",
            "days", "3", "streak", "2", "best_streak", "7");

        assertEquals(2, sent.size());
        final String header = PlainTextComponentSerializer.plainText().serialize(sent.get(0));
        assertTrue(header.contains(hostileNickname));
        assertTrue(header.contains("Статистика игрока"));
        final String days = PlainTextComponentSerializer.plainText().serialize(sent.get(1));
        assertTrue(days.contains("Активные дни: 3"));
        assertTrue(days.contains("лучшая: 7"));
    }
}
