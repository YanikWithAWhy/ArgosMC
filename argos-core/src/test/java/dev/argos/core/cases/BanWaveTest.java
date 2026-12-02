package dev.argos.core.cases;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.cases.BanWaveSettings.Settings;
import dev.argos.core.cases.CaseService.Verdict;
import dev.argos.core.connections.RequestException;
import dev.argos.core.punishments.PunishmentService;
import dev.argos.core.punishments.PunishmentSource;
import dev.argos.protocol.PunishmentType;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Ban waves: verdicts for reasons marked for them wait while waves are on, and a wave carries them out together.
 * Every test uses reasons of its own, so other tests never meet a waiting verdict, and switches waves off after.
 */
class BanWaveTest extends CoreIntegrationTest {

    private static final String DECIDE = "cases.view,cases.take,cases.decide";

    @Autowired
    CaseService service;

    @Autowired
    CaseRepository cases;

    @Autowired
    WaveVerdicts waves;

    @Autowired
    BanWaveSettings settings;

    @Autowired
    BanWaves banWaves;

    @Autowired
    PunishmentService punishmentService;

    private final List<String> reasons = new ArrayList<>();

    @AfterEach
    void switchOff() {
        settings.save(Settings.defaults(), null);
        jdbc.sql("DELETE FROM wave_verdicts").update();
        reasons.forEach(code -> jdbc.sql("DELETE FROM punishment_reasons WHERE code = ?").param(code).update());
    }

    @Test
    void aMarkedReasonWaitsForTheWaveAndTheWaveCarriesItOut() {
        switchOn();
        String reason = reason("P7D", true);
        TestPlayer decider = member(uniqueRank(), DECIDE);
        TestPlayer target = player("Wav");
        long caseId = takenBy(decider, target);

        Verdict waiting = service.decide(caseId, decider.id(), Resolution.JUSTIFIED, List.of(reason), false, "aimbot");

        assertTrue(waiting.awaitingWave());
        assertTrue(waiting.issued().isEmpty(), "nothing is issued yet");
        assertTrue(cases.find(caseId).orElseThrow().open());
        assertEquals(0, punishmentsOf(target.id()));
        assertTrue(waves.find(caseId).isPresent());
        assertEquals(1, auditCount("verdict_queued_for_wave", decider.id()));
        assertEquals("invalid_request", code(() -> service.decide(caseId, decider.id(), Resolution.UNCLEAR,
                List.of(), false, "changed my mind")), "withdraw first");

        BanWaves.Result result = banWaves.run(null, "schedule");

        assertTrue(result.cases().contains(caseId));
        assertFalse(cases.find(caseId).orElseThrow().open());
        assertTrue(waves.find(caseId).isEmpty());
        assertEquals(1, punishmentsOf(target.id()));
        assertEquals(decider.id(), jdbc.sql("SELECT issued_by FROM punishments WHERE target_uuid = ?")
                .param(target.id()).query(UUID.class).single(), "issued as the decider gave it");
        assertTrue(jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'ban_wave'").query(Integer.class)
                .single() > 0);
    }

    @Test
    void otherReasonsAndSwitchedOffWavesPunishAtOnce() {
        String marked = reason("P7D", true);
        String plain = reason("P7D", false);
        TestPlayer decider = member(uniqueRank(), DECIDE);

        switchOn();
        Verdict other = service.decide(takenBy(decider, player("Wav")), decider.id(), Resolution.JUSTIFIED,
                List.of(plain), false, "not marked");
        assertFalse(other.awaitingWave());
        assertEquals(PunishmentType.BAN, other.issued().getFirst().type());

        settings.save(Settings.defaults(), null);
        Verdict off = service.decide(takenBy(decider, player("Wav")), decider.id(), Resolution.JUSTIFIED,
                List.of(marked), false, "waves are off");
        assertFalse(off.awaitingWave());
        assertEquals(1, off.issued().size());
    }

    @Test
    void aPlayerLockedByASecurityBanIsPunishedAtOnce() {
        switchOn();
        String reason = reason("P7D", true);
        TestPlayer decider = member(uniqueRank(),
                DECIDE + ",cases.decide_security_ban,punish.security_ban");
        TestPlayer target = player("Wav");
        punishmentService.securityBan(decider.id(), target.id(), "obvious fly hack", PunishmentSource.CONSOLE);
        long caseId = cases.openCaseOf(target.id()).orElseThrow();
        service.assign(caseId, decider.id(), decider.id());

        Verdict verdict = service.decide(caseId, decider.id(), Resolution.JUSTIFIED, List.of(reason), false, "fly");

        assertFalse(verdict.awaitingWave(), "the account is locked already; there is nothing to keep quiet");
        assertEquals(1, verdict.issued().size());
        assertEquals(1, verdict.lifted().size(), "the security ban gives way to the verdict");
    }

    @Test
    void punishingAtOnceNeedsItsPermission() {
        switchOn();
        String reason = reason("P7D", true);
        TestPlayer without = member(uniqueRank(), DECIDE);
        TestPlayer with = member(uniqueRank(), DECIDE + ",waves.skip");

        long first = takenBy(without, player("Wav"));
        assertEquals("no_permission", code(() -> service.decide(first, without.id(), Resolution.JUSTIFIED,
                List.of(reason), false, "rage hacker", true)));
        assertTrue(cases.find(first).orElseThrow().open());

        Verdict atOnce = service.decide(takenBy(with, player("Wav")), with.id(), Resolution.JUSTIFIED,
                List.of(reason), false, "rage hacker", true);
        assertFalse(atOnce.awaitingWave());
        assertEquals(1, atOnce.issued().size());
    }

    @Test
    void aWrongVerdictIsRefusedRightAwayNotAtTheWave() {
        switchOn();
        String permanent = reason("permanent", true);
        TestPlayer decider = member(uniqueRank(), DECIDE);
        long caseId = takenBy(decider, player("Wav"));

        assertEquals("no_permission", code(() -> service.decide(caseId, decider.id(), Resolution.JUSTIFIED,
                List.of(permanent), false, "aimbot")), "banning permanently needs its permission, now as later");
        assertTrue(waves.find(caseId).isEmpty());
    }

    @Test
    void aVerdictThatCannotBeCarriedOutStaysWaitingAndTheRestGoAhead() {
        switchOn();
        String reason = reason("P7D", true);
        TestPlayer leaving = member(uniqueRank(), DECIDE);
        TestPlayer staying = member(uniqueRank(), DECIDE);
        long stuck = takenBy(leaving, player("Wav"));
        long fine = takenBy(staying, player("Wav"));
        service.decide(stuck, leaving.id(), Resolution.JUSTIFIED, List.of(reason), false, "aimbot");
        service.decide(fine, staying.id(), Resolution.JUSTIFIED, List.of(reason), false, "reach");
        // Left the team: no active role any more.
        jdbc.sql("UPDATE staff SET status = 'LOCKED' WHERE uuid = ?").param(leaving.id()).update();

        BanWaves.Result result = banWaves.run(null, "schedule");

        assertTrue(result.cases().contains(fine));
        assertFalse(cases.find(fine).orElseThrow().open());
        WaveVerdicts.Queued left = waves.find(stuck).orElseThrow();
        assertNotNull(left.failure());
        assertTrue(left.failure().contains("no staff role"), left.failure());
        assertTrue(cases.find(stuck).orElseThrow().open());
    }

    @Test
    void withdrawingAndDroppingLeaveTheCaseOpen() {
        switchOn();
        String reason = reason("P7D", true);
        int rank = uniqueRank();
        TestPlayer decider = member(rank, DECIDE);
        TestPlayer colleague = member(rank - 10, DECIDE);
        TestPlayer manager = member(rank + 10, "cases.view,waves.manage");
        long caseId = takenBy(decider, player("Wav"));
        service.decide(caseId, decider.id(), Resolution.JUSTIFIED, List.of(reason), false, "aimbot");

        assertEquals("no_permission", code(() -> service.withdrawFromWave(caseId, colleague.id())), "only the decider");
        service.withdrawFromWave(caseId, decider.id());
        assertTrue(waves.find(caseId).isEmpty());
        assertTrue(cases.find(caseId).orElseThrow().open());

        service.decide(caseId, decider.id(), Resolution.JUSTIFIED, List.of(reason), false, "aimbot, again");
        assertEquals("no_permission", code(() -> service.dropFromWave(caseId, colleague.id())));
        service.dropFromWave(caseId, manager.id());
        assertTrue(waves.find(caseId).isEmpty());
        assertTrue(cases.find(caseId).orElseThrow().open());
    }

    @Test
    void anApprovedPermanentBanWaitsForTheWaveNext() {
        switchOn();
        String permanent = reason("permanent", true);
        int rank = uniqueRank();
        TestPlayer decider = member(rank, DECIDE + ",punish.permanent");
        jdbc.sql("UPDATE staff_roles SET second_approval = true WHERE id = ?")
                .param(staff.roleOf(decider.id()).orElseThrow().id()).update();
        TestPlayer approver = member(rank + 10, DECIDE + ",punish.permanent");
        long caseId = takenBy(decider, player("Wav"));

        assertTrue(service.decide(caseId, decider.id(), Resolution.JUSTIFIED, List.of(permanent), false, "aimbot")
                .awaitingApproval());
        service.assign(caseId, approver.id(), approver.id());
        Verdict approved = service.approve(caseId, approver.id());

        assertTrue(approved.awaitingWave());
        assertTrue(waves.find(caseId).isPresent());
        CaseRepository.StoredCase stored = cases.find(caseId).orElseThrow();
        assertTrue(stored.open());
        assertEquals(decider.id(), stored.assignee(), "it waits for the wave as the decider's verdict");
        assertEquals(CaseStatus.IN_PROGRESS, stored.status());
    }

    @Test
    void switchingWavesOffCarriesOutWhatWaits() {
        switchOn();
        String reason = reason("P7D", true);
        TestPlayer decider = member(uniqueRank(), DECIDE);
        TestPlayer manager = member(uniqueRank(), "cases.view,waves.manage");
        TestPlayer target = player("Wav");
        long caseId = takenBy(decider, target);
        service.decide(caseId, decider.id(), Resolution.JUSTIFIED, List.of(reason), false, "aimbot");

        Settings off = banWaves.update(manager.id(), new BanWaves.Change(false, null, null, null, null));

        assertFalse(off.enabled());
        assertFalse(cases.find(caseId).orElseThrow().open());
        assertEquals(1, punishmentsOf(target.id()));
        assertEquals("no_permission", code(() -> banWaves.update(decider.id(),
                new BanWaves.Change(true, null, null, null, null))));
    }

    @Test
    void theSettingsAreCheckedAndSwitchingOnRollsTheNextWave() {
        TestPlayer manager = member(uniqueRank(), "cases.view,waves.manage");

        assertEquals("invalid_request", code(() -> banWaves.update(manager.id(),
                new BanWaves.Change(true, List.of(), "18:00", "23:00", "Europe/Berlin"))), "a day at least");
        assertEquals("invalid_request", code(() -> banWaves.update(manager.id(),
                new BanWaves.Change(true, List.of("FRIDAY"), "23:00", "18:00", "Europe/Berlin"))), "end after start");
        assertEquals("invalid_request", code(() -> banWaves.update(manager.id(),
                new BanWaves.Change(true, List.of("FRIDAY"), "18:00", "23:00", "Mars/Olympus"))), "a real zone");

        Settings on = banWaves.update(manager.id(),
                new BanWaves.Change(true, List.of("friday"), "18:00", "23:00", "Europe/Berlin"));

        assertTrue(on.enabled());
        assertNotNull(on.nextAt());
        ZonedDateTime next = on.nextAt().atZone(ZoneId.of("Europe/Berlin"));
        assertEquals(DayOfWeek.FRIDAY, next.getDayOfWeek());
        assertFalse(next.toLocalTime().isBefore(LocalTime.of(18, 0)));
        assertTrue(next.toLocalTime().isBefore(LocalTime.of(23, 0)));
        assertEquals(1, auditCount("ban_waves_changed", manager.id()));
    }

    @Test
    void theNextWaveFallsOnAChosenDayWithinTheWindow() {
        ZoneId zone = ZoneId.of("Europe/Berlin");
        Settings waves = new Settings(true, EnumSet.of(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY), LocalTime.of(18, 0),
                LocalTime.of(23, 0), zone, null);
        Random random = new Random(42);
        Instant start = Instant.parse("2026-01-05T00:00:00Z");
        for (int i = 0; i < 500; i++) {
            Instant after = start.plus(Duration.ofMinutes(random.nextInt(60 * 24 * 365)));
            ZonedDateTime next = BanWaveSettings.nextWave(waves, after, random).orElseThrow().atZone(zone);
            assertTrue(next.toInstant().isAfter(after), after + " -> " + next);
            assertTrue(waves.days().contains(next.getDayOfWeek()), next.toString());
            assertFalse(next.toLocalTime().isBefore(LocalTime.of(18, 0)), next.toString());
            assertTrue(next.toLocalTime().isBefore(LocalTime.of(23, 0)), next.toString());
            assertTrue(Duration.between(after, next.toInstant()).toDays() < 7, "within a week");
        }
        // Tuesday 20:00: what is left of today's window; Tuesday 23:30: Friday.
        Instant tuesdayEvening = ZonedDateTime.of(2026, 1, 6, 20, 0, 0, 0, zone).toInstant();
        ZonedDateTime today = BanWaveSettings.nextWave(waves, tuesdayEvening, random).orElseThrow().atZone(zone);
        assertEquals(DayOfWeek.TUESDAY, today.getDayOfWeek());
        assertTrue(today.toLocalTime().isAfter(LocalTime.of(20, 0)));
        Instant tuesdayNight = ZonedDateTime.of(2026, 1, 6, 23, 30, 0, 0, zone).toInstant();
        assertEquals(DayOfWeek.FRIDAY, BanWaveSettings.nextWave(waves, tuesdayNight, random).orElseThrow()
                .atZone(zone).getDayOfWeek());
    }

    /** Waves on, with the next one a week away, so the schedule never runs one in the middle of a test. */
    private void switchOn() {
        settings.save(new Settings(true, EnumSet.allOf(DayOfWeek.class), LocalTime.of(0, 0), LocalTime.of(23, 59),
                ZoneId.of("UTC"), Instant.now().plus(Duration.ofDays(7))), null);
    }

    /** A reason of this test's own, one level of the given length. */
    private String reason(String duration, boolean banWave) {
        String code = "wave_" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.sql("""
                INSERT INTO punishment_reasons (code, name, levels, ban_wave)
                VALUES (?, 'Wave test', ?::jsonb, ?)
                """)
                .params(code, "[{\"kind\":\"BAN\",\"duration\":\"" + duration + "\"}]", banWave)
                .update();
        reasons.add(code);
        return code;
    }

    private TestPlayer member(int rank, String permissions) {
        long id = jdbc.sql("""
                INSERT INTO staff_roles (name, rank, permissions) VALUES (?, ?, ?::text[]) RETURNING id
                """)
                .params("Test " + UUID.randomUUID().toString().substring(0, 8), rank, "{" + permissions + "}")
                .query(Long.class)
                .single();
        TestPlayer player = player("Stf");
        staff.assign(player.id(), roles.find(id).orElseThrow());
        return player;
    }

    private long takenBy(TestPlayer decider, TestPlayer target) {
        long caseId = cases.openOrCreate(target.id());
        service.assign(caseId, decider.id(), decider.id());
        return caseId;
    }

    /** Below every real role and far from other tests, so every test has its own ladder. */
    private static int uniqueRank() {
        return -20_000_000 - ThreadLocalRandom.current().nextInt(100_000) * 100;
    }

    private int punishmentsOf(UUID target) {
        return jdbc.sql("SELECT count(*) FROM punishments WHERE target_uuid = ?").param(target)
                .query(Integer.class).single();
    }

    private int auditCount(String action, UUID actor) {
        return jdbc.sql("SELECT count(*) FROM audit_log WHERE action = ? AND actor_uuid = ?").params(action, actor)
                .query(Integer.class).single();
    }

    private static String code(Runnable action) {
        return assertThrows(RequestException.class, action::run).code();
    }
}
