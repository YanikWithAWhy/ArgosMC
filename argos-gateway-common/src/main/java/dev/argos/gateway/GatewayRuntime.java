package dev.argos.gateway;

import com.google.gson.JsonObject;
import dev.argos.common.ArgosLogger;
import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.common.LoginGuard;
import dev.argos.common.Messages;
import dev.argos.common.PunishmentCache;
import dev.argos.common.RoleNodeChecker;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.Hello;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.ConnectPlayer;
import dev.argos.protocol.rpc.KickPlayer;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.PresenceReport;
import dev.argos.protocol.rpc.PresenceResult;
import dev.argos.protocol.rpc.Topics;
import java.net.InetAddress;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Everything the Gateway does, independent of the proxy software: checks logins against the punishments, reports
 * sessions to the Core and carries out kicks and moves the Core asks for.
 */
public final class GatewayRuntime implements AutoCloseable {

    /** The node without which staff may not use the Console; checked here, not on the game servers. */
    static final String CONSOLE_ACCESS = "argos.console.access";

    private final CoreClient client;
    private final GatewayPlatform platform;
    private final boolean consoleAccessCheck;
    private final LoginGuard guard;
    private final Messages messages;
    private final RoleNodeChecker roleNodes;

    public GatewayRuntime(Path dataDirectory, GatewayConfig config, Hello hello, ArgosLogger logger,
            GatewayPlatform platform) {
        this.platform = platform;
        this.consoleAccessCheck = config.consoleAccessCheck();
        this.messages = Messages.load(dataDirectory, logger).withAppeal(config.appeal());
        this.client = new CoreClient(config.connection(), hello, logger, dataDirectory.resolve("event-buffer.json"));
        client.onWelcome(welcome -> {
            messages.useAppealPage(welcome.appealUrl());
            // After a Core restart it knows nobody's server until they switch; this tells it at once.
            reportPresence(platform, logger);
        });
        PunishmentCache cache = new PunishmentCache(dataDirectory.resolve("punishments.json"), logger);
        this.guard = new LoginGuard(cache, messages, config.allowWhenCoreUnknown());

        cache.bind(client);
        guard.bind(client, logger);
        roleNodes = new RoleNodeChecker(client, new RoleNodeChecker.Permissions() {
            @Override
            public boolean has(UUID player, String node) {
                return platform.hasPermission(player, node);
            }

            @Override
            public Map<UUID, String> online() {
                return platform.onlinePlayers();
            }
        }, logger);
        roleNodes.bind();
        // A new ban takes effect at once: the player, and for an IP ban everyone on that address, has to go.
        cache.onAdded(punishment -> guard.playersToKick(punishment)
                .forEach(playerId -> platform.kick(playerId, guard.denial(playerId, punishment))));
        client.onPush(Topics.KICK_PLAYER, json -> {
            KickPlayer kick = Payloads.fromJson(json, KickPlayer.class);
            platform.kick(kick.playerId(), messages.get("kick.message", messages.reasons(kick.punishment())));
        });
        client.onPush(Topics.CONNECT_PLAYER, json -> {
            ConnectPlayer connect = Payloads.fromJson(json, ConnectPlayer.class);
            platform.connect(connect.playerId(), connect.server());
        });
    }

    /** Whether the player may use the Console, by the proxy's permission plugin; the Core decides what follows. */
    private void consoleAccess(UUID playerId, JsonObject data) {
        if (consoleAccessCheck) {
            data.addProperty("consoleAccess", platform.hasPermission(playerId, CONSOLE_ACCESS));
        }
    }

    /** Who is on which game server, so the Core can check that a game server speaks only for its own players. */
    private void reportPresence(GatewayPlatform platform, ArgosLogger logger) {
        Map<UUID, String> names = platform.onlinePlayers();
        Map<UUID, String> servers = platform.currentServers();
        List<PresenceReport.Present> present = names.entrySet().stream()
                .map(entry -> new PresenceReport.Present(entry.getKey(), entry.getValue(), servers.get(entry.getKey())))
                .toList();
        client.request(Actions.PRESENCE, new PresenceReport(present), PresenceResult.class)
                .exceptionally(error -> {
                    logger.warn("Could not tell the Argos Core who is online: " + error.getMessage());
                    return null;
                });
    }

    public void start(String platformName, String platformVersion) {
        roleNodes.connectLuckPerms();
        client.start();
        JsonObject data = new JsonObject();
        data.addProperty("platform", platformName);
        data.addProperty("version", platformVersion);
        client.send(Events.server(EventTypes.SERVER_START, data));
    }

    /**
     * @param onlineMode whether Mojang confirmed this login
     * @return the message to turn the player away with, or empty to let them in
     */
    public Optional<String> checkLogin(UUID playerId, InetAddress address, boolean onlineMode) {
        return guard.check(playerId, address, onlineMode);
    }

    /** @param onlineMode whether Mojang confirmed this login */
    public void loggedIn(UUID playerId, String name, InetAddress address, boolean onlineMode, int protocolVersion,
            String virtualHost) {
        guard.loggedIn(playerId, address, onlineMode);
        JsonObject session = guard.sessionData(playerId, address, protocolVersion, virtualHost);
        consoleAccess(playerId, session);
        client.send(Events.player(EventTypes.SESSION_START, playerId, name, session));
        roleNodes.joined(playerId, name);
    }

    /** Once a minute: role nodes may have changed without anyone telling the proxy. */
    public void checkRoles() {
        roleNodes.tick();
    }

    public void loggedOut(UUID playerId, String name) {
        guard.loggedOut(playerId);
        roleNodes.left(playerId);
        client.send(Events.player(EventTypes.SESSION_END, playerId, name, null));
    }

    /** @param from the server the player left, or {@code null} right after logging in */
    public void switched(UUID playerId, String name, String from, String to) {
        JsonObject data = new JsonObject();
        if (from != null) {
            data.addProperty("from", from);
        }
        data.addProperty("to", to);
        consoleAccess(playerId, data);
        client.send(Events.player(EventTypes.SERVER_SWITCH, playerId, name, data));
        if (from != null) {
            // Permission plugins may give nodes per server.
            roleNodes.switched(playerId, name);
        }
    }

    /** Client details that arrive after login: brand, language, view distance and so on. */
    public void clientInfo(UUID playerId, String name, JsonObject info) {
        if (info.size() > 0) {
            client.send(Events.player(EventTypes.CLIENT_INFO, playerId, name, info));
        }
    }

    @Override
    public void close() {
        roleNodes.close();
        client.close();
    }
}
