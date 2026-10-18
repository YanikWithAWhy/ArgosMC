package dev.argos.protocol;

/**
 * Known values of {@link Event#type()}.
 *
 * <p>Types are plain strings rather than an enum, so an older Core still accepts events from a newer plugin.
 */
public final class EventTypes {

    /** An Agent or Gateway started. */
    public static final String SERVER_START = "server_start";

    /**
     * A player entered the network (Gateway, or standalone Agent). Data: {@code ip} (dropped by the Core after
     * hashing), {@code ipHash}, {@code subnetHash}, {@code protocolVersion}, {@code virtualHost}, optionally
     * {@code bedrock} with {@code device}, {@code input} and {@code xuid}.
     */
    public static final String SESSION_START = "session_start";

    /** A player left the network (Gateway, or standalone Agent). */
    public static final String SESSION_END = "session_end";

    /** A player moved to another game server (Gateway). Data: {@code from} (absent at login), {@code to}. */
    public static final String SERVER_SWITCH = "server_switch";

    /**
     * Details the client reported after login. Data: any of {@code brand}, {@code locale}, {@code viewDistance},
     * {@code chatMode}, {@code mainHand}, {@code channels}. The Core merges them into the open session.
     */
    public static final String CLIENT_INFO = "client_info";

    /** A player joined a game server (Agent). */
    public static final String PLAYER_JOIN = "player_join";

    /** A player left a game server (Agent). */
    public static final String PLAYER_QUIT = "player_quit";

    /** A chat message (Agent). Data: {@code message}. */
    public static final String CHAT = "chat";

    /** A command a player ran (Agent). Data: {@code command}. Commands with passwords are never sent. */
    public static final String COMMAND = "command";

    private EventTypes() {
    }
}
