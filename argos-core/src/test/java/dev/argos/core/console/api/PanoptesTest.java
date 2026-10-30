package dev.argos.core.console.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.RecordingLogger;
import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.reports.ReportService;
import dev.argos.core.staff.TestRoles;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.PanoptesPlayer;
import dev.argos.protocol.rpc.PanoptesRules;
import dev.argos.protocol.rpc.PanoptesTrigger;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.ReportRequest;
import dev.argos.protocol.rpc.StaffAlert;
import dev.argos.protocol.rpc.Topics;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Panoptes: rules set up in the Console reach the game servers, and what they did is recorded and carried out. */
class PanoptesTest extends CoreIntegrationTest {

    private static final List<Object> BLOCK_ON_WORDS = List.of(Map.of("if", Map.of("type", "words"),
            "then", List.of(Map.of("do", Map.of("type", "block")))));

    @Autowired
    TestAccounts accounts;

    @Autowired
    ReportService reports;

    @Test
    void aPunishingActionMutesWithACaseClosedAtOnce() throws Exception {
        ConsoleHttp manager = loggedIn(TestRoles.MANAGER);
        long insult = jdbc.sql("SELECT id FROM punishment_reasons WHERE code = 'insult'").query(Long.class).single();
        String name = "Insults " + System.nanoTime();
        ConsoleHttp.Response created = manager.post("/api/panoptes/rules", Map.of("name", name,
                "triggers", List.of("chat"), "testMode", false, "blocks", List.of(Map.of("if", Map.of("type", "words"),
                        "then", List.of(Map.of("do", Map.of("type", "block")),
                                Map.of("do", Map.of("type", "punish", "reasonId", insult)))))));
        assertEquals(200, created.status(), created.body().toString());
        long rule = ruleId(name);
        TestPlayer target = player("Rude");
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);

        agent.send(fired(target, rule, name, "you idiot", false, "{\"type\": \"block\"}"));
        awaitUntil(() -> hits(target) == 1);
        assertEquals(0, punishments(target), "blocking alone punishes nobody");

        agent.send(fired(target, rule, name, "idiot again", false, "{\"type\": \"block\"}",
                "{\"type\": \"punish\", \"reasonId\": " + insult + "}"));
        awaitUntil(() -> punishments(target) == 1);

        assertEquals("PANOPTES MUTE", jdbc.sql("SELECT source || ' ' || type FROM punishments WHERE target_uuid = ?")
                .param(target.id()).query(String.class).single());
        assertEquals("CLOSED JUSTIFIED PANOPTES", jdbc.sql("""
                SELECT c.status || ' ' || c.resolution || ' ' || c.origin FROM cases c
                JOIN punishments p ON p.case_id = c.id WHERE p.target_uuid = ?
                """).param(target.id()).query(String.class).single());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM panoptes_hits WHERE player_uuid = ? AND case_id IS NOT NULL")
                .param(target.id()).query(Integer.class).single(), "the punishing hit points to its case");
    }

    @Test
    void inTestModeAndForStaffNothingIsCarriedOut() throws Exception {
        long insult = jdbc.sql("SELECT id FROM punishment_reasons WHERE code = 'insult'").query(Long.class).single();
        String name = "Strict " + System.nanoTime();
        loggedIn(TestRoles.MANAGER).post("/api/panoptes/rules", Map.of("name", name, "triggers", List.of("chat"),
                "testMode", false, "blocks", BLOCK_ON_WORDS));
        long rule = ruleId(name);
        TestPlayer tested = player("Tested");
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        String punish = "{\"type\": \"punish\", \"reasonId\": " + insult + "}";

        agent.send(fired(tested, rule, name, "idiot", true, punish, "{\"type\": \"open_case\"}"));
        agent.send(fired(moderator, rule, name, "idiot", false, punish));
        awaitUntil(() -> hits(tested) == 1 && hits(moderator) == 1);

        assertEquals(0, punishments(tested));
        assertEquals(0, jdbc.sql("SELECT count(*) FROM cases WHERE target_uuid = ?").param(tested.id())
                .query(Integer.class).single(), "test mode opens no case");
        assertEquals(0, punishments(moderator), "staff are never punished automatically");
    }

    @Test
    void staffAreToldAndCasesOpened() throws Exception {
        String name = "Watch " + System.nanoTime();
        loggedIn(TestRoles.MANAGER).post("/api/panoptes/rules", Map.of("name", name, "triggers", List.of("flag"),
                "testMode", false, "blocks", List.of(Map.of("do", Map.of("type", "notify")))));
        long rule = ruleId(name);
        TestPlayer target = player("Watched");
        List<StaffAlert> alerts = new CopyOnWriteArrayList<>();
        CoreClient agent = client(AGENT_TOKEN, ServerRole.AGENT, new RecordingLogger());
        agent.onPush(Topics.STAFF_ALERT, json -> alerts.add(Payloads.fromJson(json, StaffAlert.class)));
        agent.start();
        awaitUntil(agent::isConnected);

        agent.send(fired(target, rule, name, null, false, "{\"type\": \"notify\", \"text\": \"look at this\"}",
                "{\"type\": \"open_case\"}"));

        awaitUntil(() -> alerts.stream().anyMatch(alert -> alert.args().contains(target.name())));
        StaffAlert alert = alerts.stream().filter(entry -> entry.args().contains(target.name())).findFirst()
                .orElseThrow();
        assertEquals("alert.panoptes-note", alert.key());
        assertEquals("alerts.panoptes", alert.permission());
        assertEquals("look at this", alert.args().get(3));
        assertEquals("PANOPTES", jdbc.sql("SELECT origin FROM cases WHERE target_uuid = ? AND status <> 'CLOSED'")
                .param(target.id()).query(String.class).single());
    }

    @Test
    void gameServersGetTheRulesWhenTheyConnectAndAfterChanges() throws Exception {
        AtomicReference<PanoptesRules> received = new AtomicReference<>();
        CoreClient agent = client(AGENT_TOKEN, ServerRole.AGENT, new RecordingLogger());
        agent.onPush(Topics.PANOPTES_RULES, json -> received.set(Payloads.fromJson(json, PanoptesRules.class)));
        agent.start();
        awaitUntil(() -> received.get() != null);
        int before = received.get().rules().size();

        ConsoleHttp manager = loggedIn(TestRoles.MANAGER);
        String name = "Ads " + System.nanoTime();
        ConsoleHttp.Response created = manager.post("/api/panoptes/rules", Map.of("name", name,
                "triggers", List.of("chat", "sign"), "blocks", List.of(Map.of(
                        "if", Map.of("type", "all", "of", List.of(Map.of("type", "pattern", "text", "discord\\.gg/\\w+"),
                                Map.of("type", "permission", "text", "argos.ads", "not", true))),
                        "then", List.of(Map.of("do", Map.of("type", "shadow"))),
                        "else", List.of(Map.of("do", Map.of("type", "warn", "text", "Mind the rules")))))));

        assertEquals(200, created.status(), created.body().toString());
        awaitUntil(() -> received.get().rules().size() == before + 1);
        PanoptesRules.Rule sent = received.get().rules().stream().filter(rule -> rule.name().equals(name)).findFirst()
                .orElseThrow();
        assertTrue(sent.testMode(), "new rules start in test mode");
        assertEquals("pattern", sent.blocks().getFirst().condition().of().getFirst().type());
        assertTrue(sent.blocks().getFirst().condition().of().get(1).not());
        assertEquals("Mind the rules", sent.blocks().getFirst().otherwise().getFirst().action().text());
    }

    @Test
    void rulesAreCheckedBeforeTheyAreKept() throws Exception {
        ConsoleHttp manager = loggedIn(TestRoles.MANAGER);
        ConsoleHttp admin = loggedIn(TestRoles.ADMIN);

        assertEquals("invalid_request", manager.post("/api/panoptes/rules", Map.of("name", "Broken",
                "triggers", List.of("chat"), "blocks", List.of(Map.of("if", Map.of("type", "pattern", "text", "([a-z"),
                        "then", List.of(Map.of("do", Map.of("type", "block"))))))).code());
        assertEquals("invalid_request", manager.post("/api/panoptes/rules", Map.of("name", "No text",
                "triggers", List.of("join"), "blocks", BLOCK_ON_WORDS)).code(), "a join has no text to look at");
        assertEquals("invalid_request", manager.post("/api/panoptes/rules", Map.of("name", "No reason",
                "triggers", List.of("chat"), "blocks", List.of(Map.of("do", Map.of("type", "punish"))))).code());
        Map<String, Object> command = Map.of("name", "Command " + System.nanoTime(), "triggers", List.of("join"),
                "blocks", List.of(Map.of("do", Map.of("type", "command", "text", "say hello %player%"))));
        assertEquals("no_permission", admin.post("/api/panoptes/rules", command).code(),
                "running commands needs a permission of its own");
        assertEquals(200, manager.post("/api/panoptes/rules", command).status());
    }

    @Test
    void ownWordsAndUploadedListsAreWordsForTheServers() throws Exception {
        ConsoleHttp manager = loggedIn(TestRoles.MANAGER);
        long own = jdbc.sql("SELECT id FROM panoptes_word_lists WHERE kind = 'OWN'").query(Long.class).single();

        assertEquals(200, manager.put("/api/panoptes/lists/" + own, Map.of("words", List.of("noob", "  ", "noob")))
                .status());
        assertEquals(200, manager.post("/api/panoptes/lists/upload", Map.of("name", "Servers",
                "text", "# other servers\nbadserver.net\n\nworse.org\n")).status());

        String words = jdbc.sql("""
                SELECT string_agg(word, ',' ORDER BY word) FROM panoptes_word_lists, unnest(words) AS word
                WHERE kind IN ('OWN', 'UPLOAD')
                """).query(String.class).single();
        assertTrue(words.contains("badserver.net") && words.contains("noob"), words);
        assertEquals(1, words.split("noob", -1).length - 1, "a word is kept once");
    }

    @Test
    void aServerAPlayerJoinsLearnsWhatTheRulesNeed() throws Exception {
        String name = "Counted " + System.nanoTime();
        // Counted within two weeks: the window may be far longer than a day.
        loggedIn(TestRoles.MANAGER).post("/api/panoptes/rules", Map.of("name", name, "triggers", List.of("chat"),
                "testMode", false, "blocks", List.of(Map.of("if", Map.of("type", "count", "count", 3,
                        "minutes", 14 * 24 * 60), "then", List.of(Map.of("do", Map.of("type", "block")))))));
        long rule = ruleId(name);
        TestPlayer target = player("Counted");
        List<PanoptesPlayer> received = new CopyOnWriteArrayList<>();
        CoreClient agent = client(AGENT_TOKEN, ServerRole.AGENT, new RecordingLogger());
        agent.onPush(Topics.PANOPTES_PLAYER, json -> {
            PanoptesPlayer player = Payloads.fromJson(json, PanoptesPlayer.class);
            if (player.player().equals(target.id())) {
                received.add(player);
            }
        });
        agent.start();
        awaitUntil(agent::isConnected);

        JsonObject counted = fired(target, rule, name, "idiot", false, "{\"type\": \"block\"}").data();
        counted.addProperty("counted", true);
        agent.send(Events.player(EventTypes.PANOPTES, target.id(), target.name(), counted));
        awaitUntil(() -> hits(target) == 1);
        assertTrue(received.isEmpty(), "the server that counted the hit is not told again");

        agent.send(Events.player(EventTypes.PLAYER_JOIN, target.id(), target.name(), null));
        awaitUntil(() -> !received.isEmpty());
        PanoptesPlayer sent = received.getFirst();
        assertNotNull(sent.facts());
        assertEquals(List.of(rule), sent.hits().stream().map(PanoptesPlayer.Hit::rule).toList());
    }

    @Test
    void reportsAreTriggersForTheServers() throws Exception {
        TestPlayer target = player("Reported");
        TestPlayer reporter = player("Reporter");
        List<PanoptesTrigger> received = new CopyOnWriteArrayList<>();
        CoreClient agent = client(AGENT_TOKEN, ServerRole.AGENT, new RecordingLogger());
        agent.onPush(Topics.PANOPTES_TRIGGER, json -> received.add(Payloads.fromJson(json, PanoptesTrigger.class)));
        agent.start();
        awaitUntil(agent::isConnected);
        long server = jdbc.sql("SELECT id FROM servers ORDER BY id LIMIT 1").query(Long.class).single();

        reports.file(new ReportRequest(reporter.id(), reporter.name(), target.name(), "chat", null, null),
                reporter.name(), server);

        awaitUntil(() -> received.stream().anyMatch(trigger -> trigger.player().equals(target.id())));
        assertEquals("chat", received.stream().filter(trigger -> trigger.player().equals(target.id())).findFirst()
                .orElseThrow().detail());
    }

    /** What an Agent reports when a rule did something. */
    private static dev.argos.protocol.Event fired(TestPlayer player, long rule, String name, String text,
            boolean testMode, String... actions) {
        JsonObject data = new JsonObject();
        data.addProperty("rule", rule);
        data.addProperty("ruleName", name);
        data.addProperty("trigger", text == null ? "flag" : "chat");
        if (text != null) {
            data.addProperty("text", text);
        } else {
            data.addProperty("detail", "Fly");
        }
        JsonArray done = new JsonArray();
        for (String action : actions) {
            done.add(JsonParser.parseString(action));
        }
        data.add("actions", done);
        data.addProperty("testMode", testMode);
        return Events.player(EventTypes.PANOPTES, player.id(), player.name(), data);
    }

    private long ruleId(String name) {
        return jdbc.sql("SELECT id FROM panoptes_rules WHERE name = ?").param(name).query(Long.class).single();
    }

    private int hits(TestPlayer player) {
        return jdbc.sql("SELECT count(*) FROM panoptes_hits WHERE player_uuid = ?").param(player.id())
                .query(Integer.class).single();
    }

    private int punishments(TestPlayer player) {
        return jdbc.sql("SELECT count(*) FROM punishments WHERE target_uuid = ?").param(player.id())
                .query(Integer.class).single();
    }

    private ConsoleHttp loggedIn(dev.argos.core.staff.Role role) throws Exception {
        TestPlayer member = staffMember(role);
        byte[] secret = accounts.createActive(member.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        ConsoleHttp.Response started = browser.post("/api/auth/login", Map.of("name", member.name(),
                "password", TestAccounts.PASSWORD));
        browser.post("/api/auth/code", Map.of("challenge", started.json().get("challenge").getAsString(),
                "code", TestAccounts.code(secret, 0)));
        return browser;
    }
}
