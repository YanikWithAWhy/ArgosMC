package dev.argos.protocol.rpc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.argos.protocol.ProtocolException;

/** Converts the records in this package to the JSON payload of requests, responses and pushes. */
public final class Payloads {

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private Payloads() {
    }

    public static JsonObject toJson(Object payload) {
        return GSON.toJsonTree(payload).getAsJsonObject();
    }

    public static <T> T fromJson(JsonObject json, Class<T> type) {
        if (json == null) {
            throw new ProtocolException("missing payload for " + type.getSimpleName());
        }
        try {
            return GSON.fromJson(json, type);
        } catch (RuntimeException e) {
            throw new ProtocolException("invalid " + type.getSimpleName() + ": " + e.getMessage(), e);
        }
    }
}
