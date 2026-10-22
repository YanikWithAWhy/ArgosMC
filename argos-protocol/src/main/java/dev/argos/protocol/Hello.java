package dev.argos.protocol;

import java.util.Objects;

/**
 * First message of every connection, sent by the Agent or Gateway.
 *
 * <p>The server itself is identified by the token in the handshake, not by anything in this message.
 *
 * @param standalone {@code true} for an Agent on a single server without proxy; it then also does the Gateway's
 *     job of checking logins
 * @param inGamePunishments the operator allows {@code /punish} in game permanently, not only in emergency mode.
 *     Only counts from servers that check logins, so the setting lives in the proxy's config and a game server
 *     behind it cannot switch it on.
 */
public record Hello(int protocolVersion, ServerRole role, boolean standalone, boolean inGamePunishments,
        String platform, String platformVersion, String pluginVersion) implements Message {

    public Hello {
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(platform, "platform");
        Objects.requireNonNull(platformVersion, "platformVersion");
        Objects.requireNonNull(pluginVersion, "pluginVersion");
    }

    /** Whether this server checks logins and therefore sees players' IP addresses. */
    public boolean handlesLogins() {
        return role == ServerRole.GATEWAY || standalone;
    }
}
