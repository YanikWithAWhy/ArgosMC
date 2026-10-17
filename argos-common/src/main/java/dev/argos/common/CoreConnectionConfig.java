package dev.argos.common;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Objects;

/** Where the Core is and how this server identifies itself. */
public record CoreConnectionConfig(URI uri, String token) {

    public CoreConnectionConfig {
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(token, "token");
    }

    /**
     * Validates the values from a config file.
     *
     * @throws IllegalArgumentException with a message meant for the server owner
     */
    public static CoreConnectionConfig of(String url, String token) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("core.url is not set");
        }
        URI uri;
        try {
            uri = new URI(url.trim());
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("core.url is not a valid URL: " + url);
        }
        if (!"ws".equals(uri.getScheme()) && !"wss".equals(uri.getScheme())) {
            throw new IllegalArgumentException("core.url must start with ws:// or wss://, got " + url);
        }
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("core.token is not set");
        }
        return new CoreConnectionConfig(uri, token.trim());
    }

    @Override
    public String toString() {
        return "CoreConnectionConfig[uri=" + uri + ", token=***]";
    }
}
