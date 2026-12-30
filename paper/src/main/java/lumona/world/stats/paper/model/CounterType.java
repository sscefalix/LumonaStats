package lumona.world.stats.paper.model;

/**
 * Игровые счётчики, собираемые Paper-модулем.
 * <p>
 * Колонки {@code server}, {@code online}, {@code first_join}, {@code last_seen},
 * {@code playtime_seconds}, {@code active_days}, {@code last_active_day},
 * {@code streak}, {@code best_streak} принадлежат Velocity-модулю и Paper их не трогает.
 */
public enum CounterType {
    BLOCKS_MINED,
    BLOCKS_PLACED,
    DEATHS,
    PLAYER_KILLS,
    MOB_KILLS,
    DISTANCE_CM
}
