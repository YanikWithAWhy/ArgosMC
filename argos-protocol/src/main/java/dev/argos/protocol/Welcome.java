package dev.argos.protocol;

import java.util.Objects;

/** The Core's answer to {@link Hello}. Events may be sent once it arrived. */
public record Welcome(int protocolVersion, String serverName, String coreVersion) implements Message {

    public Welcome {
        Objects.requireNonNull(serverName, "serverName");
        Objects.requireNonNull(coreVersion, "coreVersion");
    }
}
