package dev.argos.loadtest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Logs into the Console as the load test's Supporter and times the pages staff open most: the dashboard and the
 * case list. Uses the account the Core's load test profile creates.
 */
final class ConsoleProbe {

    private final String base;
    private final HttpClient http = HttpClient.newBuilder()
            .cookieHandler(new CookieManager())
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    final Latencies dashboard = new Latencies();
    final Latencies caseList = new Latencies();
    int failures;

    /** @param agentUrl the WebSocket address of the Core; the Console runs on the same host and port */
    ConsoleProbe(String agentUrl) {
        URI uri = URI.create(agentUrl);
        this.base = (uri.getScheme().equals("wss") ? "https" : "http") + "://" + uri.getAuthority();
    }

    void login(String name, String password, String base32Secret) throws IOException, InterruptedException {
        JsonObject login = new JsonObject();
        login.addProperty("name", name);
        login.addProperty("password", password);
        HttpResponse<String> started = post("/api/auth/login", login);
        if (started.statusCode() != 200) {
            throw new IllegalStateException("Console login failed: " + started.statusCode() + " " + started.body());
        }
        JsonObject code = new JsonObject();
        code.addProperty("challenge", JsonParser.parseString(started.body()).getAsJsonObject().get("challenge")
                .getAsString());
        code.addProperty("code", totp(base32Secret, Instant.now()));
        HttpResponse<String> verified = post("/api/auth/code", code);
        if (verified.statusCode() != 200) {
            throw new IllegalStateException("Console code failed: " + verified.statusCode() + " " + verified.body());
        }
    }

    /** Opens both pages once and records how long they took. */
    void probe() {
        time("/api/dashboard", dashboard);
        time("/api/cases?view=all", caseList);
    }

    private void time(String path, Latencies into) {
        long start = System.nanoTime();
        try {
            HttpResponse<String> response = http.send(request(path).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) {
                into.add((System.nanoTime() - start) / 1_000_000);
            } else {
                failures++;
            }
        } catch (IOException e) {
            failures++;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private HttpResponse<String> post(String path, JsonObject body) throws IOException, InterruptedException {
        return http.send(request(path).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(base + path))
                .header("X-Argos-Console", "1")
                .timeout(Duration.ofSeconds(30));
    }

    /** RFC 6238 with SHA-1, six digits and 30-second steps, as the Console expects. */
    static String totp(String base32Secret, Instant now) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(base32(base32Secret), "HmacSHA1"));
            byte[] hash = mac.doFinal(ByteBuffer.allocate(8).putLong(now.getEpochSecond() / 30).array());
            int offset = hash[hash.length - 1] & 0x0f;
            int binary = ((hash[offset] & 0x7f) << 24) | ((hash[offset + 1] & 0xff) << 16)
                    | ((hash[offset + 2] & 0xff) << 8) | (hash[offset + 3] & 0xff);
            return String.format(Locale.ROOT, "%06d", binary % 1_000_000);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] base32(String text) {
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
        String clean = text.replace("=", "").toUpperCase(Locale.ROOT);
        byte[] out = new byte[clean.length() * 5 / 8];
        int buffer = 0;
        int bits = 0;
        int index = 0;
        for (char c : clean.toCharArray()) {
            buffer = (buffer << 5) | alphabet.indexOf(c);
            bits += 5;
            if (bits >= 8) {
                out[index++] = (byte) (buffer >> (bits - 8));
                bits -= 8;
            }
        }
        return out;
    }
}
