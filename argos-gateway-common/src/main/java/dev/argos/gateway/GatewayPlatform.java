package dev.argos.gateway;

import java.util.UUID;

/** What the Gateway needs from Velocity or BungeeCord. Both calls may come from any thread. */
public interface GatewayPlatform {

    /** Disconnects the player if online. {@code message} uses {@code §} colour codes. */
    void kick(UUID playerId, String message);

    /** Sends the player to a server of the network, by the proxy's server name. */
    void connect(UUID playerId, String server);
}
