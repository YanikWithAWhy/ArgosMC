package dev.argos.protocol;

/**
 * Known values of {@link Event#type()}.
 *
 * <p>Types are plain strings rather than an enum, so an older Core still accepts events from a newer plugin.
 */
public final class EventTypes {

    /** An Agent or Gateway started. */
    public static final String SERVER_START = "server_start";

    /** A player joined a game server (Agent). */
    public static final String PLAYER_JOIN = "player_join";

    /** A player left a game server (Agent). */
    public static final String PLAYER_QUIT = "player_quit";

    /** A player logged in at the proxy (Gateway). */
    public static final String PROXY_LOGIN = "proxy_login";

    /** A player left the network (Gateway). */
    public static final String PROXY_DISCONNECT = "proxy_disconnect";

    /** A player moved to another game server (Gateway). */
    public static final String SERVER_SWITCH = "server_switch";

    private EventTypes() {
    }
}
