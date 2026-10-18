package dev.argos.protocol;

import com.google.gson.JsonObject;
import java.util.Objects;

/**
 * Sent by the Core on its own, e.g. when a punishment was issued somewhere else.
 *
 * @param topic one of {@link dev.argos.protocol.rpc.Topics}
 */
public record Push(String topic, JsonObject payload) implements Message {

    public Push {
        Objects.requireNonNull(topic, "topic");
        Objects.requireNonNull(payload, "payload");
    }
}
