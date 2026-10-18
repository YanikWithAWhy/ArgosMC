package dev.argos.protocol.rpc;

import java.util.UUID;

/** @param server the proxy's name of the target server */
public record ConnectPlayer(UUID playerId, String server) {
}
