package lumona.world.stats.velocity.testsupport;

import lumona.world.stats.velocity.model.DayState;
import lumona.world.stats.velocity.model.PlayerRecord;

/**
 * Удобный конструктор записей игрока для тестов.
 */
public final class PlayerBuilder {

    private String uuid;
    private String player;
    private String server = "";
    private boolean online;
    private long firstJoin = 1000L;
    private long lastSeen = 2000L;
    private long heartbeat;
    private long playtimeSeconds;
    private int activeDays;
    private int lastActiveDay;
    private int streak;
    private int bestStreak;
    private long blocksMined;
    private long blocksPlaced;
    private long deaths;
    private long playerKills;
    private long mobKills;
    private long distanceCm;
    private int advancements;
    private long revision = 1L;
    private long updatedAt = 2000L;

    public static PlayerBuilder named(final String uuid, final String player) {
        final PlayerBuilder builder = new PlayerBuilder();
        builder.uuid = uuid;
        builder.player = player;
        return builder;
    }

    public static PlayerBuilder from(final PlayerRecord record) {
        final PlayerBuilder builder = new PlayerBuilder();
        builder.uuid = record.uuid();
        builder.player = record.player();
        builder.server = record.server();
        builder.online = record.online();
        builder.firstJoin = record.firstJoin();
        builder.lastSeen = record.lastSeen();
        builder.heartbeat = record.heartbeat();
        builder.playtimeSeconds = record.playtimeSeconds();
        builder.activeDays = record.activeDays();
        builder.lastActiveDay = record.lastActiveDay();
        builder.streak = record.streak();
        builder.bestStreak = record.bestStreak();
        builder.blocksMined = record.blocksMined();
        builder.blocksPlaced = record.blocksPlaced();
        builder.deaths = record.deaths();
        builder.playerKills = record.playerKills();
        builder.mobKills = record.mobKills();
        builder.distanceCm = record.distanceCm();
        builder.advancements = record.advancements();
        builder.revision = record.revision();
        builder.updatedAt = record.updatedAt();
        return builder;
    }

    public PlayerBuilder server(final String value) {
        this.server = value;
        return this;
    }

    public PlayerBuilder online(final boolean value) {
        this.online = value;
        return this;
    }

    public PlayerBuilder firstJoin(final long value) {
        this.firstJoin = value;
        return this;
    }

    public PlayerBuilder lastSeen(final long value) {
        this.lastSeen = value;
        return this;
    }

    public PlayerBuilder heartbeat(final long value) {
        this.heartbeat = value;
        return this;
    }

    public PlayerBuilder playtime(final long value) {
        this.playtimeSeconds = value;
        return this;
    }

    public PlayerBuilder days(final int active, final int lastDay, final int currentStreak, final int best) {
        this.activeDays = active;
        this.lastActiveDay = lastDay;
        this.streak = currentStreak;
        this.bestStreak = best;
        return this;
    }

    public PlayerBuilder days(final DayState day) {
        return days(day.activeDays(), day.lastActiveDay(), day.streak(), day.bestStreak());
    }

    public PlayerBuilder counters(
        final long mined,
        final long placed,
        final long deathCount,
        final long playerKillCount,
        final long mobKillCount,
        final long distance,
        final int advancementCount
    ) {
        this.blocksMined = mined;
        this.blocksPlaced = placed;
        this.deaths = deathCount;
        this.playerKills = playerKillCount;
        this.mobKills = mobKillCount;
        this.distanceCm = distance;
        this.advancements = advancementCount;
        return this;
    }

    public PlayerBuilder revision(final long value) {
        this.revision = value;
        return this;
    }

    public PlayerBuilder updatedAt(final long value) {
        this.updatedAt = value;
        return this;
    }

    public PlayerRecord build() {
        return new PlayerRecord(
            uuid, player, server, online, firstJoin, lastSeen, heartbeat, playtimeSeconds,
            activeDays, lastActiveDay, streak, bestStreak,
            blocksMined, blocksPlaced, deaths, playerKills, mobKills, distanceCm, advancements,
            revision, updatedAt);
    }
}
