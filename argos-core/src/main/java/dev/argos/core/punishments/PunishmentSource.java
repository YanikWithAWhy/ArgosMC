package dev.argos.core.punishments;

/** Where a punishment was issued. */
public enum PunishmentSource {
    /** As the verdict of a case. */
    CONSOLE,
    /** With a command: immediate measures, or punishments where the proxy's config allows them. */
    INGAME,
    /** With a command while the emergency mode was on. */
    EMERGENCY,
    /** By Panoptes, the automatic rules for what players write. */
    PANOPTES
}
