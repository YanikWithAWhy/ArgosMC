package dev.argos.common;

import com.google.gson.JsonObject;
import dev.argos.protocol.Event;
import java.util.UUID;

/** Creates {@link Event}s stamped with a fresh id and the current time. */
public final class Events {

    private Events() {
    }

    public static Event server(String type, JsonObject data) {
        return new Event(UUID.randomUUID(), type, System.currentTimeMillis(), null, null, data);
    }

    public static Event player(String type, UUID playerId, String playerName, JsonObject data) {
        return player(type, System.currentTimeMillis(), playerId, playerName, data);
    }

    /** @param timestamp when it happened, epoch milliseconds */
    public static Event player(String type, long timestamp, UUID playerId, String playerName, JsonObject data) {
        return new Event(UUID.randomUUID(), type, timestamp, playerId, playerName, data);
    }
}
