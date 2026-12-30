package lumona.world.stats.velocity.util;

import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/**
 * Извлечение понятного сообщения из обёрнутых исключений CompletableFuture.
 */
public final class ThrowableUtil {

    private ThrowableUtil() {
    }

    public static String message(final Throwable error) {
        if (error == null) {
            return "неизвестная ошибка";
        }
        Throwable current = error;
        while ((current instanceof CompletionException || current instanceof ExecutionException)
            && current.getCause() != null) {
            current = current.getCause();
        }
        final String message = current.getMessage();
        return message == null || message.isBlank() ? current.getClass().getSimpleName() : message;
    }
}
