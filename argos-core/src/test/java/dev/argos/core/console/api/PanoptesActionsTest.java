package dev.argos.core.console.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.RecordingLogger;
import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.staff.TestRoles;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.PanoptesPlayer;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.Topics;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Panoptes' newer triggers and actions: kicks and mutes from rules, and what rules on punishments may not do. */
class PanoptesActionsTest extends CoreIntegrationTest {

    @Autowired
    TestAccounts accounts;

    @Test
    void aRuleKicksAndMutesWithTheReasonThePlayerSees() throws Exception {
        String name = "Spawn killing " + System.nanoTime();
        long rule = create(name, List.of("kill"), List.of(Map.of("type", "kick", "text", "Stop spawn killing"),
                Map.of("type", "mute", "minutes", 15)));
        TestPlayer target = onAgent(player("Kil"));
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);

        agent.send(hit(target, rule, name, "kill", "Steve", false,
                "{\"type\": \"kick\", \"text\": \"Stop spawn killing\"}", "{\"type\": \"mute\", \"minutes\": 15}"));
        awaitUntil(() -> punishments(target) == 2);

        assertEquals("Stop spawn killing", jdbc.sql("""
                SELECT justification FROM punishments WHERE target_uuid = ? AND type = 'KICK' AND source = 'PANOPTES'
                """).param(target.id()).query(String.class).single());
        assertEquals(name + " 15", jdbc.sql("""
                SELECT justification || ' ' || round(extract(epoch FROM ends_at - starts_at) / 60)
                FROM punishments WHERE target_uuid = ? AND type = 'MUTE' AND source = 'PANOPTES'
                """).param(target.id()).query(String.class).single(), "the rule's name when the action gives none");
        assertEquals(2, jdbc.sql("""
                SELECT count(*) FROM audit_log WHERE target_uuid = ? AND action IN ('panoptes_kicked', 'panoptes_muted')
                """).param(target.id()).query(Integer.class).single());
    }

    @Test
    void staffAreNeitherKickedNorMutedAndOnlyOnlinePlayersAreKicked() throws Exception {
        String name = "Strict " + System.nanoTime();
        long rule = create(name, List.of("death"), List.of(Map.of("type", "kick"), Map.of("type", "mute")));
        TestPlayer moderator = onAgent(staffMember(TestRoles.MODERATOR));
        TestPlayer away = player("Off");
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        String[] actions = {"{\"type\": \"kick\"}", "{\"type\": \"mute\"}"};

        agent.send(hit(moderator, rule, name, "death", "lava", false, actions));
        agent.send(hit(away, rule, name, "death", "lava", false, actions));
        awaitUntil(() -> punishments(away) == 1);

        assertEquals(0, punishments(moderator), "staff are never kicked or muted automatically");
        assertEquals("MUTE", jdbc.sql("SELECT type FROM punishments WHERE target_uuid = ?").param(away.id())
                .query(String.class).single(), "nobody to kick, but the mute holds");
    }

    @Test
    void rulesOnPunishmentsCannotPunishAndMutesLastAnHourAtMost() throws Exception {
        ConsoleHttp manager = loggedIn();
        Map<String, Object> notify = Map.of("type", "notify");
        Map<String, Object> mute = Map.of("type", "mute", "minutes", 10);

        assertEquals("invalid_request", manager.post("/api/panoptes/rules",
                body("Loop " + System.nanoTime(), List.of("punished"), List.of(mute))).code());
        assertEquals("invalid_request", manager.post("/api/panoptes/rules",
                body("Loop " + System.nanoTime(), List.of("lifted"), List.of(Map.of("type", "kick")))).code());
        assertEquals(200, manager.post("/api/panoptes/rules",
                body("Told " + System.nanoTime(), List.of("punished", "lifted"), List.of(notify))).status());
        assertEquals("invalid_request", manager.post("/api/panoptes/rules",
                body("Long " + System.nanoTime(), List.of("chat"), List.of(Map.of("type", "mute", "minutes", 61)))).code());
        ConsoleHttp.Response every = manager.post("/api/panoptes/rules", Map.of("name", "Every " + System.nanoTime(),
                "triggers", List.of("kill", "death", "gamemode", "teleport"), "testMode", true, "blocks",
                List.of(Map.of("if", Map.of("type", "all", "of", List.of(Map.of("type", "staff", "not", true),
                        Map.of("type", "count", "count", 3, "minutes", 2, "sameDetail", true))),
                        "then", List.of(Map.of("do", Map.of("type", "record")), Map.of("do", mute))))));
        assertEquals(200, every.status(), every.body().toString());
    }

    @Test
    void aJoinLearnsTheDetailOfEarlierHitsForCountsOfTheSameDetail() throws Exception {
        String name = "Same victim " + System.nanoTime();
        long rule = create(name, List.of("kill"), List.of(Map.of("type", "notify")),
                Map.of("type", "count", "count", 3, "minutes", 2, "sameDetail", true));
        TestPlayer killer = player("Kil");
        List<PanoptesPlayer> received = new CopyOnWriteArrayList<>();
        CoreClient agent = client(AGENT_TOKEN, ServerRole.AGENT, new RecordingLogger());
        agent.onPush(Topics.PANOPTES_PLAYER, json -> {
            PanoptesPlayer player = Payloads.fromJson(json, PanoptesPlayer.class);
            if (player.player().equals(killer.id()) && player.facts() != null) {
                received.add(player);
            }
        });
        agent.start();
        awaitUntil(agent::isConnected);
        JsonObject counted = hit(killer, rule, name, "kill", "Steve", false).data();
        counted.addProperty("counted", true);
        agent.send(Events.player(EventTypes.PANOPTES, killer.id(), killer.name(), counted));
        awaitUntil(() -> jdbc.sql("SELECT count(*) FROM panoptes_hits WHERE player_uuid = ?").param(killer.id())
                .query(Integer.class).single() == 1);

        agent.send(Events.player(EventTypes.PLAYER_JOIN, killer.id(), killer.name(), null));

        awaitUntil(() -> !received.isEmpty());
        assertEquals(List.of("Steve"), received.getFirst().hits().stream().map(PanoptesPlayer.Hit::detail).toList());
    }

    /** A rule out of test mode that does these actions when its condition holds, or always. */
    @SafeVarargs
    private long create(String name, List<String> triggers, List<Map<String, Object>> actions,
            Map<String, Object>... condition) throws Exception {
        Map<String, Object> body = condition.length == 0 ? body(name, triggers, actions)
                : Map.of("name", name, "triggers", triggers, "testMode", false, "blocks", List.of(Map.of("if",
                        condition[0], "then", actions.stream().map(action -> Map.of("do", action)).toList())));
        ConsoleHttp.Response created = loggedIn().post("/api/panoptes/rules", body);
        assertEquals(200, created.status(), created.body().toString());
        return jdbc.sql("SELECT id FROM panoptes_rules WHERE name = ?").param(name).query(Long.class).single();
    }

    private static Map<String, Object> body(String name, List<String> triggers, List<Map<String, Object>> actions) {
        return Map.of("name", name, "triggers", triggers, "testMode", false,
                "blocks", actions.stream().map(action -> Map.of("do", action)).toList());
    }

    private static dev.argos.protocol.Event hit(TestPlayer player, long rule, String name, String trigger,
            String detail, boolean testMode, String... actions) {
        JsonObject data = new JsonObject();
        data.addProperty("rule", rule);
        data.addProperty("ruleName", name);
        data.addProperty("trigger", trigger);
        data.addProperty("detail", detail);
        JsonArray done = new JsonArray();
        for (String action : actions) {
            done.add(JsonParser.parseString(action));
        }
        data.add("actions", done);
        data.addProperty("testMode", testMode);
        return Events.player(EventTypes.PANOPTES, player.id(), player.name(), data);
    }

    private int punishments(TestPlayer player) {
        return jdbc.sql("SELECT count(*) FROM punishments WHERE target_uuid = ?").param(player.id())
                .query(Integer.class).single();
    }

    private ConsoleHttp loggedIn() throws Exception {
        TestPlayer member = staffMember(TestRoles.MANAGER);
        byte[] secret = accounts.createActive(member.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        ConsoleHttp.Response started = browser.post("/api/auth/login", Map.of("name", member.name(),
                "password", TestAccounts.PASSWORD));
        assertEquals(200, started.status(), started.body().toString());
        ConsoleHttp.Response verified = browser.post("/api/auth/code", Map.of("challenge",
                started.json().get("challenge").getAsString(), "code", TestAccounts.code(secret, 0)));
        assertEquals(200, verified.status(), verified.body().toString());
        assertTrue(verified.status() == 200);
        return browser;
    }
}
