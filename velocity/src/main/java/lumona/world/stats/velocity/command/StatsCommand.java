package lumona.world.stats.velocity.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import lumona.world.enginevelocity.api.command.BrigadierCommand;
import lumona.world.enginevelocity.api.command.Suggestions;
import lumona.world.enginevelocity.api.util.TimeUtil;
import lumona.world.stats.common.model.LeaderboardEntry;
import lumona.world.stats.common.model.PlayerStats;
import lumona.world.stats.common.model.StatsMetric;
import lumona.world.stats.velocity.LumonaStatsVelocityPlugin;
import lumona.world.stats.velocity.model.LeaderboardResult;
import lumona.world.stats.velocity.model.ResetScope;
import lumona.world.stats.velocity.util.Permissions;
import lumona.world.stats.velocity.util.PlayerQuery;
import lumona.world.stats.velocity.util.ThrowableUtil;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Административная команда {@code /lumonastats} (алиасы {@code /lstats}, {@code /lumorpcstats}).
 */
public final class StatsCommand extends BrigadierCommand {

    private static final String METRIC_KEYS = Arrays.stream(StatsMetric.values())
        .map(StatsMetric::key)
        .collect(Collectors.joining(", "));

    private final LumonaStatsVelocityPlugin plugin;

    public StatsCommand(final LumonaStatsVelocityPlugin plugin) {
        super("lumonastats", "Управление статистикой LumonaStats",
            List.of("lstats", "lumorpcstats"), Permissions.ADMIN);
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    @Override
    protected void build(final LiteralArgumentBuilder<CommandSource> root) {
        root.executes(ctx -> {
            showInfo(ctx.getSource());
            return Command.SINGLE_SUCCESS;
        });
        root.then(literal("info").executes(ctx -> {
            showInfo(ctx.getSource());
            return Command.SINGLE_SUCCESS;
        }));
        root.then(literal("stats")
            .then(argument("player", StringArgumentType.word())
                .suggests(Suggestions.players())
                .executes(ctx -> {
                    showStats(ctx.getSource(), StringArgumentType.getString(ctx, "player"));
                    return Command.SINGLE_SUCCESS;
                })));
        root.then(literal("leaderboard")
            .then(argument("metric", StringArgumentType.word())
                .suggests(Suggestions.enums(StatsMetric.class))
                .executes(ctx -> {
                    showLeaderboard(ctx.getSource(), StringArgumentType.getString(ctx, "metric"), 0);
                    return Command.SINGLE_SUCCESS;
                })
                .then(argument("limit", IntegerArgumentType.integer(1, Integer.MAX_VALUE))
                    .executes(ctx -> {
                        showLeaderboard(ctx.getSource(), StringArgumentType.getString(ctx, "metric"),
                            IntegerArgumentType.getInteger(ctx, "limit"));
                        return Command.SINGLE_SUCCESS;
                    }))));
        root.then(literal("flush").executes(ctx -> {
            flush(ctx.getSource());
            return Command.SINGLE_SUCCESS;
        }));
        root.then(literal("reset")
            .then(argument("player", StringArgumentType.word())
                .suggests(Suggestions.players())
                .executes(ctx -> {
                    reset(ctx.getSource(), StringArgumentType.getString(ctx, "player"), ResetScope.COUNTERS);
                    return Command.SINGLE_SUCCESS;
                })
                .then(argument("scope", StringArgumentType.word())
                    .suggests(Suggestions.of("counters", "time", "all"))
                    .executes(ctx -> {
                        final String rawScope = StringArgumentType.getString(ctx, "scope");
                        final Optional<ResetScope> scope = ResetScope.fromKey(rawScope);
                        if (scope.isEmpty()) {
                            plugin.messages().error(ctx.getSource(), "reset.invalid-scope",
                                "scope", display(rawScope));
                            return Command.SINGLE_SUCCESS;
                        }
                        reset(ctx.getSource(), StringArgumentType.getString(ctx, "player"), scope.get());
                        return Command.SINGLE_SUCCESS;
                    }))));
        root.then(literal("reload").executes(ctx -> {
            final int count = plugin.reloads().reloadAll();
            plugin.messages().success(ctx.getSource(), "reloaded", "count", String.valueOf(count));
            return Command.SINGLE_SUCCESS;
        }));
    }

    private void showInfo(final CommandSource source) {
        plugin.messages().info(source, "info.version", "version", plugin.version());
        plugin.messages().info(source, "info.proxy", "proxy", plugin.config().proxyName());
        plugin.messages().info(source, "info.namespace", "namespace", plugin.namespace());
        plugin.messages().info(source, "info.sql", "status",
            plugin.repository().available() ? "доступен" : "недоступен");
        plugin.messages().info(source, "info.redis", "status",
            plugin.rpcEndpoint().active() ? "активен" : "недоступен");
        plugin.messages().info(source, "info.sessions",
            "sessions", String.valueOf(plugin.sessionService().openSessionCount()),
            "queue", String.valueOf(plugin.sessionService().pendingWrites()));
    }

    private void showStats(final CommandSource source, final String rawPlayer) {
        final Optional<PlayerQuery> parsed = PlayerQuery.parse(rawPlayer);
        if (parsed.isEmpty()) {
            plugin.messages().error(source, "invalid-query", "player", display(rawPlayer));
            return;
        }
        if (!plugin.statsService().available()) {
            plugin.messages().error(source, "storage-disabled");
            return;
        }
        final PlayerQuery query = parsed.get();
        plugin.statsService().playerStats(query).whenComplete((maybeStats, error) -> {
            if (error != null) {
                plugin.logger().warn("Не удалось получить статистику игрока {}: {}",
                    query.value(), ThrowableUtil.message(error));
                plugin.messages().error(source, "stats.failed");
                return;
            }
            if (maybeStats == null || maybeStats.isEmpty()) {
                plugin.messages().warning(source, "stats.not-found", "player", query.value());
                return;
            }
            sendStats(source, maybeStats.get());
        });
    }

    private void sendStats(final CommandSource source, final PlayerStats stats) {
        plugin.messages().info(source, "stats.header", "player", stats.player());
        plugin.messages().info(source, "stats.uuid", "uuid", stats.uuid());
        plugin.messages().info(source, "stats.online",
            "online", stats.online() ? "да" : "нет",
            "server", stats.server() == null || stats.server().isEmpty() ? "—" : stats.server());
        plugin.messages().info(source, "stats.playtime",
            "playtime", TimeUtil.formatCompact(Duration.ofSeconds(Math.max(0L, stats.playtimeSeconds()))));
        plugin.messages().info(source, "stats.days",
            "days", String.valueOf(stats.activeDays()),
            "streak", String.valueOf(stats.streak()),
            "best_streak", String.valueOf(stats.bestStreak()));
        plugin.messages().info(source, "stats.counters",
            "mined", String.valueOf(stats.blocksMined()),
            "placed", String.valueOf(stats.blocksPlaced()),
            "deaths", String.valueOf(stats.deaths()));
        plugin.messages().info(source, "stats.kills",
            "player_kills", String.valueOf(stats.playerKills()),
            "mob_kills", String.valueOf(stats.mobKills()));
        plugin.messages().info(source, "stats.extra",
            "distance", String.format(Locale.ROOT, "%.1f", stats.distanceMeters()),
            "advancements", String.valueOf(stats.advancements()),
            "revision", String.valueOf(stats.revision()));
    }

    private void showLeaderboard(final CommandSource source, final String rawMetric, final int limit) {
        final Optional<StatsMetric> parsed = StatsMetric.fromKey(rawMetric);
        if (parsed.isEmpty()) {
            plugin.messages().error(source, "leaderboard.unknown-metric",
                "metric", display(rawMetric), "metrics", METRIC_KEYS);
            return;
        }
        if (!plugin.statsService().available()) {
            plugin.messages().error(source, "storage-disabled");
            return;
        }
        final StatsMetric metric = parsed.get();
        plugin.statsService().leaderboard(metric, limit, 0).whenComplete((result, error) -> {
            if (error != null) {
                plugin.logger().warn("Не удалось получить лидерборд {}: {}", metric.key(), ThrowableUtil.message(error));
                plugin.messages().error(source, "leaderboard.failed");
                return;
            }
            sendLeaderboard(source, metric, result);
        });
    }

    private void sendLeaderboard(final CommandSource source, final StatsMetric metric, final LeaderboardResult result) {
        if (result == null || result.entries().isEmpty()) {
            plugin.messages().info(source, "leaderboard.empty", "metric", metric.key());
            return;
        }
        plugin.messages().info(source, "leaderboard.header",
            "metric", metric.key(), "total", String.valueOf(result.total()));
        for (final LeaderboardEntry entry : result.entries()) {
            plugin.messages().info(source, "leaderboard.line",
                "rank", String.valueOf(entry.rank()),
                "player", entry.player(),
                "value", formatMetricValue(entry.value()));
        }
    }

    private void flush(final CommandSource source) {
        if (!plugin.statsService().available()) {
            plugin.messages().error(source, "storage-disabled");
            return;
        }
        plugin.sessionService().flush().whenComplete((count, error) -> {
            if (error != null) {
                plugin.logger().warn("Не удалось сохранить heartbeat сессий: {}", ThrowableUtil.message(error));
                plugin.messages().error(source, "flush.failed");
                return;
            }
            plugin.messages().success(source, "flush.done", "count", String.valueOf(count == null ? 0 : count));
        });
    }

    private void reset(final CommandSource source, final String rawPlayer, final ResetScope scope) {
        final Optional<PlayerQuery> parsed = PlayerQuery.parse(rawPlayer);
        if (parsed.isEmpty()) {
            plugin.messages().error(source, "invalid-query", "player", display(rawPlayer));
            return;
        }
        if (!plugin.statsService().available()) {
            plugin.messages().error(source, "storage-disabled");
            return;
        }
        final PlayerQuery query = parsed.get();
        final String actor = source instanceof Player player ? player.getUsername() : "консоль";
        plugin.statsService().reset(query, scope).whenComplete((updated, error) -> {
            if (error != null) {
                plugin.logger().warn("Не удалось сбросить статистику игрока {}: {}",
                    query.value(), ThrowableUtil.message(error));
                plugin.messages().error(source, "reset.failed", "player", query.value());
                return;
            }
            if (!Boolean.TRUE.equals(updated)) {
                plugin.messages().warning(source, "reset.not-found", "player", query.value());
                return;
            }
            plugin.logger().info("Аудит: {} сбросил статистику игрока {} (область: {})",
                actor, query.value(), scope.key());
            plugin.messages().success(source, "reset.done",
                "player", query.value(), "scope", scope.key());
        });
    }

    private static String formatMetricValue(final double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    private static String display(final String raw) {
        if (raw == null) {
            return "";
        }
        return raw.length() <= 64 ? raw : raw.substring(0, 64);
    }
}
