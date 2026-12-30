package lumona.world.stats.velocity.lang;

import lumona.world.enginevelocity.api.lang.Lang;
import lumona.world.enginevelocity.api.module.LumonaModule;
import lumona.world.enginevelocity.api.util.ChatUtil;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Сообщения Velocity-модуля LumonaStats.
 * <p>
 * Все плейсхолдеры подставляются через {@link Placeholder#unparsed(String, String)},
 * поэтому ники, названия серверов и пользовательский ввод не интерпретируются как
 * разметка (legacy-коды и MiniMessage-теги безопасны).
 */
public final class StatsVelocityMessages extends Lang {

    public StatsVelocityMessages(final LumonaModule module) {
        super(module, "messages.yml");
    }

    public StatsVelocityMessages(final Path dataFolder, final Logger logger) {
        super(dataFolder, logger, "messages.yml");
    }

    @Override
    protected void defineDefaults() {
        define("no-perm", "&cНедостаточно прав: &f{permission}", "Нет прав ({permission})");
        define("reloaded", "&aРесурсы LumonaStatsVelocity перезагружены: &f{count}&a.", "Результат /lumonastats reload ({count})");
        define("storage-disabled", "&cPostgreSQL недоступен — операция невозможна.", "SQL-хранилище выключено или недоступно");
        define("invalid-query", "&cНекорректный запрос игрока: &f{player}", "Неверный ник/UUID ({player})");

        define("info.version", "&7Версия: &f{version}", "Версия модуля ({version})");
        define("info.proxy", "&7Прокси: &f{proxy}", "Имя прокси ({proxy})");
        define("info.namespace", "&7Namespace: &f{namespace}", "Namespace таблиц и каналов ({namespace})");
        define("info.sql", "&7PostgreSQL: &f{status}", "Статус SQL ({status})");
        define("info.redis", "&7Redis (RPC): &f{status}", "Статус RPC-подписок ({status})");
        define("info.sessions", "&7Открытых сессий: &f{sessions}&7, очередь записи: &f{queue}",
            "Открытые сессии и очередь записи ({sessions}, {queue})");

        define("stats.header", "&7Статистика игрока &f{player}&7:", "Заголовок статистики ({player})");
        define("stats.not-found", "&eИгрок &f{player}&e не найден.", "Игрок не найден ({player})");
        define("stats.failed", "&cНе удалось получить статистику игрока.", "Ошибка запроса статистики");
        define("stats.uuid", "&7UUID: &f{uuid}", "UUID игрока ({uuid})");
        define("stats.online", "&7Онлайн: &f{online}&7, сервер: &f{server}", "Онлайн и сервер ({online}, {server})");
        define("stats.playtime", "&7Время игры: &f{playtime}", "Время игры ({playtime})");
        define("stats.days", "&7Активные дни: &f{days}&7, серия: &f{streak}&7, лучшая: &f{best_streak}",
            "Дни и серии ({days}, {streak}, {best_streak})");
        define("stats.counters", "&7Блоки: &f{mined}&7 сломано / &f{placed}&7 поставлено, смерти: &f{deaths}",
            "Счётчики блоков и смертей ({mined}, {placed}, {deaths})");
        define("stats.kills", "&7Убийства: &f{player_kills}&7 игроков, &f{mob_kills}&7 мобов",
            "Убийства игроков и мобов ({player_kills}, {mob_kills})");
        define("stats.extra", "&7Дистанция: &f{distance}&7 м, достижения: &f{advancements}&7, ревизия: &f{revision}",
            "Дистанция, достижения и ревизия ({distance}, {advancements}, {revision})");

        define("leaderboard.unknown-metric", "&cНеизвестная метрика: &f{metric}&c. Доступны: &f{metrics}&c.",
            "Неизвестная метрика ({metric}, {metrics})");
        define("leaderboard.failed", "&cНе удалось получить лидерборд.", "Ошибка запроса лидерборда");
        define("leaderboard.empty", "&7Лидерборд &f{metric}&7 пуст.", "Пустой лидерборд ({metric})");
        define("leaderboard.header", "&7Топ &f{metric}&7 (всего игроков: &f{total}&7):",
            "Заголовок лидерборда ({metric}, {total})");
        define("leaderboard.line", "&7#{rank} &f{player}&7 — &b{value}", "Строка лидерборда ({rank}, {player}, {value})");

        define("flush.done", "&aHeartbeat сохранён для сессий: &f{count}&a.", "Результат flush ({count})");
        define("flush.failed", "&cНе удалось сохранить heartbeat сессий.", "Ошибка flush");

        define("reset.done", "&aСтатистика игрока &f{player}&a сброшена (область: &f{scope}&a).",
            "Результат reset ({player}, {scope})");
        define("reset.not-found", "&eИгрок &f{player}&e не найден.", "Игрок для сброса не найден ({player})");
        define("reset.invalid-scope", "&cНеизвестная область сброса: &f{scope}&c (доступны: counters, time, all).",
            "Неизвестная область сброса ({scope})");
        define("reset.failed", "&cНе удалось сбросить статистику игрока &f{player}&c.", "Ошибка сброса ({player})");
    }

    @Override
    public void info(final Audience sender, final String key, final String... replacements) {
        final Prepared prepared = prepare(key, replacements);
        if (prepared == null) {
            super.info(sender, key, replacements);
            return;
        }
        sender.sendMessage(ChatUtil.info(prepared.text(), prepared.resolvers()));
    }

    @Override
    public void success(final Audience sender, final String key, final String... replacements) {
        final Prepared prepared = prepare(key, replacements);
        if (prepared == null) {
            super.success(sender, key, replacements);
            return;
        }
        sender.sendMessage(ChatUtil.success(prepared.text(), prepared.resolvers()));
    }

    @Override
    public void warning(final Audience sender, final String key, final String... replacements) {
        final Prepared prepared = prepare(key, replacements);
        if (prepared == null) {
            super.warning(sender, key, replacements);
            return;
        }
        sender.sendMessage(ChatUtil.warning(prepared.text(), prepared.resolvers()));
    }

    @Override
    public void error(final Audience sender, final String key, final String... replacements) {
        final Prepared prepared = prepare(key, replacements);
        if (prepared == null) {
            super.error(sender, key, replacements);
            return;
        }
        sender.sendMessage(ChatUtil.error(prepared.text(), prepared.resolvers()));
    }

    private Prepared prepare(final String key, final String[] replacements) {
        final String raw = raw(key);
        if (raw == null) {
            return null;
        }
        String text = raw;
        final List<TagResolver> resolvers = new ArrayList<>();
        if (replacements != null) {
            for (int i = 0; i + 1 < replacements.length; i += 2) {
                final String name = replacements[i];
                if (name == null || name.isBlank()) {
                    continue;
                }
                final String placeholder = "{" + name + "}";
                if (!text.contains(placeholder)) {
                    continue;
                }
                final String value = replacements[i + 1] == null ? "" : replacements[i + 1];
                text = text.replace(placeholder, "<" + name + ">");
                resolvers.add(Placeholder.unparsed(name, value));
            }
        }
        return new Prepared(text, resolvers.toArray(TagResolver[]::new));
    }

    private record Prepared(String text, TagResolver[] resolvers) {
    }
}
