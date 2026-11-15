package dev.argos.core.notify;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/** Takes the place of Discord in tests: keeps what would have been sent. */
@Component
@Primary
@ConditionalOnProperty("argos.test.record-webhooks")
public class RecordingSender implements WebhookSender {

    public record Sent(String url, JsonObject message) {
    }

    public final List<Sent> sent = new CopyOnWriteArrayList<>();
    public volatile String nextError;

    @Override
    public String send(String url, JsonObject message) {
        sent.add(new Sent(url, message));
        return nextError;
    }
}
