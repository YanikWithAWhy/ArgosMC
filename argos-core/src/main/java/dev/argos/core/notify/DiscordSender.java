package dev.argos.core.notify;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Sends to Discord, waiting once when Discord asks to slow down. */
@Component
class DiscordSender implements WebhookSender {

    private static final Duration MAX_WAIT = Duration.ofSeconds(10);

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @Override
    public String send(String url, JsonObject message) {
        try {
            for (int attempt = 1; ; attempt++) {
                HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(15))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(message.toString()))
                        .build(), HttpResponse.BodyHandlers.ofString());
                int status = response.statusCode();
                if (status / 100 == 2) {
                    return null;
                }
                if (status == 429 && attempt == 1) {
                    Thread.sleep(retryAfter(response).toMillis());
                    continue;
                }
                return switch (status) {
                    case 401, 403, 404 -> "Discord does not know this webhook any more (HTTP " + status + ")";
                    case 429 -> "Discord asked to slow down";
                    default -> "Discord answered HTTP " + status;
                };
            }
        } catch (IOException e) {
            return "Discord could not be reached: " + e.getMessage();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "Interrupted";
        }
    }

    private static Duration retryAfter(HttpResponse<String> response) {
        try {
            double seconds = JsonParser.parseString(response.body()).getAsJsonObject().get("retry_after").getAsDouble();
            Duration wait = Duration.ofMillis((long) (seconds * 1000));
            return wait.compareTo(MAX_WAIT) > 0 ? MAX_WAIT : wait;
        } catch (RuntimeException e) {
            return Duration.ofSeconds(2);
        }
    }
}
