package dev.argos.core.flags;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.cases.CaseOrigin;
import dev.argos.core.cases.CaseRepository;
import dev.argos.core.cases.CaseScoring;
import dev.argos.core.risk.RiskEngine;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.StaffAlert;
import dev.argos.protocol.rpc.Topics;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Flags from the Agent land in their own table, raise the risk and, past the threshold, open a case. */
class FlagFlowTest extends CoreIntegrationTest {

    @Autowired
    CaseRepository cases;

    @Autowired
    CaseScoring scoring;

    @Autowired
    RiskEngine risk;

    @Autowired
    FlagRepository flags;

    @Test
    void flagClusterIsStoredOnceWithSeverityAndConfidence() throws Exception {
        TestPlayer player = player("Flg");
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);

        agent.send(Events.player(EventTypes.FLAG, player.id(), player.name(), flag("grim", "Reach", 12, 3.2, 40)));
        awaitUntil(() -> flagCount(player) == 1);

        assertEquals(3, jdbc.sql("SELECT severity FROM flags WHERE player_uuid = ?").param(player.id())
                .query(Integer.class).single());
        assertEquals(0.7, jdbc.sql("SELECT confidence FROM flags WHERE player_uuid = ?").param(player.id())
                .query(Double.class).single(), 0.001);
        assertEquals(0, jdbc.sql("SELECT count(*) FROM events WHERE player_uuid = ? AND type = 'flag'")
                .param(player.id()).query(Integer.class).single(), "flags are not kept twice");
    }

    @Test
    void invalidFlagsAreIgnored() throws Exception {
        TestPlayer player = player("Flg");
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        JsonObject withoutCheck = new JsonObject();
        withoutCheck.addProperty("source", "grim");

        agent.send(Events.player(EventTypes.FLAG, player.id(), player.name(), withoutCheck));
        agent.send(Events.player(EventTypes.FLAG, player.id(), player.name(), flag("grim", "Timer", 1, 1, 30)));
        awaitUntil(() -> flagCount(player) == 1);
    }

    @Test
    void manyFlagsOpenACaseByThemselves() throws Exception {
        TestPlayer player = player("Flg");
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        for (int i = 0; i < 6; i++) {
            agent.send(Events.player(EventTypes.FLAG, player.id(), player.name(), flag("grim", "Killaura", 120, 50, 35)));
        }
        awaitUntil(() -> flagCount(player) == 6);

        scoring.evaluate(player.id());

        long caseId = cases.openCaseOf(player.id()).orElseThrow();
        CaseRepository.StoredCase stored = cases.find(caseId).orElseThrow();
        assertEquals(CaseOrigin.FLAGS, stored.origin());
        assertTrue(stored.risk() >= 35, "risk " + stored.risk());
        assertTrue(stored.breakdown().contains("\"flags\""), stored.breakdown());
    }

    @Test
    void fewFlagsOnAHighPingDoNotOpenACase() throws Exception {
        TestPlayer player = player("Flg");
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        agent.send(Events.player(EventTypes.FLAG, player.id(), player.name(), flag("vulcan", "Speed (Type A)", 2, 3, 400)));
        awaitUntil(() -> flagCount(player) == 1);

        scoring.evaluate(player.id());

        assertTrue(cases.openCaseOf(player.id()).isEmpty());
    }

    @Test
    void silentFlagsAreKeptButCountForNothing() throws Exception {
        TestPlayer player = player("Sil");
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        for (int i = 0; i < 6; i++) {
            JsonObject data = flag("argos", "Reach", 120, 50, 35);
            data.addProperty("silent", true);
            agent.send(Events.player(EventTypes.FLAG, player.id(), player.name(), data));
        }
        awaitUntil(() -> flagCount(player) == 6);

        scoring.evaluate(player.id());

        assertTrue(cases.openCaseOf(player.id()).isEmpty(), "silent flags open no case");
        assertTrue(risk.assess(player.id(), null, null, java.time.Instant.now()).factors().stream()
                .noneMatch(factor -> factor.key().equals("flags")), "no risk from silent flags");
        FlagRepository.CheckSummary summary = flags.summary(player.id(), java.time.Instant.EPOCH).getFirst();
        assertTrue(summary.silent());
        assertEquals(720, summary.flags(), "but they are shown");
    }

    @Test
    void aSuggestedSecurityBanAlertsTheStaff() throws Exception {
        TestPlayer player = player("Sus");
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        List<StaffAlert> alerts = new CopyOnWriteArrayList<>();
        agent.onPush(Topics.STAFF_ALERT, json -> alerts.add(Payloads.fromJson(json, StaffAlert.class)));
        JsonObject data = new JsonObject();
        data.addProperty("check", "Reach");
        data.addProperty("level", 15.2);
        data.addProperty("action", "suggest-security-ban");

        agent.send(Events.player(EventTypes.ANTICHEAT_ACTION, player.id(), player.name(), data));
        awaitUntil(() -> !alerts.isEmpty());

        StaffAlert alert = alerts.getFirst();
        assertEquals("alert.suggest-security-ban", alert.key());
        assertEquals(List.of(player.name(), "Reach", "15.2"), alert.args().subList(0, 3));
        assertEquals("punish.security_ban", alert.permission());
    }

    private int flagCount(TestPlayer player) {
        return jdbc.sql("SELECT count(*) FROM flags WHERE player_uuid = ?").param(player.id()).query(Integer.class).single();
    }

    static JsonObject flag(String source, String check, int count, double violations, int ping) {
        JsonObject data = new JsonObject();
        data.addProperty("source", source);
        data.addProperty("check", check);
        data.addProperty("count", count);
        data.addProperty("violations", violations);
        data.addProperty("ping", ping);
        data.addProperty("verbose", "distance=3.4");
        return data;
    }
}
