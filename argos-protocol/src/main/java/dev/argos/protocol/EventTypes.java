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

    /**
     * Anticheat flags of one check, folded together over up to a minute (Agent). Data: {@code source}
     * ({@code grim}, {@code vulcan}, or the plugin that reported through the Argos API), {@code check},
     * {@code count}, {@code violations} (the highest level the check reached), {@code verbose} (details of the
     * last flag, shortened), {@code ping} (milliseconds, if known), {@code experimental}, and {@code silent} for
     * an own check of Argos in silent mode, whose flags are stored but count for nothing.
     */
    public static final String FLAG = "flag";

    /**
     * An own check of Argos reached a threshold of its actions (Agent). Data: {@code check}, {@code level} (the
     * violation level), {@code action}: {@code setback}, {@code kick} or {@code suggest-security-ban}. The last
     * one asks the staff to look at the player; Argos never bans by itself.
     */
    public static final String ANTICHEAT_ACTION = "anticheat_action";

    /**
     * Whether a staff member has the permission {@code argos.console.access} on this server (Agent), sent when
     * they join. Data: {@code granted}. Without it the Core locks their Console account: permission plugins can
     * take Console access away, never give it.
     */
    public static final String CONSOLE_ACCESS = "console_access";

    private EventTypes() {
    }
}
