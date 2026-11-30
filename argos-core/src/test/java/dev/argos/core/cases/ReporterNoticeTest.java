package dev.argos.core.cases;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.RecordingLogger;
import dev.argos.core.cases.BanWaveSettings.Settings;
import dev.argos.core.players.PlayerNotices;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.PlayerNotice;
import dev.argos.protocol.rpc.Topics;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Players whose report led to a justified verdict hear so in game, unless the decider chose otherwise. */
class ReporterNoticeTest extends CoreIntegrationTest {

    private static final String DECIDE = "cases.view,cases.take,cases.decide";
    private static final String KEY = "notice.report-justified";

    @Autowired
    CaseService service;

    @Autowired
    CaseRepository cases;

    @Autowired
    BanWaveSettings waveSettings;

    @Autowired
    BanWaves banWaves;

    @Autowired
    PlayerNotices notices;

    private final List<String> reasons = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        waveSettings.save(Settings.defaults(), null);
        jdbc.sql("DELETE FROM wave_verdicts").update();
        reasons.forEach(code -> jdbc.sql("DELETE FROM punishment_reasons WHERE code = ?").param(code).update());
    }

    @Test
    void reportersHearAtTheirNextJoinButNotTheDecider() throws Exception {
        TestPlayer decider = member();
        TestPlayer target = player("Tgt");
        TestPlayer first = player("Rep");
        TestPlayer second = player("Rep");
        long caseId = reportedBy(target, first, second, decider);
        service.assign(caseId, decider.id(), decider.id());

        service.decide(caseId, decider.id(), Resolution.JUSTIFIED, List.of(reason(false)), false, "seen it");

        assertEquals(List.of(target.name()), keptArgs(first.id()));
        assertEquals(List.of(target.name()), keptArgs(second.id()));
        assertEquals(0, kept(decider.id()), "the decider knows already");
        assertEquals(2, verdictDetail(caseId, "reportersTold"));

        List<PlayerNotice> shown = new CopyOnWriteArrayList<>();
        CoreClient agent = client(AGENT_TOKEN, ServerRole.AGENT, new RecordingLogger());
        agent.onPush(Topics.PLAYER_NOTICE, json -> shown.add(Payloads.fromJson(json, PlayerNotice.class)));
        agent.start();
        awaitUntil(agent::isConnected);
        agent.send(Events.player(EventTypes.PLAYER_JOIN, first.id(), first.name(), null));

        awaitUntil(() -> !shown.isEmpty());
        PlayerNotice notice = shown.getFirst();
        assertEquals(first.id(), notice.player());
        assertEquals(KEY, notice.key());
        assertEquals(List.of(target.name()), notice.args());
        assertEquals(0, kept(first.id()), "shown once");
        assertEquals(1, kept(second.id()), "the other one waits for their own join");

        agent.send(Events.player(EventTypes.PLAYER_JOIN, first.id(), first.name(), null));
        agent.send(Events.player(EventTypes.PLAYER_JOIN, second.id(), second.name(), null));
        awaitUntil(() -> shown.size() >= 2);
        Thread.sleep(1500);
        assertEquals(2, shown.size(), "a second join shows nothing again");
        assertEquals(second.id(), shown.get(1).player());
    }

    @Test
    void aReporterWhoIsOnlineHearsAtOnce() throws Exception {
        List<PlayerNotice> shown = new CopyOnWriteArrayList<>();
        CoreClient agent = client(AGENT_TOKEN, ServerRole.AGENT, new RecordingLogger());
        agent.onPush(Topics.PLAYER_NOTICE, json -> shown.add(Payloads.fromJson(json, PlayerNotice.class)));
        agent.start();
        awaitUntil(agent::isConnected);
        TestPlayer decider = member();
        TestPlayer target = player("Tgt");
        TestPlayer reporter = onAgent(player("Rep"));
        long caseId = reportedBy(target, reporter);
        service.assign(caseId, decider.id(), decider.id());

        service.decide(caseId, decider.id(), Resolution.JUSTIFIED, List.of(reason(false)), false, "seen it");

        awaitUntil(() -> shown.stream().anyMatch(notice -> notice.player().equals(reporter.id())));
        assertEquals(0, kept(reporter.id()), "nothing is kept for later");
    }

    @Test
    void nobodyHearsWhenTheDeciderSaysNoOrTheCaseWasNotJustified() {
        TestPlayer decider = member();
        TestPlayer target = player("Tgt");
        TestPlayer reporter = player("Rep");
        long quiet = reportedBy(target, reporter);
        service.assign(quiet, decider.id(), decider.id());

        service.decide(quiet, decider.id(), Resolution.JUSTIFIED, List.of(reason(false)), false, "seen it", false,
                false);

        assertEquals(0, kept(reporter.id()));
        assertEquals(0, verdictDetail(quiet, "reportersTold"));

        TestPlayer other = player("Tgt");
        long unjustified = reportedBy(other, reporter);
        service.assign(unjustified, decider.id(), decider.id());
        service.decide(unjustified, decider.id(), Resolution.UNJUSTIFIED, List.of(), false, "nothing there");

        assertEquals(0, kept(reporter.id()));
    }

    @Test
    void correctingTheVerdictTakesBackWhatWasNotShownYet() {
        TestPlayer decider = member();
        TestPlayer target = player("Tgt");
        TestPlayer reporter = player("Rep");
        long caseId = reportedBy(target, reporter);
        service.assign(caseId, decider.id(), decider.id());
        service.decide(caseId, decider.id(), Resolution.JUSTIFIED, List.of(reason(false)), false, "seen it");
        assertEquals(1, kept(reporter.id()));

        service.reopen(caseId, decider.id());

        assertEquals(0, kept(reporter.id()));
    }

    @Test
    void aVerdictForTheBanWaveTellsOnlyOnceTheWaveCarriesItOutAndKeepsTheChoice() {
        waveSettings.save(new Settings(true, EnumSet.allOf(DayOfWeek.class), LocalTime.of(0, 0), LocalTime.of(23, 59),
                ZoneId.of("UTC"), Instant.now().plus(Duration.ofDays(7))), null);
        String reason = reason(true);
        TestPlayer decider = member();
        TestPlayer reporter = player("Rep");
        TestPlayer told = player("Tgt");
        TestPlayer untold = player("Tgt");
        long tell = reportedBy(told, reporter);
        long silent = reportedBy(untold, reporter);
        service.assign(tell, decider.id(), decider.id());
        service.assign(silent, decider.id(), decider.id());

        assertTrue(service.decide(tell, decider.id(), Resolution.JUSTIFIED, List.of(reason), false, "aimbot")
                .awaitingWave());
        assertTrue(service.decide(silent, decider.id(), Resolution.JUSTIFIED, List.of(reason), false, "aimbot", false,
                false).awaitingWave());
        assertEquals(0, kept(reporter.id()), "nothing before the wave, which would give it away");

        banWaves.run(null, "schedule");

        assertEquals(List.of(told.name()), keptArgs(reporter.id()));
    }

    @Test
    void noticesNobodySawInTimeAreDropped() {
        TestPlayer player = player("Old");
        jdbc.sql("""
                INSERT INTO player_notices (player_uuid, message_key, created_at) VALUES (?, ?, now() - interval '31 days')
                """)
                .params(player.id(), KEY)
                .update();

        notices.purge();

        assertEquals(0, kept(player.id()));
    }

    /** An open case for the target with a report from each reporter. */
    private long reportedBy(TestPlayer target, TestPlayer... reporters) {
        long caseId = cases.openOrCreate(target.id());
        for (TestPlayer reporter : reporters) {
            jdbc.sql("INSERT INTO reports (reporter_uuid, target_uuid, category, case_id) VALUES (?, ?, 'hacking', ?)")
                    .params(reporter.id(), target.id(), caseId)
                    .update();
        }
        return caseId;
    }

    private String reason(boolean banWave) {
        String code = "told_" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.sql("""
                INSERT INTO punishment_reasons (code, name, levels, ban_wave)
                VALUES (?, 'Notice test', '[{"kind":"BAN","duration":"P1D"}]'::jsonb, ?)
                """)
                .params(code, banWave)
                .update();
        reasons.add(code);
        return code;
    }

    /** A decider with a role of their own, below every real role. */
    private TestPlayer member() {
        int rank = -30_000_000 - ThreadLocalRandom.current().nextInt(100_000) * 100;
        long id = jdbc.sql("INSERT INTO staff_roles (name, rank, permissions) VALUES (?, ?, ?::text[]) RETURNING id")
                .params("Test " + UUID.randomUUID().toString().substring(0, 8), rank, "{" + DECIDE + "}")
                .query(Long.class)
                .single();
        TestPlayer player = player("Stf");
        staff.assign(player.id(), roles.find(id).orElseThrow());
        return player;
    }

    private int kept(UUID player) {
        return jdbc.sql("SELECT count(*) FROM player_notices WHERE player_uuid = ?").param(player)
                .query(Integer.class).single();
    }

    private List<String> keptArgs(UUID player) {
        return jdbc.sql("SELECT message_key, args FROM player_notices WHERE player_uuid = ?").param(player)
                .query((rs, row) -> {
                    assertEquals(KEY, rs.getString("message_key"));
                    return List.of((String[]) rs.getArray("args").getArray());
                })
                .single();
    }

    private int verdictDetail(long caseId, String field) {
        return jdbc.sql("""
                SELECT coalesce((details ->> ?)::int, 0) FROM case_events WHERE case_id = ? AND kind = 'verdict'
                """)
                .params(field, caseId)
                .query(Integer.class)
                .single();
    }
}
