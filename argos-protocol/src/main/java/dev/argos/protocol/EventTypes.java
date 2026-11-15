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
     * A player died (Agent). Data: {@code cause} (the damage cause, e.g. {@code entity_attack}, {@code fall}),
     * {@code message} (the death message), {@code world}, {@code x}, {@code y}, {@code z}, and when another player
     * killed them {@code killer} (UUID), {@code killerName} and {@code weapon} (the item in the killer's hand).
     */
    public static final String DEATH = "death";

    /** A player's game mode changed (Agent). Data: {@code from}, {@code to}, e.g. {@code survival}. */
    public static final String GAMEMODE = "gamemode";

    /**
     * A player was teleported by a command, a plugin, or a portal (Agent); ender pearls and the like are left out.
     * Data: {@code cause}, {@code from} and {@code to}, each with {@code world}, {@code x}, {@code y}, {@code z}.
     */
    public static final String TELEPORT = "teleport";

    /**
     * Items a player dropped, folded over a few seconds (Agent). Data: {@code items} (each {@code type} and
     * {@code amount}), {@code total}, and where: {@code world}, {@code x}, {@code y}, {@code z}.
     */
    public static final String ITEM_DROP = "item_drop";

    /**
     * Anticheat flags of one check, folded together over up to a minute (Agent). Data: {@code source}
     * ({@code grim}, {@code vulcan}, or the plugin that reported through the Argos API), {@code check},
     * {@code count}, {@code violations} (the highest level the check reached), {@code verbose} (details of the
     * last flag, shortened), {@code ping} (milliseconds, if known), {@code experimental}, and {@code silent} for
     * an own check of Argos in silent mode, whose flags are stored but count for nothing.
     */
    public static final String FLAG = "flag";

    /**
     * The last minute around a player, sent only when they were flagged or reported (Agent). Data: {@code version}
     * (2), {@code trigger} ({@code flag} or {@code report}), {@code detail} (the check, or the report's category),
     * {@code world}, {@code start} and {@code end} (epoch milliseconds), {@code hits} and {@code hurt}:
     * {@code {t, other, entity, distance, damage}} with t in milliseconds since start, {@code chat}: the player's
     * recent lines, {@code players} and {@code entities}: how many are in the replay, and {@code replay}: base64 of
     * a {@link dev.argos.protocol.replay.ReplayPack} with everyone's movements and the terrain. Agents before
     * version 2 sent {@code samples} instead of the replay.
     */
    public static final String BLACKBOX = "blackbox";

    /**
     * How far preparing a replay for a staff member got (Agent); the player is the staff member. Data:
     * {@code recording}, {@code state} ({@code preparing}, {@code ready}, {@code watching} or {@code failed}),
     * {@code progress} (0 to 1) and, when it failed, {@code message}.
     */
    public static final String BLACKBOX_REPLAY_STATUS = "blackbox_replay_status";

    /**
     * An own check of Argos reached a threshold of its actions (Agent). Data: {@code check}, {@code level} (the
     * violation level), {@code action}: {@code setback}, {@code kick} or {@code suggest-security-ban}. The last
     * one asks the staff to look at the player; Argos never bans by itself.
     */
    public static final String ANTICHEAT_ACTION = "anticheat_action";

    /**
     * A rule of Panoptes did something, or counted (Agent). Data: {@code rule} (its id), {@code ruleName},
     * {@code trigger}, {@code text} (what the player wrote, shortened; absent for triggers without a text),
     * {@code detail} (the check, report category or command), {@code actions} (an array of the actions reached, as
     * in {@link dev.argos.protocol.rpc.PanoptesRules.Action}), {@code counted} and {@code reset} (whether the rule's
     * count went up, or started over), and {@code testMode}: the rule only records, nothing was done.
     */
    public static final String PANOPTES = "panoptes";

    /**
     * Whether a staff member has the permission {@code argos.console.access} on this server (Agent), sent when
     * they join. Data: {@code granted}. Without it the Core locks their Console account: permission plugins can
     * take Console access away, never give it.
     */
    public static final String CONSOLE_ACCESS = "console_access";

    /**
     * Which role nodes a player has (proxy, or standalone Agent), see {@link dev.argos.protocol.rpc.RoleNodes}.
     * Sent at login, and later when the result changes. Data: {@code roles} (ids of the roles whose node the player
     * has), {@code wildcard} (the player has the probe node, so the nodes say nothing), {@code online} (false when a
     * permission plugin was asked about a player who is not on the network).
     */
    public static final String STAFF_NODES = "staff_nodes";

    private EventTypes() {
    }
}
