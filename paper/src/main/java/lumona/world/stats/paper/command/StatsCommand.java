package lumona.world.stats.paper.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import lumona.world.engine.api.command.BrigadierCommand;
import lumona.world.engine.api.command.Suggestions;
import lumona.world.engine.api.util.ChatUtil;
import lumona.world.stats.common.model.PlayerStats;
import lumona.world.stats.paper.LumonaStatsPaperPlugin;
import lumona.world.stats.paper.config.StatsSettings;
import lumona.world.stats.paper.lang.StatsPaperMessages;
import lumona.world.stats.paper.model.FlushResult;
import lumona.world.stats.paper.service.StatsCollectionService;
import org.bukkit.command.CommandSender;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.logging.Level;

/**
 * Административная команда {@code /lumonastats} (алиасы {@code lstats}, {@code lumorpcstats}).
 * Только разбирает аргументы и делегирует работу сервису/хранилищу; ответы
 * отправляются из главного потока через {@code tasks().run(...)}.
 */
public final class StatsCommand extends BrigadierCommand {

    private final LumonaStatsPaperPlugin plugin;

    public StatsCommand(final LumonaStatsPaperPlugin plugin) {
        super("lumonastats", "Статистика сервера LumonaStats",
            List.of("lstats", "lumorpcstats"), "lumonastats.admin");
        this.plugin = plugin;
    }

    @Override
    protected void build(final LiteralArgumentBuilder<CommandSourceStack> root) {
        root
            .executes(this::runInfo)
            .then(literal("info").executes(this::runInfo))
            .then(literal("stats")
                .then(argument("player", StringArgumentType.word())
                    .suggests(Suggestions.players())
                    .executes(this::runStats)))
            .then(literal("flush").executes(this::runFlush))
            .then(literal("reset")
                .then(argument("player", StringArgumentType.word())
                    .suggests(Suggestions.players())
                    .executes(this::runReset)))
            .then(literal("reload").executes(this::runReload));
    }

    private int runInfo(final CommandContext<CommandSourceStack> context) {
        final CommandSender sender = context.getSource().getSender();
        final StatsPaperMessages messages = plugin.messages();
        final StatsSettings settings = plugin.config().settings();
        final StatsCollectionService service = plugin.service();

        messages.info(sender, "command.info.title");
        messages.send(sender, "command.info.version",
            "version", ChatUtil.escape(plugin.getPluginMeta().getVersion()));
        messages.send(sender, "command.info.server",
            "server", ChatUtil.escape(settings.serverName()));
        messages.send(sender, service.isAvailable()
            ? "command.info.sql.enabled"
            : "command.info.sql.disabled");
        messages.send(sender, "command.info.queue",
            "players", String.valueOf(service.queueSize()),
            "advancements", String.valueOf(service.pendingAdvancements()));
        messages.send(sender, "command.info.interval",
            "seconds", String.valueOf(settings.flushIntervalSeconds()));
        if (!settings.problems().isEmpty()) {
            messages.warning(sender, "command.info.problems",
                "count", String.valueOf(settings.problems().size()),
                "problems", ChatUtil.escape(String.join("; ", settings.problems())));
        }
        return Command.SINGLE_SUCCESS;
    }

    private int runStats(final CommandContext<CommandSourceStack> context) {
        final CommandSender sender = context.getSource().getSender();
        final StatsPaperMessages messages = plugin.messages();
        final StatsCollectionService service = plugin.service();
        final String target = StringArgumentType.getString(context, "player");

        if (!service.isAvailable()) {
            messages.warning(sender, "command.sql.unavailable",
                "queue", String.valueOf(service.queueSize()));
            return 0;
        }

        service.findPlayer(target).whenComplete((result, error) -> backToMain(() -> {
            if (error != null) {
                plugin.getLogger().log(Level.WARNING,
                    "Не удалось прочитать статистику игрока " + target, unwrap(error));
                messages.error(sender, "command.stats.error",
                    "error", ChatUtil.escape(describeError(error)));
                return;
            }
            final Optional<PlayerStats> found = result == null ? Optional.empty() : result;
            if (found.isEmpty()) {
                messages.warning(sender, "command.stats.not-found",
                    "player", ChatUtil.escape(target));
                return;
            }
            final PlayerStats stats = found.get();
            messages.info(sender, "command.stats.header",
                "player", ChatUtil.escape(stats.player()));
            messages.send(sender, "command.stats.uuid",
                "uuid", ChatUtil.escape(stats.uuid()));
            messages.send(sender, "command.stats.server",
                "server", ChatUtil.escape(stats.server()),
                "online", stats.online() ? "да" : "нет");
            messages.send(sender, "command.stats.playtime",
                "playtime", String.valueOf(stats.playtimeSeconds()));
            messages.send(sender, "command.stats.days",
                "days", String.valueOf(stats.activeDays()),
                "streak", String.valueOf(stats.streak()),
                "best", String.valueOf(stats.bestStreak()));
            messages.send(sender, "command.stats.blocks",
                "mined", String.valueOf(stats.blocksMined()),
                "placed", String.valueOf(stats.blocksPlaced()));
            messages.send(sender, "command.stats.combat",
                "deaths", String.valueOf(stats.deaths()),
                "playerKills", String.valueOf(stats.playerKills()),
                "mobKills", String.valueOf(stats.mobKills()));
            messages.send(sender, "command.stats.distance",
                "distance", String.format(Locale.ROOT, "%.1f", stats.distanceMeters()),
                "advancements", String.valueOf(stats.advancements()));
            messages.send(sender, "command.stats.revision",
                "revision", String.valueOf(stats.revision()));
        }));
        return Command.SINGLE_SUCCESS;
    }

    private int runFlush(final CommandContext<CommandSourceStack> context) {
        final CommandSender sender = context.getSource().getSender();
        final StatsPaperMessages messages = plugin.messages();
        final StatsCollectionService service = plugin.service();

        if (!service.isAvailable()) {
            messages.warning(sender, "command.flush.unavailable",
                "queue", String.valueOf(service.queueSize()));
            return 0;
        }

        service.flush().whenComplete((result, error) -> backToMain(() -> {
            if (error != null) {
                plugin.getLogger().log(Level.WARNING, "Ошибка принудительного flush LumonaStats", unwrap(error));
                messages.error(sender, "command.flush.error",
                    "error", ChatUtil.escape(describeError(error)));
                return;
            }
            final FlushResult flushResult = result == null ? FlushResult.empty() : result;
            if (flushResult.unavailable()) {
                messages.warning(sender, "command.flush.unavailable",
                    "queue", String.valueOf(service.queueSize()));
                return;
            }
            if (flushResult.skipped()) {
                messages.warning(sender, "command.flush.skipped");
                return;
            }
            if (flushResult.failed() > 0) {
                messages.warning(sender, "command.flush.partial",
                    "players", String.valueOf(flushResult.players()),
                    "advancements", String.valueOf(flushResult.advancements()),
                    "failed", String.valueOf(flushResult.failed()),
                    "queue", String.valueOf(service.queueSize()));
                return;
            }
            if (flushResult.players() == 0 && flushResult.advancements() == 0) {
                messages.info(sender, "command.flush.empty");
                return;
            }
            messages.success(sender, "command.flush.done",
                "players", String.valueOf(flushResult.players()),
                "advancements", String.valueOf(flushResult.advancements()));
        }));
        return Command.SINGLE_SUCCESS;
    }

    private int runReset(final CommandContext<CommandSourceStack> context) {
        final CommandSender sender = context.getSource().getSender();
        final StatsPaperMessages messages = plugin.messages();
        final StatsCollectionService service = plugin.service();
        final String target = StringArgumentType.getString(context, "player");

        if (!service.isAvailable()) {
            messages.warning(sender, "command.sql.unavailable",
                "queue", String.valueOf(service.queueSize()));
            return 0;
        }

        service.resetPlayer(target, sender.getName(), System.currentTimeMillis()).whenComplete((result, error) -> backToMain(() -> {
            if (error != null) {
                plugin.getLogger().log(Level.WARNING,
                    "Не удалось сбросить статистику игрока " + target, unwrap(error));
                messages.error(sender, "command.reset.error",
                    "error", ChatUtil.escape(describeError(error)));
                return;
            }
            final Optional<UUID> resetUuid = result == null ? Optional.empty() : result;
            if (resetUuid.isEmpty()) {
                messages.warning(sender, "command.reset.not-found",
                    "player", ChatUtil.escape(target));
                return;
            }
            messages.success(sender, "command.reset.done",
                "player", ChatUtil.escape(target),
                "uuid", resetUuid.get().toString());
        }));
        return Command.SINGLE_SUCCESS;
    }

    private int runReload(final CommandContext<CommandSourceStack> context) {
        final CommandSender sender = context.getSource().getSender();
        final int count = plugin.reloads().reloadAll();
        plugin.messages().success(sender, "command.reload.done", "count", String.valueOf(count));
        return Command.SINGLE_SUCCESS;
    }

    private void backToMain(final Runnable action) {
        try {
            plugin.tasks().run(action);
        } catch (final RuntimeException ignored) {
            // плагин уже выключается — отправлять ответ некуда
        }
    }

    private static String describeError(final Throwable error) {
        final Throwable unwrapped = unwrap(error);
        final String message = unwrapped.getMessage();
        return message == null || message.isBlank() ? unwrapped.getClass().getSimpleName() : message;
    }

    private static Throwable unwrap(final Throwable error) {
        Throwable current = error;
        while ((current instanceof CompletionException || current instanceof ExecutionException)
            && current.getCause() != null) {
            current = current.getCause();
        }
        return current == null ? new IllegalStateException("неизвестная ошибка") : current;
    }
}
