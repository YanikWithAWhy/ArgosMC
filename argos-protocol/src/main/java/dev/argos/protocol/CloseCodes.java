package dev.argos.protocol;

/**
 * WebSocket close codes the Core uses to end a connection. An unknown token is already rejected during the
 * handshake with HTTP 401.
 */
public final class CloseCodes {

    /** The Agent or Gateway speaks another {@link ProtocolVersion}. */
    public static final int UNSUPPORTED_PROTOCOL = 4002;

    /** A message could not be read or arrived out of order. */
    public static final int INVALID_MESSAGE = 4003;

    /** The token belongs to a server with another {@link ServerRole}. */
    public static final int ROLE_MISMATCH = 4004;

    /** The server's token was revoked or replaced in the Console. */
    public static final int TOKEN_REVOKED = 4005;

    /** Another connection with the same token took over; only one connection per token is kept. */
    public static final int REPLACED = 4006;

    private CloseCodes() {
    }
}
