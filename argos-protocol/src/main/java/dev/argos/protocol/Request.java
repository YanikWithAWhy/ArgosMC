package dev.argos.protocol;

import com.google.gson.JsonObject;
import java.util.Objects;

/**
 * Asks the Core to do something, answered by a {@link Response} with the same id.
 *
 * @param action one of {@link dev.argos.protocol.rpc.Actions}
 * @param payload the action's request record, see {@link dev.argos.protocol.rpc.Payloads}
 */
public record Request(long id, String action, JsonObject payload) implements Message {

    public Request {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(payload, "payload");
    }
}
