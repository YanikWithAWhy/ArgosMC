package dev.argos.protocol.rpc;

/** Values of {@link dev.argos.protocol.Request#action()}, each with its request and result record. */
public final class Actions {

    /** {@link PunishRequest} → {@link PunishResult}. Punishment from the catalogue, one or more reasons. */
    public static final String PUNISH = "punish";

    /** {@link SecurityBanRequest} → {@link PunishResult}. */
    public static final String SECURITY_BAN = "security_ban";

    /** {@link KickRequest} → {@link PunishResult}. Immediate measure. */
    public static final String KICK = "kick";

    /** {@link QuickMuteRequest} → {@link PunishResult}. Immediate measure, at most one hour. */
    public static final String QUICK_MUTE = "quick_mute";

    /** {@link RevokeRequest} → {@link PunishResult} with the revoked punishment. */
    public static final String REVOKE = "revoke";

    /** {@link HistoryRequest} → {@link HistoryResult}. */
    public static final String HISTORY = "history";

    /** {@link ReportRequest} → {@link ReportResult}. */
    public static final String REPORT = "report";

    /** {@link CatalogRequest} → {@link CatalogResult}. The active reasons of the punishment catalogue. */
    public static final String CATALOG = "catalog";

    /** {@link GotoRequest} → {@link GotoResult}. Moves a staff member to the server of another player. */
    public static final String GOTO = "goto";

    /** {@link ConsoleSetupRequest} → {@link ConsoleSetupResult}. A one-time link to create a Console account. */
    public static final String CONSOLE_SETUP = "console_setup";

    /** {@link ConsoleConfirmRequest} → {@link ConsoleConfirmResult}. Answer to a {@link ConsoleConfirmPrompt}. */
    public static final String CONSOLE_CONFIRM = "console_confirm";

    /** {@link EmergencyRequest} → {@link EmergencyResult}. Shows or switches the emergency mode. */
    public static final String EMERGENCY = "emergency";

    /**
     * {@link AppealRequest} → {@link AppealResult}. A muted player appeals their mute in game, or asks how their
     * appeal stands.
     */
    public static final String APPEAL = "appeal";

    /**
     * {@link AppealCodeRequest} → {@link AppealCodeResult}. The code a banned player just got to see on their ban
     * screen, which opens the appeal page for them. The Core takes it only from servers that check logins.
     */
    public static final String APPEAL_CODE = "appeal_code";

    /**
     * {@link PunishmentSnapshotRequest} → {@link PunishmentSnapshot}. Every ban and mute in force, for a server whose
     * copy no longer matches the {@link PunishmentDigest}.
     */
    public static final String PUNISHMENT_SNAPSHOT = "punishment_snapshot";

    /**
     * {@link PresenceReport} → {@link PresenceResult}. Who is online where, from the proxy or a standalone server after
     * every (re)connect. The Core takes it only from servers that check logins, and checks against it that a game
     * server speaks only for players who are on it.
     */
    public static final String PRESENCE = "presence";

    private Actions() {
    }
}
