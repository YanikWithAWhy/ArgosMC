package dev.argos.core.cases;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.cases.CaseService.Verdict;
import dev.argos.core.connections.RequestException;
import dev.argos.core.staff.Role;
import dev.argos.protocol.PunishmentType;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Roles whose permanent bans need a second person: such a verdict waits until someone else approves it. */
class SecondApprovalTest extends CoreIntegrationTest {

    private static final String PERMISSIONS = "{cases.view,cases.take,cases.decide,punish.permanent}";

    @Autowired
    CaseService service;

    @Autowired
    CaseRepository cases;

    @Autowired
    VerdictApprovals approvals;

    @Test
    void aPermanentBanWaitsForSomeoneElseOfTheSameRankOrHigher() {
        int rank = uniqueRank();
        TestPlayer decider = member(rank, true);
        TestPlayer lower = member(rank - 1, false);
        TestPlayer approver = member(rank + 1, false);
        TestPlayer target = player("Alt");
        long caseId = cases.openOrCreate(target.id());
        service.assign(caseId, decider.id(), decider.id());

        Verdict waiting = service.decide(caseId, decider.id(), Resolution.JUSTIFIED, List.of("ban_evasion"), false,
                "Second account of a banned player");

        assertTrue(waiting.awaitingApproval());
        assertTrue(waiting.issued().isEmpty(), "nothing is issued yet");
        assertTrue(cases.find(caseId).orElseThrow().open());
        assertEquals(0, punishmentsOf(target.id()));
        assertEquals("invalid_request", code(() -> service.decide(caseId, decider.id(), Resolution.UNCLEAR,
                List.of(), false, "changed my mind")), "withdraw first");
        assertEquals("no_permission", code(() -> service.approve(caseId, decider.id())), "not the decider");
        assertEquals("no_permission", code(() -> service.approve(caseId, lower.id())), "not a lower rank");

        Verdict approved = service.approve(caseId, approver.id());

        assertFalse(approved.awaitingApproval());
        assertEquals(PunishmentType.BAN, approved.issued().getFirst().type());
        assertTrue(approved.issued().getFirst().endsAt() == null, "permanent");
        assertEquals(decider.id(), jdbc.sql("SELECT issued_by FROM punishments WHERE id = ?")
                .param(approved.issued().getFirst().id()).query(UUID.class).single(), "issued as the decider gave it");
        assertFalse(cases.find(caseId).orElseThrow().open());
        assertTrue(approvals.find(caseId).isEmpty());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'verdict_approved' AND actor_uuid = ?")
                .param(approver.id()).query(Integer.class).single());
    }

    @Test
    void aDeclinedOrWithdrawnVerdictLeavesTheCaseOpen() {
        int rank = uniqueRank();
        TestPlayer decider = member(rank, true);
        TestPlayer approver = member(rank + 1, false);
        TestPlayer target = player("Alt");
        long caseId = cases.openOrCreate(target.id());
        service.assign(caseId, decider.id(), decider.id());
        service.decide(caseId, decider.id(), Resolution.JUSTIFIED, List.of("ban_evasion"), false, "alt");

        assertEquals("invalid_request", code(() -> service.decline(caseId, approver.id(), " ")), "say why");
        service.decline(caseId, approver.id(), "The IP match is a shared school network");
        assertTrue(approvals.find(caseId).isEmpty());
        assertTrue(cases.find(caseId).orElseThrow().open());
        assertEquals(0, punishmentsOf(target.id()));

        service.decide(caseId, decider.id(), Resolution.JUSTIFIED, List.of("ban_evasion"), false, "alt, again");
        assertEquals("no_permission", code(() -> service.withdraw(caseId, approver.id())), "only the decider");
        service.withdraw(caseId, decider.id());
        assertTrue(approvals.find(caseId).isEmpty());

        Verdict mute = service.decide(caseId, decider.id(), Resolution.JUSTIFIED, List.of("spam"), false, "spam");
        assertFalse(mute.awaitingApproval(), "only permanent bans wait");
        assertEquals(PunishmentType.MUTE, mute.issued().getFirst().type());
    }

    @Test
    void handingTheCaseOnDropsTheWaitingVerdict() {
        int rank = uniqueRank();
        TestPlayer decider = member(rank, true);
        TestPlayer other = member(rank - 1, false);
        TestPlayer target = player("Alt");
        long caseId = cases.openOrCreate(target.id());
        service.assign(caseId, decider.id(), decider.id());
        service.decide(caseId, decider.id(), Resolution.JUSTIFIED, List.of("ban_evasion"), false, "alt");

        jdbc.sql("UPDATE staff_roles SET permissions = permissions || '{cases.assign}' WHERE id = ?")
                .param(roleOf(decider)).update();
        service.assign(caseId, decider.id(), other.id());

        assertTrue(approvals.find(caseId).isEmpty(), "the new assignee decides afresh");
    }

    /** A staff member with a role of their own at this rank. */
    private TestPlayer member(int rank, boolean secondApproval) {
        long id = jdbc.sql("""
                INSERT INTO staff_roles (name, rank, permissions, second_approval) VALUES (?, ?, ?::text[], ?)
                RETURNING id
                """)
                .params("Test " + UUID.randomUUID().toString().substring(0, 8), rank, PERMISSIONS, secondApproval)
                .query(Long.class)
                .single();
        TestPlayer player = player("Stf");
        Role role = roles.find(id).orElseThrow();
        assertEquals(secondApproval, role.secondApproval());
        staff.assign(player.id(), role);
        return player;
    }

    private long roleOf(TestPlayer player) {
        return staff.roleOf(player.id()).orElseThrow().id();
    }

    /** Ranks far from the starting roles and from each other test, so every test has its own ladder. */
    /** Below every real role, so tests that look for the highest role do not find these. */
    private static int uniqueRank() {
        return -1_000_000 - ThreadLocalRandom.current().nextInt(100_000) * 10;
    }

    private int punishmentsOf(UUID target) {
        return jdbc.sql("SELECT count(*) FROM punishments WHERE target_uuid = ?").param(target)
                .query(Integer.class).single();
    }

    private static String code(Runnable action) {
        RequestException failure = assertThrows(RequestException.class, action::run);
        return failure.code();
    }
}
