package lumona.world.stats.velocity.util;

/**
 * Права Velocity-модуля LumonaStats.
 */
public final class Permissions {

    /**
     * Доступ ко всем подкомандам {@code /lumonastats}.
     */
    public static final String ADMIN = "lumonastats.admin";

    /**
     * Игрок с этим правом не учитывается в сессиях и статистике.
     */
    public static final String EXCLUDE = "lumonastats.exclude";

    private Permissions() {
    }
}
