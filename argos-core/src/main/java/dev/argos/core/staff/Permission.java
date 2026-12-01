package dev.argos.core.staff;

import java.util.Arrays;
import java.util.Optional;

/**
 * What a staff role allows, in the Console and in game alike. Managers give roles any of these; the owner
 * role, Manager, always has all of them.
 */
public enum Permission {

    CASES_VIEW("cases.view", "Cases", "See the case queue, cases, player files and punishments", true),
    CASES_TAKE("cases.take", "Cases", "Take a case nobody has, give it back, and open a case for a player", true),
    CASES_HOLD("cases.hold", "Cases", "Put a case on hold while waiting for something, and take it off hold", true),
    CASES_DECIDE("cases.decide", "Cases",
            "Give the verdict on one's own cases, and change it within the correction window", true),
    CASES_ASSIGN("cases.assign", "Cases", "Hand a case to another staff member, within the role's rank rule", true),
    CASES_TAKE_OVER("cases.take_over", "Cases",
            "Take a case another staff member has, within the role's rank rule", true),
    CASES_CORRECT_OTHERS("cases.correct_others", "Cases",
            "Change verdicts other staff gave, within the correction window and the role's rank rule", true),
    CASES_SECURITY_BAN("cases.decide_security_ban", "Cases",
            "Give the verdict on cases whose player is locked by a security ban", true),
    SCORE_BREAKDOWN("score.breakdown", "Cases", "See what a case's score is made of; every look is logged", true),
    FLAGS_VIEW("flags.view", "Cases",
            "See the anticheat flags of players and cases, and the anticheat checks page", true),
    PANOPTES_VIEW("panoptes.view", "Cases",
            "See Panoptes' rules and word lists, and what they caught in a player's activity", true),

    NOTES_WRITE("notes.write", "Notes and evidence",
            "Write notes only staff see, and mark moments in a player's activity", true),
    EVIDENCE_ADD("evidence.add", "Notes and evidence",
            "Attach screenshots and clips to a case, and remove one's own", true),
    EVIDENCE_REMOVE_ANY("evidence.remove_any", "Notes and evidence",
            "Remove screenshots and clips other staff attached", true),

    PLAYERS_CONNECTIONS("players.connections", "Players",
            "See country, provider and VPN use of a player's connections; every look needs a code", true),
    PLAYERS_LINKS("players.links", "Players",
            "See which accounts played from the same internet connection as a player", true),
    PLAYERS_GOTO("players.goto", "Players", "Move oneself in game to the server a player is on", true),
    PLAYERS_MOMENT("players.moment", "Players",
            "See the chat and actions of everyone on a server in the minutes around a moment", true),
    BLACKBOX_WATCH("blackbox.watch", "Players",
            "Prepare blackbox recordings on a game server and watch them there", true),

    PUNISH_KICK("punish.kick", "Punishments", "Kick a player off the server in game; they can join again", true),
    PUNISH_MUTE("punish.mute", "Punishments", "Mute a player in game for up to an hour", true),
    PUNISH_SECURITY_BAN("punish.security_ban", "Punishments",
            "Lock an account in game until its case is decided, and lift such a lock", true),
    PUNISH_IN_GAME("punish.in_game", "Punishments",
            "Give punishments from the catalogue in game while the emergency mode is on", true),
    PUNISH_PERMANENT("punish.permanent", "Punishments", "Give bans that never run out", true),
    PUNISH_IP("punish.ip", "Punishments", "Ban the address a player connects from, not only the account", true),
    PUNISH_REVOKE("punish.revoke", "Punishments",
            "Take back punishments other staff gave, within the role's rank rule", true),
    PUNISH_REVOKE_ANY("punish.revoke_any", "Punishments",
            "Take back any punishment other staff gave, regardless of rank", true),
    WAVES_SKIP("waves.skip", "Punishments", "Give a verdict at once instead of in the next ban wave", true),
    APPEALS_DECIDE("appeals.decide", "Punishments",
            "Accept or reject appeals; accepting one takes the punishment back", true),

    ALERTS_REPORTS("alerts.reports", "Alerts in game", "See new reports in the chat in game", true),
    ALERTS_PUNISHMENTS("alerts.punishments", "Alerts in game",
            "See punishments given and taken back in the chat in game", true),
    ALERTS_FLAGS("alerts.flags", "Alerts in game", "See in the chat in game when the anticheat opens a case", true),
    ALERTS_PANOPTES("alerts.panoptes", "Alerts in game",
            "See in the chat in game what Panoptes rules point out to staff", true),

    CATALOG_EDIT("catalog.edit", "Administration",
            "Change the reasons of the punishment catalogue and their levels", true),
    EMERGENCY_SWITCH("emergency.switch", "Administration",
            "Switch the emergency mode on and off; it ends by itself after 24 hours", true),
    WAVES_MANAGE("waves.manage", "Administration",
            "Switch ban waves on and off, set their schedule, and run a wave early", true),
    AUDIT_VIEW("audit.view", "Administration", "Read the log of every staff action", true),
    /** A server's token speaks for that server; only the owner role hands them out. */
    SERVERS_MANAGE("servers.manage", "Administration",
            "Add servers to the network, and replace or revoke their tokens", false),
    STATUS_VIEW("status.view", "Administration",
            "See the status page: connected servers, load and recent problems", true),
    PANOPTES_MANAGE("panoptes.manage", "Administration", "Create and change Panoptes rules and word lists", true),
    NOTIFICATIONS_MANAGE("notifications.manage", "Administration",
            "Set up the Discord notifications for critical cases, appeals and Panoptes", true),
    /** Running console commands on the game servers is as good as being an operator there. */
    PANOPTES_COMMANDS("panoptes.commands", "Administration",
            "Let Panoptes rules run console commands on the game servers", true),
    /** Roles, staff and Console accounts. Only the owner role has it, so nobody can raise themselves. */
    STAFF_MANAGE("staff.manage", "Administration",
            "Give and take roles, change roles, and manage Console accounts", false);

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
