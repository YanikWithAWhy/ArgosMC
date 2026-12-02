package dev.argos.core.cases;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.appeals.AppealService;
import dev.argos.core.connections.RequestException;
import dev.argos.core.punishments.PunishmentService;
import dev.argos.core.punishments.PunishmentSource;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.RankRule;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.RoleRules;
import dev.argos.core.staff.RoleService;
import dev.argos.core.staff.TestRoles;
import dev.argos.protocol.rpc.RevokeRequest;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The finer permissions and the rules a role weighs them by: what the starting roles keep, and each rule switched
 * once. Ranks are unique per role, so "the same rank" is two members of one role.
 */
class RoleRulesTest extends CoreIntegrationTest {

    private static final String WORK = "cases.view,cases.take,cases.hold,cases.decide,notes.write,evidence.add";

    @Autowired
    CaseService service;

    @Autowired
    CaseRepository cases;

    @Autowired
    PunishmentService punishments;

    @Autowired
    AppealService appeals;

    @Autowired
    RoleService roleService;

    @Test
    void theStartingRolesKeepWhatTheyCouldDo() {
        Role moderator = roles.findByName("Moderator").orElseThrow();
        for (Permission permission : List.of(Permission.CASES_TAKE, Permission.CASES_HOLD, Permission.CASES_DECIDE,
                Permission.NOTES_WRITE, Permission.EVIDENCE_ADD, Permission.BLACKBOX_WATCH, Permission.PLAYERS_MOMENT)) {
            assertTrue(moderator.has(permission), permission.key());
        }
        assertFalse(moderator.has(Permission.CASES_TAKE_OVER), "taking over came with cases.assign");
        assertFalse(moderator.has(Permission.CASES_CORRECT_OTHERS), "new, for nobody");
        Role senior = roles.findByName("Senior Moderator").orElseThrow();
        assertTrue(senior.has(Permission.CASES_TAKE_OVER) && senior.has(Permission.EVIDENCE_REMOVE_ANY));
        Role supporter = roles.findByName("Supporter").orElseThrow();
        assertTrue(supporter.has(Permission.BLACKBOX_WATCH) && supporter.has(Permission.PLAYERS_MOMENT));
        assertFalse(supporter.has(Permission.NOTES_WRITE));
        assertEquals(RoleRules.DEFAULTS, moderator.rules());
        assertEquals(0, jdbc.sql("SELECT count(*) FROM staff_roles WHERE 'cases.work' = ANY (permissions)")
                .query(Integer.class).single());
    }

    @Test
    void othersChangeAVerdictWithThePermissionAndTheRankTheRuleAsksFor() {
        int rank = uniqueRank();
        long role = role(rank, WORK + ",cases.correct_others", "{}");
        TestPlayer decider = member(role);
        TestPlayer peer = member(role);
        TestPlayer lower = member(role(rank - 1, WORK + ",cases.correct_others", "{\"correctOthers\":\"ANY\"}"));
        TestPlayer without = member(role(rank + 1, WORK, "{}"));
        long caseId = decided(decider);

        assertEquals("no_permission", code(() -> service.reopen(caseId, without.id())), "without the permission");
        assertEquals("no_permission", code(() -> service.reopen(caseId, peer.id())), "the same rank, by default");

        rules(role, "{\"correctOthers\":\"SAME_OR_HIGHER\"}");
        service.reopen(caseId, peer.id());
        assertTrue(cases.find(caseId).orElseThrow().open());

        long again = decided(decider);
        service.reopen(again, lower.id());
        assertTrue(cases.find(again).orElseThrow().open(), "a lower rank whose rule says any rank");
    }

    @Test
    void theCorrectionWindowIsTheRoles() {
        TestPlayer decider = member(role(uniqueRank(), WORK, "{\"correctionMinutes\":0}"));
        long caseId = decided(decider);

        RequestException closed = assertThrows(RequestException.class, () -> service.reopen(caseId, decider.id()));
        assertTrue(closed.getMessage().contains("once it is given"), closed.getMessage());
    }

    @Test
    void takingOverAndHandingOnFollowTheirRules() {
        int rank = uniqueRank();
        long role = role(rank, WORK + ",cases.take_over,cases.assign", "{\"takeOverFrom\":\"HIGHER\"}");
        TestPlayer first = member(role);
        TestPlayer second = member(role);
        TestPlayer senior = member(role(rank + 1, WORK, "{}"));
        long caseId = cases.openOrCreate(player("Tgt").id());
        service.assign(caseId, first.id(), first.id());

        assertEquals("no_permission", code(() -> service.assign(caseId, second.id(), second.id())), "same rank");
        rules(role, "{\"takeOverFrom\":\"ANY\"}");
        service.assign(caseId, second.id(), second.id());
        assertEquals(second.id(), cases.find(caseId).orElseThrow().assignee());

        assertEquals("no_permission", code(() -> service.assign(caseId, second.id(), senior.id())),
                "to a higher rank, by default");
        rules(role, "{\"handTo\":\"ANY\"}");
        service.assign(caseId, second.id(), senior.id());
        assertEquals(senior.id(), cases.find(caseId).orElseThrow().assignee());
    }

    @Test
    void aRoleMayDecideACaseNobodyHas() {
        TestPlayer decider = member(role(uniqueRank(), WORK, "{\"decideUnassigned\":true}"));
        TestPlayer other = member(role(uniqueRank(), WORK, "{}"));
        long caseId = cases.openOrCreate(player("Tgt").id());

        assertEquals("no_permission", code(() -> service.decide(caseId, other.id(), Resolution.UNCLEAR, List.of(),
                false, "nothing found")), "take it first, by default");
        service.decide(caseId, decider.id(), Resolution.UNCLEAR, List.of(), false, "nothing found");

        var decided = cases.find(caseId).orElseThrow();
        assertFalse(decided.open());
        assertEquals(decider.id(), decided.decidedBy());
    }

    @Test
    void revokingFollowsTheRankRule() {
        long role = role(uniqueRank(), WORK + ",punish.revoke", "{}");
        TestPlayer issuer = member(role);
        TestPlayer peer = member(role);
        long punishment = muted(issuer);

        assertEquals("no_permission", code(() -> punishments.revoke(new RevokeRequest(peer.id(), punishment,
                "too harsh"))), "the same rank, by default");
        rules(role, "{\"revoke\":\"SAME_OR_HIGHER\"}");
        punishments.revoke(new RevokeRequest(peer.id(), punishment, "too harsh"));
    }

    @Test
    void staffOfTheSameRankArePunishedWhereTheRuleAllows() {
        long role = role(uniqueRank(), "cases.view,punish.security_ban", "{}");
        TestPlayer one = member(role);
        TestPlayer other = member(role);

        assertEquals("target_protected", code(() -> punishments.securityBan(one.id(), other.id(), "sold the account",
                PunishmentSource.CONSOLE)));
        rules(role, "{\"punishStaff\":\"SAME_OR_HIGHER\"}");
        punishments.securityBan(one.id(), other.id(), "sold the account", PunishmentSource.CONSOLE);
    }

    @Test
    void aRoleCanBeSetToPunishNoStaffAtAll() {
        int rank = uniqueRank();
        long role = role(rank, "cases.view,punish.security_ban", "{\"punishStaff\":\"NONE\"}");
        TestPlayer senior = member(role);
        TestPlayer junior = member(role(rank - 1, "cases.view", "{}"));

        RequestException refused = assertThrows(RequestException.class, () -> punishments.securityBan(senior.id(),
                junior.id(), "sold the account", PunishmentSource.CONSOLE));
        assertEquals("target_protected", refused.code(), "not even a lower rank");
        assertTrue(refused.getMessage().contains("punishes no staff"), refused.getMessage());
        punishments.securityBan(senior.id(), player("Plr").id(), "sold the account", PunishmentSource.CONSOLE);
        assertEquals(RankRule.NONE, roles.find(role).orElseThrow().rules().punishStaff());
        assertEquals("invalid_request", code(() -> RoleRules.DEFAULTS.with(new RoleRules.Changes(null, null, "NONE",
                null, null, null, null, null, null, null))), "only staff punishment offers it");
    }

    @Test
    void aNewRolesPermanentBansNeedASecondApprovalUnlessSaidOtherwise() {
        Role created = roleService.create(staffMember(TestRoles.MANAGER).id(), "Fresh " + uniqueRank(),
                List.of("cases.view", "punish.permanent"), null, null);
        assertTrue(created.secondApproval());
    }

    @Test
    void aRoleMayWantHigherRanksToApproveItsPermanentBans() {
        int rank = uniqueRank();
        long role = role(rank, WORK + ",punish.permanent", "{\"approvedBy\":\"HIGHER\"}");
        jdbc.sql("UPDATE staff_roles SET second_approval = TRUE WHERE id = ?").param(role).update();
        TestPlayer decider = member(role);
        TestPlayer peer = member(role);
        TestPlayer senior = member(role(rank + 1, WORK + ",punish.permanent", "{}"));
        long caseId = cases.openOrCreate(player("Alt").id());
        service.assign(caseId, decider.id(), decider.id());
        assertTrue(service.decide(caseId, decider.id(), Resolution.JUSTIFIED, List.of("ban_evasion"), false, "alt")
                .awaitingApproval());

        assertEquals("no_permission", code(() -> service.assign(caseId, peer.id(), peer.id())),
                "the same rank is not enough to take it for the review");
        assertEquals("no_permission", code(() -> service.approve(caseId, peer.id())), "the same rank is not enough");
        service.assign(caseId, senior.id(), senior.id());
        assertFalse(service.approve(caseId, senior.id()).awaitingApproval());
    }

    @Test
    void appealsAgainstOnesOwnPunishmentGoToSomeoneElseWhereTheRuleSaysSo() {
        long role = role(uniqueRank(), WORK + ",appeals.decide", "{\"answerOwnAppeals\":false}");
        TestPlayer issuer = member(role);
        long punishment = muted(issuer);
        UUID player = jdbc.sql("SELECT target_uuid FROM punishments WHERE id = ?").param(punishment)
                .query(UUID.class).single();
        long appeal = jdbc.sql("""
                INSERT INTO appeals (punishment_id, player_uuid, source, text) VALUES (?, ?, 'WEB', 'it was a joke')
                RETURNING id
                """).params(punishment, player).query(Long.class).single();

        assertEquals("no_permission", code(() -> appeals.decide(appeal, issuer.id(), issuer.name(), false,
                "No.", null)));
        rules(role, "{\"answerOwnAppeals\":true}");
        appeals.decide(appeal, issuer.id(), issuer.name(), false, "No.", null);
    }

    @Test
    void rulesAreSavedWithTheRoleAndOnlyOfferedValuesAreTaken() {
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        Role created = roleService.create(manager.id(), "Rules " + UUID.randomUUID().toString().substring(0, 6),
                List.of("cases.view", "cases.correct_others"), null, false,
                new RoleRules.Changes(15, "ANY", null, null, null, null, null, null, null, null));

        assertEquals(15, created.rules().correctionMinutes());
        assertEquals(RankRule.ANY, created.rules().correctOthers());
        assertEquals(RoleRules.DEFAULTS.revoke(), created.rules().revoke(), "untouched rules keep their default");
        assertEquals(1, jdbc.sql("""
                SELECT count(*) FROM audit_log WHERE action = 'role_created' AND details->'rules'->>'correctOthers' = 'ANY'
                """).query(Integer.class).single());
        assertEquals("invalid_request", code(() -> RoleRules.DEFAULTS.with(new RoleRules.Changes(61, null, null, null,
                null, null, null, null, null, null))));
        assertEquals("invalid_request", code(() -> RoleRules.DEFAULTS.with(new RoleRules.Changes(null, null, "ANY",
                null, null, null, null, null, null, null))), "revoking regardless of rank is not offered");
        assertEquals("invalid_request", code(() -> RoleRules.DEFAULTS.with(new RoleRules.Changes(null, "SIDEWAYS",
                null, null, null, null, null, null, null, null))));
    }

    /** A case the member took and closed as unclear, which issues nothing. */
    private long decided(TestPlayer decider) {
        long caseId = cases.openOrCreate(player("Tgt").id());
        service.assign(caseId, decider.id(), decider.id());
        service.decide(caseId, decider.id(), Resolution.UNCLEAR, List.of(), false, "nothing found");
        return caseId;
    }

    /** A mute the member issued as a verdict for spam. */
    private long muted(TestPlayer issuer) {
        long caseId = cases.openOrCreate(player("Spm").id());
        service.assign(caseId, issuer.id(), issuer.id());
        return service.decide(caseId, issuer.id(), Resolution.JUSTIFIED, List.of("spam"), false, "spam")
                .issued().getFirst().id();
    }

    private long role(int rank, String permissions, String rules) {
        return jdbc.sql("""
                INSERT INTO staff_roles (name, rank, permissions, rules) VALUES (?, ?, ?::text[], ?::jsonb) RETURNING id
                """)
                .params("Test " + UUID.randomUUID().toString().substring(0, 8), rank, "{" + permissions + "}", rules)
                .query(Long.class)
                .single();
    }

    private void rules(long role, String rules) {
        jdbc.sql("UPDATE staff_roles SET rules = ?::jsonb WHERE id = ?").params(rules, role).update();
    }

    private TestPlayer member(long role) {
        TestPlayer player = player("Stf");
        staff.assign(player.id(), roles.find(role).orElseThrow());
        return player;
    }

    /** Below every real role, and far from other tests, so every test has its own ladder. */
    private static int uniqueRank() {
        return -2_000_000 - ThreadLocalRandom.current().nextInt(100_000) * 10;
    }

    private static String code(Runnable action) {
        RequestException failure = assertThrows(RequestException.class, action::run);
        return failure.code();
    }
}
