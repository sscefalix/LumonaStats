package lumona.world.stats.velocity.service;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.config.ProxyConfig;
import lumona.world.stats.common.model.OnlinePlayerInfo;
import lumona.world.stats.common.model.ServerOnlineInfo;
import lumona.world.stats.velocity.model.OnlineSnapshot;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Собирает снимок онлайна прокси: игроков со скинами и серверами, лимит слотов
 * и агрегат по backend-серверам.
 * <p>
 * {@link #snapshot()} может выполнять блокирующие запросы (SkinsRestorer),
 * поэтому вызывайте его из асинхронного контекста (планировщик Velocity), а не
 * из event-loop или потока Redis-подписки.
 */
public final class OnlineService {

    private static final Comparator<OnlinePlayerInfo> BY_NICKNAME =
        Comparator.comparing(OnlinePlayerInfo::nickname, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(OnlinePlayerInfo::nickname)
            .thenComparing(OnlinePlayerInfo::uuid);

    private static final Comparator<ServerOnlineInfo> BY_SERVER_NAME =
        Comparator.comparing(ServerOnlineInfo::name, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(ServerOnlineInfo::name);

    private final ProxyServer proxy;
    private final SkinResolver skinResolver;
    private final Logger logger;

    public OnlineService(final ProxyServer proxy, final SkinResolver skinResolver, final Logger logger) {
        this.proxy = Objects.requireNonNull(proxy, "proxy");
        this.skinResolver = Objects.requireNonNull(skinResolver, "skinResolver");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Собирает актуальный снимок онлайна прокси. Ошибка скина одного игрока не
     * прерывает сборку — игрок возвращается с пустым {@code skin}.
     */
    public OnlineSnapshot snapshot() {
        final List<OnlinePlayerInfo> players = new ArrayList<>();
        for (final Player player : proxy.getAllPlayers()) {
            final String server = player.getCurrentServer()
                .map(connection -> connection.getServerInfo().getName())
                .orElse("");
            final String skin = resolveSkinSafely(player);
            players.add(new OnlinePlayerInfo(
                player.getUniqueId().toString(),
                player.getUsername(),
                skin == null ? "" : skin,
                server));
        }
        return assemble(players, resolveMaxPlayers());
    }

    private String resolveSkinSafely(final Player player) {
        try {
            return SkinTextures.normalizeUrl(skinResolver.resolveSkin(player));
        } catch (final RuntimeException error) {
            logger.warn("Не удалось получить скин игрока {}: {}", player.getUsername(), error.getMessage());
            return null;
        }
    }

    private int resolveMaxPlayers() {
        try {
            final ProxyConfig config = proxy.getConfiguration();
            if (config == null) {
                return 0;
            }
            return Math.max(0, config.getShowMaxPlayers());
        } catch (final RuntimeException error) {
            return 0;
        }
    }

    /**
     * Чистая сборка снимка: нормализует скины, сортирует игроков по нику без учёта
     * регистра (затем точно), агрегирует количество игроков по непустым серверам
     * и сортирует серверы по имени.
     *
     * @param rawPlayers игроки онлайна
     * @param max        суммарный лимит слотов (отрицательный станет 0)
     */
    public static OnlineSnapshot assemble(final Collection<OnlinePlayerInfo> rawPlayers, final int max) {
        Objects.requireNonNull(rawPlayers, "rawPlayers");
        final List<OnlinePlayerInfo> players = new ArrayList<>(rawPlayers.size());
        final Map<String, Integer> serverCounts = new HashMap<>();
        for (final OnlinePlayerInfo raw : rawPlayers) {
            if (raw == null) {
                continue;
            }
            final String uuid = raw.uuid() == null ? "" : raw.uuid();
            final String nickname = raw.nickname() == null ? "" : raw.nickname();
            final String skin = SkinTextures.normalizeUrl(raw.skin());
            final String server = raw.server() == null ? "" : raw.server();
            players.add(new OnlinePlayerInfo(uuid, nickname, skin == null ? "" : skin, server));
            if (!server.isEmpty()) {
                serverCounts.merge(server, 1, Integer::sum);
            }
        }
        players.sort(BY_NICKNAME);
        final List<ServerOnlineInfo> servers = new ArrayList<>(serverCounts.size());
        for (final Map.Entry<String, Integer> entry : serverCounts.entrySet()) {
            servers.add(new ServerOnlineInfo(entry.getKey(), entry.getValue()));
        }
        servers.sort(BY_SERVER_NAME);
        return new OnlineSnapshot(players.size(), Math.max(0, max), List.copyOf(players), List.copyOf(servers));
    }
}
