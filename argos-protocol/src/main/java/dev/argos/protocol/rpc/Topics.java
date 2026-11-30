package dev.argos.protocol.rpc;

/** Values of {@link dev.argos.protocol.Push#topic()}, each with its payload record. */
public final class Topics {

    /** {@link PunishmentSnapshot}: all active bans and mutes, sent right after the Welcome. */
    public static final String PUNISHMENT_SNAPSHOT = "punishment_snapshot";

    /** {@link PunishmentInfo}: a new ban, mute, warning or kick. */
    public static final String PUNISHMENT_ADDED = "punishment_added";

    /** {@link PunishmentRevoked}. */
    public static final String PUNISHMENT_REVOKED = "punishment_revoked";

    /**
     * {@link PunishmentDigest}: every few minutes, so a server that missed a push notices and fetches the list
     * again with {@link Actions#PUNISHMENT_SNAPSHOT}.
     */
    public static final String PUNISHMENT_DIGEST = "punishment_digest";

    /** {@link StaffSnapshot}: everyone with a staff role, sent after the Welcome and on changes. */
    public static final String STAFF_SNAPSHOT = "staff_snapshot";

    /** {@link StaffAlert}: show a message to staff members who are online. */
    public static final String STAFF_ALERT = "staff_alert";

    /** {@link KickPlayer}: disconnect a player. Gateways act on it, Agents only when standalone. */
    public static final String KICK_PLAYER = "kick_player";

    /** {@link ConnectPlayer}: send a player to another server of the network. Gateways only. */
    public static final String CONNECT_PLAYER = "connect_player";

    /**
     * {@link ConsoleConfirmPrompt}: a staff member logs into the Console and confirms it in game. Agents show the
     * prompt to that player if they are on the server.
     */
    public static final String CONSOLE_CONFIRM_PROMPT = "console_confirm_prompt";

    /**
     * {@link RoleNodes}: the permission nodes of the staff roles. Sent to the servers that check logins after the
     * Welcome and whenever roles or their source change.
     */
    public static final String ROLE_NODES = "role_nodes";

    /** {@link PanoptesRules}: Panoptes' rules and the words of the enabled word lists. Agents only. */
    public static final String PANOPTES_RULES = "panoptes_rules";

    /** {@link PanoptesPlayer}: what the rules need to know about a player from the network. Agents only. */
    public static final String PANOPTES_PLAYER = "panoptes_player";

    /** {@link PanoptesTrigger}: something in the Core the rules may react to. Agents only. */
    public static final String PANOPTES_TRIGGER = "panoptes_trigger";

    /**
     * {@link BlackboxReplay}: a staff member asked in the Console to watch a recording in game. Only the Agent of
     * the server they are on gets it; it prepares the replay and reports how far it is with a
     * {@code blackbox_replay_status} event.
     */
    public static final String BLACKBOX_REPLAY = "blackbox_replay";

    /** {@link BlackboxReplayStart}: the prepared replay may start; the Agent takes the staff member into it. */
    public static final String BLACKBOX_REPLAY_START = "blackbox_replay_start";

    /**
     * {@link PlayerNotice}: a message for one player, e.g. that their report led to action. Only the Agent of the
     * server the player is on gets it.
     */
    public static final String PLAYER_NOTICE = "player_notice";

    private Topics() {
    }
}
