package dev.argos.common;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Objects;

/** Where the Core is and how this server identifies itself. */
public record CoreConnectionConfig(URI uri, String token) {

    public CoreConnectionConfig {
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(token, "token");
    }

    /** Validates the values from a config file; unencrypted {@code ws://} only to this machine. */
    public static CoreConnectionConfig of(String url, String token) {
        return of(url, token, false);
    }

    /**
     * Validates the values from a config file.
     *
     * @param allowInsecure allow unencrypted {@code ws://} to another machine. The token and players' addresses
     *     would cross the network readable to anyone on the way, so it takes this explicit setting.
     * @throws IllegalArgumentException with a message meant for the server owner
     */
    public static CoreConnectionConfig of(String url, String token, boolean allowInsecure) {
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
        if ("ws".equals(uri.getScheme()) && !allowInsecure && !isLoopback(uri.getHost())) {
            throw new IllegalArgumentException("core.url uses unencrypted ws:// to another machine, which would send "
                    + "the token and players' addresses readable over the network. Use wss:// behind a reverse proxy "
                    + "with HTTPS, or set core.allow-insecure to true if the connection is protected otherwise");
        }
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("core.token is not set");
        }
        return new CoreConnectionConfig(uri, token.trim());
    }

    /** This machine: localhost, 127.0.0.0/8 or ::1. */
    static boolean isLoopback(String host) {
        if (host == null) {
            return false;
        }
        String name = host.toLowerCase(Locale.ROOT);
        if (name.startsWith("[") && name.endsWith("]")) {
            name = name.substring(1, name.length() - 1);
        }
        return name.equals("localhost") || name.endsWith(".localhost") || name.startsWith("127.")
                || name.equals("::1") || name.equals("0:0:0:0:0:0:0:1");
    }

    @Override
    public String toString() {
        return "CoreConnectionConfig[uri=" + uri + ", token=***]";
    }
}
