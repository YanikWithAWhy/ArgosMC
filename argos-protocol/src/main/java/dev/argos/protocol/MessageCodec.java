package dev.argos.protocol;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Map;

/**
 * Turns messages into JSON text frames and back. Every frame is a JSON object with a {@code type} field that
 * names the message.
 */
public final class MessageCodec {

    static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private static final Map<String, Class<? extends Message>> TYPES = Map.of(
            "hello", Hello.class,
            "welcome", Welcome.class,
            "event_batch", EventBatch.class,
            "ack", Ack.class,
            "request", Request.class,
            "response", Response.class,
            "push", Push.class);

    private MessageCodec() {
    }

    public static String encode(Message message) {
        JsonObject json = GSON.toJsonTree(message).getAsJsonObject();
        json.addProperty("type", typeOf(message));
        return GSON.toJson(json);
    }

    public static Message decode(String text) {
        JsonObject json;
        try {
            json = JsonParser.parseString(text).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new ProtocolException("not a JSON object", e);
        }
        JsonElement type = json.remove("type");
        if (type == null || !type.isJsonPrimitive()) {
            throw new ProtocolException("message has no type");
        }
        Class<? extends Message> messageClass = TYPES.get(type.getAsString());
        if (messageClass == null) {
            throw new ProtocolException("unknown message type '" + type.getAsString() + "'");
        }
        try {
            return GSON.fromJson(json, messageClass);
        } catch (RuntimeException e) {
            throw new ProtocolException("invalid " + type.getAsString() + " message: " + e.getMessage(), e);
        }
    }

    private static String typeOf(Message message) {
        return switch (message) {
            case Hello ignored -> "hello";
            case Welcome ignored -> "welcome";
            case EventBatch ignored -> "event_batch";
            case Ack ignored -> "ack";
            case Request ignored -> "request";
            case Response ignored -> "response";
            case Push ignored -> "push";
        };
    }
}
