package dev.argos.protocol;

public enum PunishmentType {
    WARN,
    KICK,
    MUTE,
    BAN,
    IP_BAN,
    /** Temporary lock until a case is decided. Only set by hand, from Senior-Moderator up. */
    SECURITY_BAN;

    /** Whether a player with this punishment may not join. */
    public boolean blocksLogin() {
        return this == BAN || this == IP_BAN || this == SECURITY_BAN;
    }
}
