package lumona.world.stats.paper.listener;

import lumona.world.engine.api.listener.LumonaListener;
import lumona.world.stats.paper.LumonaStatsPaperPlugin;
import lumona.world.stats.paper.config.StatsSettings;
import lumona.world.stats.paper.model.CounterType;
import lumona.world.stats.paper.model.StatsUnits;
import lumona.world.stats.paper.service.StatsCollectionService;
import org.bukkit.Statistic;
import org.bukkit.advancement.Advancement;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerStatisticIncrementEvent;

/**
 * Слушатель игровых событий Paper. Обработчики выполняют только O(1)-проверки
 * и передают примитивы в {@link StatsCollectionService}; никакого SQL/Redis и
 * Bukkit API из асинхронных потоков здесь нет.
 */
public final class StatsListener extends LumonaListener {

    public static final String EXCLUDE_PERMISSION = "lumonastats.exclude";

    private final LumonaStatsPaperPlugin statsPlugin;

    public StatsListener(final LumonaStatsPaperPlugin plugin) {
        super(plugin);
        this.statsPlugin = plugin;
    }

    @EventHandler
    public void onBlockBreak(final BlockBreakEvent event) {
        if (event.isCancelled()) {
            return;
        }
        final StatsSettings settings = settings();
        if (!settings.blocks()) {
            return;
        }
        final Player player = event.getPlayer();
        if (isExcluded(player)) {
            return;
        }
        final StatsCollectionService service = service();
        if (!service.isAvailable()) {
            return;
        }
        service.addCounter(player.getUniqueId(), player.getName(), CounterType.BLOCKS_MINED, 1L);
    }

    @EventHandler
    public void onBlockPlace(final BlockPlaceEvent event) {
        if (event.isCancelled()) {
            return;
        }
        final StatsSettings settings = settings();
        if (!settings.blocks()) {
            return;
        }
        final Player player = event.getPlayer();
        if (isExcluded(player)) {
            return;
        }
        final StatsCollectionService service = service();
        if (!service.isAvailable()) {
            return;
        }
        service.addCounter(player.getUniqueId(), player.getName(), CounterType.BLOCKS_PLACED, 1L);
    }

    @EventHandler
    public void onPlayerDeath(final PlayerDeathEvent event) {
        if (event.isCancelled()) {
            return;
        }
        final StatsSettings settings = settings();
        if (!settings.deaths() && !settings.kills()) {
            return;
        }
        final StatsCollectionService service = service();
        if (!service.isAvailable()) {
            return;
        }
        final Player victim = event.getEntity();
        if (settings.deaths() && !isExcluded(victim)) {
            service.addCounter(victim.getUniqueId(), victim.getName(), CounterType.DEATHS, 1L);
        }
        if (settings.kills()) {
            final Player killer = victim.getKiller();
            if (killer != null
                && !killer.getUniqueId().equals(victim.getUniqueId())
                && !isExcluded(killer)) {
                service.addCounter(killer.getUniqueId(), killer.getName(), CounterType.PLAYER_KILLS, 1L);
            }
        }
    }

    @EventHandler
    public void onEntityDeath(final EntityDeathEvent event) {
        if (event instanceof PlayerDeathEvent || event.isCancelled()) {
            return;
        }
        final StatsSettings settings = settings();
        if (!settings.kills()) {
            return;
        }
        final LivingEntity victim = event.getEntity();
        if (victim instanceof Player) {
            return;
        }
        final Player killer = victim.getKiller();
        if (killer == null || isExcluded(killer)) {
            return;
        }
        if (settings.ignoresEntity(victim.getType().name())) {
            return;
        }
        final StatsCollectionService service = service();
        if (!service.isAvailable()) {
            return;
        }
        service.addCounter(killer.getUniqueId(), killer.getName(), CounterType.MOB_KILLS, 1L);
    }

    @EventHandler
    public void onStatisticIncrement(final PlayerStatisticIncrementEvent event) {
        if (event.isCancelled()) {
            return;
        }
        final StatsSettings settings = settings();
        if (!settings.distance()) {
            return;
        }
        final Statistic statistic = event.getStatistic();
        if (statistic == null || !settings.countsDistanceStatistic(statistic.name())) {
            return;
        }
        final long delta = StatsUnits.nonNegativeDelta(event.getPreviousValue(), event.getNewValue());
        if (delta <= 0L) {
            return;
        }
        final Player player = event.getPlayer();
        if (isExcluded(player)) {
            return;
        }
        final StatsCollectionService service = service();
        if (!service.isAvailable()) {
            return;
        }
        service.addCounter(player.getUniqueId(), player.getName(), CounterType.DISTANCE_CM, delta);
    }

    @EventHandler
    public void onAdvancementDone(final PlayerAdvancementDoneEvent event) {
        final StatsSettings settings = settings();
        if (!settings.advancements()) {
            return;
        }
        final Player player = event.getPlayer();
        if (isExcluded(player)) {
            return;
        }
        final Advancement advancement = event.getAdvancement();
        if (advancement == null || advancement.getDisplay() == null) {
            return;
        }
        final String advancementId;
        try {
            advancementId = advancement.getKey().toString();
        } catch (final RuntimeException e) {
            return;
        }
        if (settings.ignoresAdvancement(advancementId)) {
            return;
        }
        final StatsCollectionService service = service();
        if (!service.isAvailable()) {
            return;
        }
        service.recordAdvancement(player.getUniqueId(), player.getName(), advancementId);
    }

    private StatsSettings settings() {
        return statsPlugin.config().settings();
    }

    private StatsCollectionService service() {
        return statsPlugin.service();
    }

    private static boolean isExcluded(final Player player) {
        return player.hasPermission(EXCLUDE_PERMISSION);
    }
}
