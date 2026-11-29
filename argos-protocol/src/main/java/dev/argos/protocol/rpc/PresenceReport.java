package dev.argos.protocol.rpc;

import java.util.List;
import java.util.UUID;

/**
 * Who is online where, from a server that checks logins: the proxy, or a standalone server. Sent after every
 * (re)connect, so the Core knows it after its own restart too, before anyone switches servers again.
 *
 * @param players everyone online; for the proxy with the proxy's name of the game server they are on
 */
public record PresenceReport(List<Present> players) {

    public PresenceReport {
        players = players == null ? List.of() : List.copyOf(players);
    }

    /** @param server the proxy's name of the game server, or {@code null} while between servers or standalone */
    public record Present(UUID id, String name, String server) {
    }
}
