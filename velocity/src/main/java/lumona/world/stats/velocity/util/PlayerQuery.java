package lumona.world.stats.velocity.util;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Проверенный запрос игрока: либо UUID (канонический нижний регистр), либо ник.
 *
 * @param uuid  {@code true}, если запрос задан UUID
 * @param value UUID в нижнем регистре или ник (как ввели, без пробелов по краям)
 */
public record PlayerQuery(boolean uuid, String value) {

    private static final int MAX_NICKNAME_LENGTH = 32;
    private static final int UUID_LENGTH = 36;

    /**
     * Разбирает и проверяет строку запроса. Допустимы ник из латинских букв, цифр и
     * {@code _} длиной до 32 символов либо UUID в стандартном формате.
     */
    public static Optional<PlayerQuery> parse(final String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        final String trimmed = raw.trim();
        if (trimmed.isEmpty() || trimmed.length() > UUID_LENGTH) {
            return Optional.empty();
        }
        if (trimmed.length() == UUID_LENGTH) {
            return parseUuid(trimmed);
        }
        if (trimmed.length() > MAX_NICKNAME_LENGTH) {
            return Optional.empty();
        }
        for (int i = 0; i < trimmed.length(); i++) {
            final char ch = trimmed.charAt(i);
            final boolean allowed = (ch >= 'a' && ch <= 'z')
                || (ch >= 'A' && ch <= 'Z')
                || (ch >= '0' && ch <= '9')
                || ch == '_';
            if (!allowed) {
                return Optional.empty();
            }
        }
        return Optional.of(new PlayerQuery(false, trimmed));
    }

    private static Optional<PlayerQuery> parseUuid(final String raw) {
        try {
            final UUID parsed = UUID.fromString(raw);
            if (!parsed.toString().equalsIgnoreCase(raw)) {
                return Optional.empty();
            }
            return Optional.of(new PlayerQuery(true, parsed.toString().toLowerCase(Locale.ROOT)));
        } catch (final IllegalArgumentException error) {
            return Optional.empty();
        }
    }
}
