package dev.argos.protocol;

import java.util.Objects;

/**
 * The Core's answer to {@link Hello}. Events and requests may be sent once it arrived.
 *
 * @param ipHashKey key for {@link IpHasher}, Base64; only sent to servers that check logins, otherwise {@code null}
 */
public record Welcome(int protocolVersion, String serverName, String coreVersion, String ipHashKey)
        implements Message {

    public Welcome {
        Objects.requireNonNull(serverName, "serverName");
        Objects.requireNonNull(coreVersion, "coreVersion");
    }
}
