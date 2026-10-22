package dev.argos.protocol;

/** Version of the messages exchanged between Agents, Gateways and the Core. */
public final class ProtocolVersion {

    /** Bump this on every incompatible change to a message in this package. */
    public static final int CURRENT = 4;

    private ProtocolVersion() {
    }
}
