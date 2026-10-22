package dev.argos.core.cases;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.common.CoreClient;
import dev.argos.common.PunishmentCache;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.RecordingLogger;
import dev.argos.core.cases.CaseService.Correction;
import dev.argos.core.cases.CaseService.Verdict;
import dev.argos.core.connections.RequestException;
import dev.argos.core.punishments.PunishmentService;
import dev.argos.core.punishments.PunishmentSource;
import dev.argos.core.staff.TestRoles;
import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.PunishmentInfo;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Cases end with a verdict in the Console, which punishes, replaces a security ban, and can be corrected. */
class CaseWorkflowTest extends CoreIntegrationTest {

    @Autowired
    CaseService service;

    @Autowired
    CaseRepository cases;

    @Autowired
    PunishmentService punishments;

    @Test
    void justifiedVerdictPunishesFromTheConsoleAndReplacesTheSecurityBan() throws Exception {
        TestPlayer senior = staffMember(TestRoles.SENIOR_MODERATOR);
        TestPlayer target = player("Cas");
        CoreClient gateway = client(GATEWAY_TOKEN, ServerRole.GATEWAY, new RecordingLogger());
        PunishmentCache cache = new PunishmentCache(null, new RecordingLogger());
        cache.bind(gateway);
        gateway.start();
        awaitUntil(gateway::isConnected);
        PunishmentInfo securityBan = punishments.securityBan(senior.id(), target.id(), "selling accounts",
                PunishmentSource.CONSOLE);
        long caseId = securityBan.caseId();
        service.assign(caseId, senior.id(), senior.id());

        Verdict verdict = service.decide(caseId, senior.id(), Resolution.JUSTIFIED, List.of("hacking"), false,
                "Killaura on the replay");

        assertEquals(PunishmentType.BAN, verdict.issued().getFirst().type());
        assertEquals(List.of(securityBan.id()), verdict.lifted().stream().map(PunishmentInfo::id).toList());
        assertEquals("CONSOLE", jdbc.sql("SELECT source FROM punishments WHERE id = ?")
                .param(verdict.issued().getFirst().id()).query(String.class).single());
        assertEquals(CaseStatus.CLOSED, cases.find(caseId).orElseThrow().status());
        // The Gateway learns about the ban only once the verdict is committed.
        awaitUntil(() -> cache.loginBlock(target.id(), null, System.currentTimeMillis())
                .filter(p -> p.type() == PunishmentType.BAN).isPresent());
    }

    @Test
    void unjustifiedVerdictLiftsTheSecurityBanWithoutPunishing() {
        TestPlayer senior = staffMember(TestRoles.SENIOR_MODERATOR);
        TestPlayer target = player("Cas");
        PunishmentInfo securityBan = punishments.securityBan(senior.id(), target.id(), "looked odd",
                PunishmentSource.CONSOLE);

        service.assign(securityBan.caseId(), senior.id(), senior.id());
        Verdict verdict = service.decide(securityBan.caseId(), senior.id(), Resolution.UNJUSTIFIED, List.of(), false,
                "Replay shows a clean player");

        assertTrue(verdict.issued().isEmpty());
        assertEquals(1, verdict.lifted().size());
        assertEquals(0, jdbc.sql("""
                SELECT count(*) FROM punishments WHERE target_uuid = ? AND revoked_at IS NULL
                """).param(target.id()).query(Integer.class).single());
    }

    @Test
    void moderatorsCannotDecideCasesWithASecurityBan() {
        TestPlayer senior = staffMember(TestRoles.SENIOR_MODERATOR);
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        TestPlayer target = player("Cas");
        long caseId = punishments.securityBan(senior.id(), target.id(), "suspicious", PunishmentSource.CONSOLE).caseId();
        service.assign(caseId, moderator.id(), moderator.id());

        RequestException e = assertThrows(RequestException.class, () -> service.decide(caseId, moderator.id(),
                Resolution.UNCLEAR, List.of(), false, "not sure"));
        assertEquals(ErrorCodes.NO_PERMISSION, e.code());
    }

    @Test
    void verdictNeedsReasonsAndJustification() {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        TestPlayer target = player("Cas");
        long caseId = cases.openOrCreate(target.id());
        service.assign(caseId, moderator.id(), moderator.id());

        assertEquals(ErrorCodes.INVALID_REQUEST, assertThrows(RequestException.class, () -> service.decide(caseId,
                moderator.id(), Resolution.JUSTIFIED, List.of(), false, "spam")).code());
        assertEquals(ErrorCodes.INVALID_REQUEST, assertThrows(RequestException.class, () -> service.decide(caseId,
                moderator.id(), Resolution.JUSTIFIED, List.of("spam"), false, " ")).code());
        assertEquals(ErrorCodes.INVALID_REQUEST, assertThrows(RequestException.class, () -> service.decide(caseId,
                moderator.id(), Resolution.UNJUSTIFIED, List.of("spam"), false, "clean")).code());
        assertTrue(cases.find(caseId).orElseThrow().open(), "a refused verdict leaves the case open");
    }

    @Test
    void deciderCorrectsTheVerdictWithinFiveMinutes() {
        TestPlayer senior = staffMember(TestRoles.SENIOR_MODERATOR);
        TestPlayer other = staffMember(TestRoles.SENIOR_MODERATOR);
        TestPlayer target = player("Cas");
        PunishmentInfo securityBan = punishments.securityBan(senior.id(), target.id(), "suspicious",
                PunishmentSource.CONSOLE);
        long caseId = securityBan.caseId();
        service.assign(caseId, senior.id(), senior.id());
        Verdict verdict = service.decide(caseId, senior.id(), Resolution.JUSTIFIED, List.of("spam"), false,
                "picked the wrong reason");

        assertEquals(ErrorCodes.NO_PERMISSION, assertThrows(RequestException.class,
                () -> service.reopen(caseId, other.id())).code());
        Correction correction = service.reopen(caseId, senior.id());

        assertEquals(verdict.issued().getFirst().id(), correction.revoked().getFirst().id());
        assertEquals(securityBan.id(), correction.restored().getFirst().id());
        CaseRepository.StoredCase reopened = cases.find(caseId).orElseThrow();
        assertEquals(CaseStatus.IN_PROGRESS, reopened.status());
        assertNull(reopened.resolution());

        // The corrected verdict escalates as if the wrong one never happened.
        Verdict corrected = service.decide(caseId, senior.id(), Resolution.JUSTIFIED, List.of("hacking"), false,
                "Killaura after all");
        assertEquals(PunishmentType.BAN, corrected.issued().getFirst().type());
        assertEquals(1, corrected.lifted().size());
    }

    @Test
    void reopeningTakesInACaseOpenedInTheMeantime() {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        TestPlayer target = player("Cas");
        long caseId = cases.openOrCreate(target.id());
        service.assign(caseId, moderator.id(), moderator.id());
        service.decide(caseId, moderator.id(), Resolution.UNCLEAR, List.of(), false, "no evidence");
        long newer = cases.openOrCreate(target.id());

        service.reopen(caseId, moderator.id());

        assertEquals(caseId, cases.openCaseOf(target.id()).orElseThrow());
        assertTrue(cases.find(newer).isEmpty());
    }

    @Test
    void moderatorsTakeCasesSeniorModeratorsHandThemOut() {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        TestPlayer other = staffMember(TestRoles.MODERATOR);
        TestPlayer senior = staffMember(TestRoles.SENIOR_MODERATOR);
        TestPlayer target = player("Cas");
        long caseId = cases.openOrCreate(target.id());

        service.assign(caseId, moderator.id(), moderator.id());
        assertEquals(CaseStatus.IN_PROGRESS, cases.find(caseId).orElseThrow().status());
        assertEquals(ErrorCodes.NO_PERMISSION, assertThrows(RequestException.class,
                () -> service.assign(caseId, moderator.id(), other.id())).code());
        service.assign(caseId, senior.id(), other.id());

        assertEquals(other.id(), cases.find(caseId).orElseThrow().assignee());
    }

    @Test
    void onlyWhoeverTookTheCaseDecidesIt() {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        TestPlayer other = staffMember(TestRoles.MODERATOR);
        TestPlayer target = player("Cas");
        long caseId = cases.openOrCreate(target.id());

        assertEquals(ErrorCodes.NO_PERMISSION, assertThrows(RequestException.class, () -> service.decide(caseId,
                moderator.id(), Resolution.UNCLEAR, List.of(), false, "not mine yet")).code());
        service.assign(caseId, other.id(), other.id());
        assertEquals(ErrorCodes.NO_PERMISSION, assertThrows(RequestException.class, () -> service.decide(caseId,
                moderator.id(), Resolution.UNCLEAR, List.of(), false, "someone else's")).code());

        service.decide(caseId, other.id(), Resolution.UNCLEAR, List.of(), false, "no evidence");
    }

    @Test
    void waitingNeedsAReasonAndEndsByItself() {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        TestPlayer target = player("Cas");
        long caseId = cases.openOrCreate(target.id());

        assertEquals(ErrorCodes.INVALID_REQUEST, assertThrows(RequestException.class, () -> service.putOnHold(caseId,
                moderator.id(), " ", Instant.now().plus(Duration.ofDays(1)))).code());
        assertEquals(ErrorCodes.INVALID_REQUEST, assertThrows(RequestException.class, () -> service.putOnHold(caseId,
                moderator.id(), "a recording", Instant.now().plus(Duration.ofDays(30)))).code());
        service.putOnHold(caseId, moderator.id(), "a recording from CreeperQueen", Instant.now().plus(Duration.ofHours(2)));
        assertEquals(CaseStatus.WAITING, cases.find(caseId).orElseThrow().status());

        jdbc.sql("UPDATE cases SET waiting_until = now() - interval '1 minute' WHERE id = ?").param(caseId).update();
        service.resumeExpiredWaits();

        assertEquals(CaseStatus.IN_PROGRESS, cases.find(caseId).orElseThrow().status());
        assertTrue(jdbc.sql("SELECT waiting_for FROM cases WHERE id = ?").param(caseId).query(String.class).optional()
                .isEmpty());
    }
}
