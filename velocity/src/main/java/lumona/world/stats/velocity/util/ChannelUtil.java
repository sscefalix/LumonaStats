package lumona.world.stats.velocity.util;

/**
 * Построение полных каналов серверных RPC-эндпоинтов без namespace плагина:
 * {@code <servername>:<endpoint>} (или просто {@code <endpoint>} без servername).
 */
public final class ChannelUtil {

    private ChannelUtil() {
    }

    /**
     * @param serverPrefix нормализованный servername (может быть пустым)
     * @param endpoint     путь эндпоинта, например {@code request/stats/player}
     * @return полный канал
     */
    public static String endpoint(final String serverPrefix, final String endpoint) {
        if (endpoint == null) {
            throw new IllegalArgumentException("endpoint не может быть null");
        }
        if (serverPrefix == null || serverPrefix.isBlank()) {
            return endpoint;
        }
        return serverPrefix.trim() + ':' + endpoint;
    }
}
