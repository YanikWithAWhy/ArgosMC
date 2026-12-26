package dev.argos.protocol;

import java.util.Objects;

/**
 * The Core's answer to {@link Hello}. Events and requests may be sent once it arrived.
 *
 * @param ipHashKey key for {@link IpHasher}, Base64; only sent to servers that check logins, otherwise {@code null}
 * @param appealUrl the Core's appeal page when appeals are on, otherwise {@code null}; the ban screen points there,
 *     with an {@link AppealCode}, unless the server names its own place to appeal
 */
public record Welcome(int protocolVersion, String serverName, String coreVersion, String ipHashKey, String appealUrl)
        implements Message {

    public Welcome {
        Objects.requireNonNull(serverName, "serverName");
        Objects.requireNonNull(coreVersion, "coreVersion");
    }
}
