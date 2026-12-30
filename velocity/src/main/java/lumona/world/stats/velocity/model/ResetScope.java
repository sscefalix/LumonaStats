package lumona.world.stats.velocity.model;

import java.util.Locale;
import java.util.Optional;

/**
 * Область сброса статистики командой администратора.
 */
public enum ResetScope {
    COUNTERS("counters"),
    TIME("time"),
    ALL("all");

    private final String key;

    ResetScope(final String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }

    public static Optional<ResetScope> fromKey(final String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        final String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (final ResetScope scope : values()) {
            if (scope.key.equals(normalized)) {
                return Optional.of(scope);
            }
        }
        return Optional.empty();
    }
}
