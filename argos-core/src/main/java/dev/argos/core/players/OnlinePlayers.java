package dev.argos.core.players;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Who is online and on which server, kept in memory from the events. After a Core restart it fills up again as
 * players move around.
 */
@Component
public class OnlinePlayers {

    private final Map<UUID, String> serverByPlayer = new ConcurrentHashMap<>();

    /** @param server the proxy's name of the game server, or the standalone server's name */
    public void at(UUID playerId, String server) {
        serverByPlayer.put(playerId, server);
    }

    public void online(UUID playerId) {
        serverByPlayer.putIfAbsent(playerId, "");
    }

    public void offline(UUID playerId) {
        serverByPlayer.remove(playerId);
    }

    public int count() {
        return serverByPlayer.size();
    }

    public boolean isOnline(UUID playerId) {
        return serverByPlayer.containsKey(playerId);
    }

    /** The server the player is on, if known. */
    public Optional<String> serverOf(UUID playerId) {
        return Optional.ofNullable(serverByPlayer.get(playerId)).filter(server -> !server.isEmpty());
    }
}
