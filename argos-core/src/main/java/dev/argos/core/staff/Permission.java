package dev.argos.core.staff;

import java.util.Arrays;
import java.util.Optional;

/**
 * What a staff role allows, in the Console and in game alike. Managers give roles any of these; the owner
 * role, Manager, always has all of them.
 */
public enum Permission {

    CASES_VIEW("cases.view", "Cases", "See cases, player files and punishments", true),
    CASES_WORK("cases.work", "Cases", "Take cases, put them on hold, write notes and decide their own cases", true),
    CASES_ASSIGN("cases.assign", "Cases", "Hand cases to staff of the same or a lower rank, and take over cases", true),
    CASES_SECURITY_BAN("cases.decide_security_ban", "Cases", "Decide cases with a security ban", true),
    SCORE_BREAKDOWN("score.breakdown", "Cases", "See what a case's score is made of", true),

    PLAYERS_CONNECTIONS("players.connections", "Players", "See country, provider and VPN use of a player's connections", true),
    PLAYERS_GOTO("players.goto", "Players", "Go to a player's server with /argos goto", true),

    PUNISH_KICK("punish.kick", "Punishments", "Kick players with /kick", true),
    PUNISH_MUTE("punish.mute", "Punishments", "Mute players for up to an hour with /mute", true),
    PUNISH_SECURITY_BAN("punish.security_ban", "Punishments", "Lock accounts with a security ban, and lift security bans", true),
    PUNISH_IN_GAME("punish.in_game", "Punishments", "Use /punish in game while the emergency mode is on", true),
    PUNISH_PERMANENT("punish.permanent", "Punishments", "Ban permanently", true),
    PUNISH_IP("punish.ip", "Punishments", "Ban addresses (IP bans)", true),
    PUNISH_REVOKE("punish.revoke", "Punishments", "Revoke punishments issued by lower ranks", true),
    PUNISH_REVOKE_ANY("punish.revoke_any", "Punishments", "Revoke any punishment except one's own", true),
    APPEALS_DECIDE("appeals.decide", "Punishments",
            "Answer appeals; accepting one revokes the punishment under the rules above", true),

    ALERTS_REPORTS("alerts.reports", "Alerts in game", "See new reports in chat", true),
    ALERTS_PUNISHMENTS("alerts.punishments", "Alerts in game", "See new and revoked punishments in chat", true),
    ALERTS_FLAGS("alerts.flags", "Alerts in game", "See cases Argos opened after anticheat flags", true),
    ALERTS_PANOPTES("alerts.panoptes", "Alerts in game", "See what Panoptes' rules point out to staff", true),

    CATALOG_EDIT("catalog.edit", "Administration", "Change the punishment catalogue", true),
    EMERGENCY_SWITCH("emergency.switch", "Administration", "Switch the emergency mode on and off", true),
    AUDIT_VIEW("audit.view", "Administration", "Read the audit log", true),
    SERVERS_MANAGE("servers.manage", "Administration", "Add servers and replace or revoke their tokens", true),
    STATUS_VIEW("status.view", "Administration", "See the status page: servers, load and problems", true),
    PANOPTES_MANAGE("panoptes.manage", "Administration", "Set up Panoptes: its rules and the word lists", true),
    NOTIFICATIONS_MANAGE("notifications.manage", "Administration",
            "Set up Discord notifications for critical cases, appeals and Panoptes", true),
    /** Running console commands on the game servers is as good as being an operator there. */
    PANOPTES_COMMANDS("panoptes.commands", "Administration",
            "Let Panoptes' rules run console commands on the game servers", true),
    /** Roles, staff and Console accounts. Only the owner role has it, so nobody can raise themselves. */
    STAFF_MANAGE("staff.manage", "Administration", "Manage roles, staff and Console accounts", false);

    private final String key;
    private final String group;
    private final String description;
    private final boolean assignable;

    Permission(String key, String group, String description, boolean assignable) {
        this.key = key;
        this.group = group;
        this.description = description;
        this.assignable = assignable;
    }

    public String key() {
        return key;
    }

    public String group() {
        return group;
    }

    public String description() {
        return description;
    }

    /** Whether Managers can give it to other roles; {@link #STAFF_MANAGE} stays with the owner role. */
    public boolean assignable() {
        return assignable;
    }

    public static Optional<Permission> byKey(String key) {
        return Arrays.stream(values()).filter(permission -> permission.key.equals(key)).findFirst();
    }
}
