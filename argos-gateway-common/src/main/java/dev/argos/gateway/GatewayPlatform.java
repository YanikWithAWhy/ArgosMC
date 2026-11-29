package dev.argos.gateway;

import java.util.Map;
import java.util.UUID;

/** What the Gateway needs from Velocity or BungeeCord. Both calls may come from any thread. */
public interface GatewayPlatform {

    /** Disconnects the player if online. {@code message} uses {@code §} colour codes. */
    void kick(UUID playerId, String message);

    /** Sends the player to a server of the network, by the proxy's server name. */
    void connect(UUID playerId, String server);

    /** What the proxy's permission plugin says; only asked for players who are online. */
    boolean hasPermission(UUID playerId, String permission);

    /** Everyone online on the network, by id, with their names. */
    Map<UUID, String> onlinePlayers();

    /** Everyone on a game server right now, by id, with the proxy's name of that server. */
    Map<UUID, String> currentServers();
}
