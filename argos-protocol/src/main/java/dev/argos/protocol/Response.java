package dev.argos.protocol;

import com.google.gson.JsonObject;

/**
 * The Core's answer to a {@link Request}.
 *
 * @param errorCode {@code null} on success, otherwise one of {@link dev.argos.protocol.rpc.ErrorCodes}
 * @param errorMessage English description of the error, shown when the plugin has no translation for the code
 * @param payload the action's result record on success
 */
public record Response(long id, String errorCode, String errorMessage, JsonObject payload) implements Message {

    public static Response success(long id, JsonObject payload) {
        return new Response(id, null, null, payload);
    }

    public static Response failure(long id, String errorCode, String errorMessage) {
        return new Response(id, errorCode, errorMessage, null);
    }

    public boolean isSuccess() {
        return errorCode == null;
    }
}
