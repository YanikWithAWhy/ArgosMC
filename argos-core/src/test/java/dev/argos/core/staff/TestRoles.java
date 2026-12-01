package dev.argos.core.staff;

import static dev.argos.core.staff.Permission.ALERTS_FLAGS;
import static dev.argos.core.staff.Permission.ALERTS_PANOPTES;
import static dev.argos.core.staff.Permission.ALERTS_PUNISHMENTS;
import static dev.argos.core.staff.Permission.ALERTS_REPORTS;
import static dev.argos.core.staff.Permission.APPEALS_DECIDE;
import static dev.argos.core.staff.Permission.AUDIT_VIEW;
import static dev.argos.core.staff.Permission.BLACKBOX_WATCH;
import static dev.argos.core.staff.Permission.CASES_ASSIGN;
import static dev.argos.core.staff.Permission.CASES_DECIDE;
import static dev.argos.core.staff.Permission.CASES_HOLD;
import static dev.argos.core.staff.Permission.CASES_SECURITY_BAN;
import static dev.argos.core.staff.Permission.CASES_TAKE;
import static dev.argos.core.staff.Permission.CASES_TAKE_OVER;
import static dev.argos.core.staff.Permission.CASES_VIEW;
import static dev.argos.core.staff.Permission.EVIDENCE_ADD;
import static dev.argos.core.staff.Permission.EVIDENCE_REMOVE_ANY;
import static dev.argos.core.staff.Permission.NOTES_WRITE;
import static dev.argos.core.staff.Permission.PANOPTES_MANAGE;
import static dev.argos.core.staff.Permission.PLAYERS_CONNECTIONS;
import static dev.argos.core.staff.Permission.PLAYERS_LINKS;
import static dev.argos.core.staff.Permission.FLAGS_VIEW;
import static dev.argos.core.staff.Permission.PANOPTES_VIEW;
import static dev.argos.core.staff.Permission.PLAYERS_GOTO;
import static dev.argos.core.staff.Permission.PLAYERS_MOMENT;
import static dev.argos.core.staff.Permission.PUNISH_IN_GAME;
import static dev.argos.core.staff.Permission.PUNISH_IP;
import static dev.argos.core.staff.Permission.PUNISH_KICK;
import static dev.argos.core.staff.Permission.PUNISH_MUTE;
import static dev.argos.core.staff.Permission.PUNISH_PERMANENT;
import static dev.argos.core.staff.Permission.PUNISH_REVOKE;
import static dev.argos.core.staff.Permission.PUNISH_REVOKE_ANY;
import static dev.argos.core.staff.Permission.PUNISH_SECURITY_BAN;
import static dev.argos.core.staff.Permission.SCORE_BREAKDOWN;
import static dev.argos.core.staff.Permission.STATUS_VIEW;

import java.util.EnumSet;
import java.util.Set;

/** The roles a fresh database starts with, as the migration creates them. */
public final class TestRoles {

    private static final Set<Permission> SUPPORTER_PERMISSIONS = EnumSet.of(CASES_VIEW, BLACKBOX_WATCH, PLAYERS_MOMENT,
            ALERTS_REPORTS, ALERTS_PUNISHMENTS);
    private static final Set<Permission> MODERATOR_PERMISSIONS = with(SUPPORTER_PERMISSIONS, CASES_TAKE, CASES_HOLD,
            CASES_DECIDE, NOTES_WRITE, EVIDENCE_ADD, PLAYERS_GOTO, PUNISH_KICK, PUNISH_MUTE, PUNISH_IN_GAME, ALERTS_FLAGS,
            ALERTS_PANOPTES, FLAGS_VIEW, PANOPTES_VIEW);
    private static final Set<Permission> SENIOR_MODERATOR_PERMISSIONS = with(MODERATOR_PERMISSIONS, CASES_ASSIGN,
            CASES_TAKE_OVER, EVIDENCE_REMOVE_ANY, CASES_SECURITY_BAN, PUNISH_SECURITY_BAN, PUNISH_PERMANENT, PUNISH_IP, PUNISH_REVOKE, APPEALS_DECIDE);
    private static final Set<Permission> ADMIN_PERMISSIONS = with(SENIOR_MODERATOR_PERMISSIONS, SCORE_BREAKDOWN,
            PLAYERS_CONNECTIONS, PLAYERS_LINKS, PUNISH_REVOKE_ANY, AUDIT_VIEW, PANOPTES_MANAGE, STATUS_VIEW);

    public static final Role SUPPORTER = new Role(1, "Supporter", 10, SUPPORTER_PERMISSIONS, false);
    public static final Role MODERATOR = new Role(2, "Moderator", 20, MODERATOR_PERMISSIONS, false);
    public static final Role SENIOR_MODERATOR = new Role(3, "Senior Moderator", 30, SENIOR_MODERATOR_PERMISSIONS, false);
    public static final Role ADMIN = new Role(4, "Admin", 40, ADMIN_PERMISSIONS, false);
    public static final Role MANAGER = new Role(5, "Manager", 50, Set.of(), true);

    private TestRoles() {
    }

    private static Set<Permission> with(Set<Permission> base, Permission... more) {
        EnumSet<Permission> permissions = EnumSet.copyOf(base);
        permissions.addAll(Set.of(more));
        return permissions;
    }
}
