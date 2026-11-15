package dev.argos.core.notify;

import com.google.gson.JsonObject;

/** Posts a message to a webhook address. Tests put a recorder in its place. */
public interface WebhookSender {

    /** @return {@code null} once Discord took the message, otherwise what went wrong in a few words */
    String send(String url, JsonObject message);
}
