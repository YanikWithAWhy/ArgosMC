package dev.argos.core.console.api;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/** A browser stand-in for the Console API: keeps cookies and sends the Console's header. */
final class ConsoleHttp {

    private static final Gson GSON = new Gson();

    private final String base;
    private final HttpClient client;
    private boolean consoleHeader = true;

    ConsoleHttp(int port) {
        this.base = "http://localhost:" + port;
        this.client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    }

    record Response(int status, JsonElement body) {

        JsonObject json() {
            return body.getAsJsonObject();
        }

        String code() {
            return body.isJsonObject() && json().has("code") ? json().get("code").getAsString() : null;
        }
    }

    ConsoleHttp withoutConsoleHeader() {
        consoleHeader = false;
        return this;
    }

    Response get(String path) throws IOException, InterruptedException {
        return send(builder(path).GET());
    }

    Response post(String path, Object body) throws IOException, InterruptedException {
        return post(path, body, null);
    }

    /** @param code a code from the authenticator app, for actions that need one with the request */
    Response post(String path, Object body, String code) throws IOException, InterruptedException {
        return send(builder(path, code).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body == null ? "{}" : GSON.toJson(body))));
    }

    Response put(String path, Object body) throws IOException, InterruptedException {
        return put(path, body, null);
    }

    Response put(String path, Object body, String code) throws IOException, InterruptedException {
        return send(builder(path, code).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(GSON.toJson(body))));
    }

    Response delete(String path) throws IOException, InterruptedException {
        return delete(path, null);
    }

    Response delete(String path, String code) throws IOException, InterruptedException {
        return send(builder(path, code).DELETE());
    }

    HttpResponse<String> raw(String path) throws IOException, InterruptedException {
        return client.send(HttpRequest.newBuilder(URI.create(base + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder builder(String path) {
        return builder(path, null);
    }

    private HttpRequest.Builder builder(String path, String code) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + path));
        if (consoleHeader) {
            builder.header("X-Argos-Console", "1");
        }
        if (code != null) {
            builder.header(Access.CODE_HEADER, code);
        }
        return builder;
    }

    private Response send(HttpRequest.Builder request) throws IOException, InterruptedException {
        HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        String text = response.body();
        JsonElement body = text == null || text.isBlank() ? JsonNull.INSTANCE : JsonParser.parseString(text);
        return new Response(response.statusCode(), body);
    }
}
