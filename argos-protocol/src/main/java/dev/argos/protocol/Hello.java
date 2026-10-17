package dev.argos.protocol;

import java.util.Objects;

/**
 * First message of every connection, sent by the Agent or Gateway.
 *
 * <p>The server itself is identified by the token in the handshake, not by anything in this message.
 */
public record Hello(int protocolVersion, ServerRole role, String platform, String platformVersion,
        String pluginVersion) implements Message {

    public Hello {
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(platform, "platform");
        Objects.requireNonNull(platformVersion, "platformVersion");
        Objects.requireNonNull(pluginVersion, "pluginVersion");
    }
}
