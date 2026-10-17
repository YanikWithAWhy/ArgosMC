package dev.argos.protocol;

import com.google.gson.JsonObject;
import java.util.Objects;
import java.util.UUID;

/**
 * A single observation from an Agent or Gateway.
 *
 * @param id unique per event; the Core ignores events it already stored, so batches can be resent safely
 * @param type one of {@link EventTypes}
 * @param timestamp when it happened, in epoch milliseconds
 * @param playerId the player involved, or {@code null}
 * @param playerName the player's name at that time, or {@code null}
 * @param data type-specific details, or {@code null}
 */
public record Event(UUID id, String type, long timestamp, UUID playerId, String playerName, JsonObject data) {

    public Event {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
    }
}
