package lumona.world.stats.paper.lang;

import lumona.world.engine.api.lang.Lang;
import lumona.world.engine.api.reload.Reloadable;
import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;

/**
 * Сообщения Paper-модуля LumonaStats.
 * <p>
 * {@link Lang} в API движка объявлен {@code final}, поэтому используется
 * композиция. Файл {@code messages.yml} генерируется из кода; ключи — в нижнем
 * регистре с точками, без собственных цветных префиксов. Статусные ответы
 * отправляются только через стили {@code Lang.info/success/warning/error}.
 */
public final class StatsPaperMessages implements Reloadable {

    private final Lang lang;

    public StatsPaperMessages(final Plugin plugin) {
        this.lang = new Lang(plugin, "messages.yml");
        defineDefaults();
    }

    private void defineDefaults() {
        // Команда /lumonastats info
        lang.define("command.info.title", "&7Состояние &fLumonaStats&7:",
            "Заголовок вывода /lumonastats info");
        lang.define("command.info.version", "&7Версия: &f{version}",
            "Версия плагина");
        lang.define("command.info.server", "&7Сервер: &f{server}",
            "Имя Paper-сервера из конфига");
        lang.define("command.info.sql.enabled", "&7PostgreSQL: &aподключён&7, сбор активен",
            "Статус SQL: подключён");
        lang.define("command.info.sql.disabled", "&7PostgreSQL: &cвыключен&7, сбор не активен",
            "Статус SQL: выключен");
        lang.define("command.info.queue", "&7Очередь: &f{players} &7игр., ожидает достижений: &f{advancements}",
            "Размер очереди несохранённых данных");
        lang.define("command.info.interval", "&7Интервал записи: &f{seconds} &7с",
            "Интервал периодического flush");
        lang.define("command.info.problems", "&eПроблемы конфигурации (&f{count}&e): &f{problems}",
            "Проблемы, найденные при загрузке конфига");

        // Общие ответы
        lang.define("command.sql.unavailable",
            "&ePostgreSQL недоступен — операция отложена (в очереди игроков: {queue}).",
            "SQL выключен или схема ещё не готова");
        lang.define("command.no-permission", "&cНедостаточно прав: &f{permission}",
            "Нет прав на выполнение команды");

        // /lumonastats stats <player>
        lang.define("command.stats.header", "&7Статистика игрока &f{player}&7:",
            "Заголовок статистики игрока");
        lang.define("command.stats.uuid", "&7UUID: &f{uuid}", "UUID игрока");
        lang.define("command.stats.server", "&7Сервер: &f{server} &7(онлайн: &f{online}&7)",
            "Сервер и онлайн-статус");
        lang.define("command.stats.playtime", "&7Время игры: &f{playtime} &7с",
            "Время игры в секундах");
        lang.define("command.stats.days", "&7Активные дни: &f{days}&7, серия: &f{streak}&7, лучшая: &f{best}",
            "Активные дни и серии");
        lang.define("command.stats.blocks", "&7Блоки: сломано &f{mined}&7, поставлено &f{placed}",
            "Сломанные и поставленные блоки");
        lang.define("command.stats.combat",
            "&7Смерти: &f{deaths}&7, убито игроков: &f{playerKills}&7, мобов: &f{mobKills}",
            "Смерти и убийства");
        lang.define("command.stats.distance",
            "&7Дистанция: &f{distance} &7м, достижения: &f{advancements}",
            "Дистанция в метрах и достижения");
        lang.define("command.stats.revision", "&7Ревизия: &f{revision}", "Номер ревизии записи");
        lang.define("command.stats.not-found", "&eИгрок &f{player}&e не найден в базе данных.",
            "Игрок не найден");
        lang.define("command.stats.error", "&cНе удалось получить статистику: &f{error}",
            "Ошибка чтения статистики");

        // /lumonastats flush
        lang.define("command.flush.unavailable",
            "&ePostgreSQL недоступен — запись отложена (в очереди игроков: {queue}).",
            "Flush при недоступном SQL");
        lang.define("command.flush.skipped", "&eЗапись уже выполняется — повторите чуть позже.",
            "Flush уже идёт");
        lang.define("command.flush.empty", "&7Нет накопленных изменений для записи.",
            "Очередь пуста");
        lang.define("command.flush.done",
            "&aДанные записаны: игроков — &f{players}&a, достижений — &f{advancements}&a.",
            "Flush выполнен");
        lang.define("command.flush.partial",
            "&eЗапись завершена с ошибками: игроков — &f{players}&e, достижений — &f{advancements}&e, "
                + "ошибок — &f{failed}&e; в очереди осталось игроков: &f{queue}&e.",
            "Flush завершён частично");
        lang.define("command.flush.error", "&cОшибка записи статистики: &f{error}",
            "Ошибка flush");

        // /lumonastats reset <player>
        lang.define("command.reset.not-found", "&eИгрок &f{player}&e не найден в базе данных.",
            "Игрок для сброса не найден");
        lang.define("command.reset.done",
            "&aСчётчики и достижения игрока &f{player}&a сброшены (UUID: &f{uuid}&a).",
            "Сброс выполнен");
        lang.define("command.reset.error", "&cНе удалось сбросить статистику: &f{error}",
            "Ошибка сброса");

        // /lumonastats reload
        lang.define("command.reload.done", "&aКонфигурация и ресурсы перезагружены (ресурсов: &f{count}&a).",
            "Перезагрузка выполнена");
    }

    public void info(final CommandSender sender, final String key, final String... replacements) {
        lang.info(sender, key, replacements);
    }

    public void success(final CommandSender sender, final String key, final String... replacements) {
        lang.success(sender, key, replacements);
    }

    public void warning(final CommandSender sender, final String key, final String... replacements) {
        lang.warning(sender, key, replacements);
    }

    public void error(final CommandSender sender, final String key, final String... replacements) {
        lang.error(sender, key, replacements);
    }

    public void send(final CommandSender sender, final String key, final String... replacements) {
        lang.send(sender, key, replacements);
    }

    public Component message(final String key, final String... replacements) {
        return lang.message(key, replacements);
    }

    public String raw(final String key) {
        return lang.raw(key);
    }

    @Override
    public void reload() {
        lang.reload();
    }

    public void save() {
        lang.save();
    }
}
