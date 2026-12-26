package dev.argos.core.console.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.staff.TestRoles;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.ServerRole;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Following up what a player did: sessions, game events, the moment around an entry, and what staff did. */
class ActivityApiTest extends CoreIntegrationTest {

    @Autowired
    TestAccounts accounts;

    @Test
    void killsShowForBothPlayersAndTheMomentShowsEveryone() throws Exception {
        TestPlayer killer = player("Killer");
        TestPlayer victim = player("Victim");
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        agent.send(Events.player(EventTypes.PLAYER_JOIN, killer.id(), killer.name(), null));
        agent.send(Events.player(EventTypes.PLAYER_JOIN, victim.id(), victim.name(), null));
        JsonObject chat = new JsonObject();
        chat.addProperty("message", "come fight me");
        agent.send(Events.player(EventTypes.CHAT, victim.id(), victim.name(), chat));
        JsonObject death = new JsonObject();
        death.addProperty("cause", "entity_attack");
        death.addProperty("killer", killer.id().toString());
        death.addProperty("killerName", killer.name());
        death.addProperty("weapon", "diamond_sword");
        death.addProperty("world", "world");
        death.addProperty("x", 1);
        death.addProperty("y", 64);
        death.addProperty("z", 2);
        agent.send(Events.player(EventTypes.DEATH, victim.id(), victim.name(), death));
        awaitUntil(() -> jdbc.sql("SELECT count(*) FROM events WHERE player_uuid = ? AND type = 'death'")
                .param(victim.id()).query(Integer.class).single() == 1);
        ConsoleHttp browser = loggedIn(TestRoles.MODERATOR);

        JsonObject killerEntry = first(browser.get("/api/players/" + killer.id() + "/timeline?kinds=game").json());
        assertEquals("kill", killerEntry.get("kind").getAsString());
        assertEquals("Killed " + victim.name() + " with diamond sword", killerEntry.get("title").getAsString());
        JsonObject victimEntry = first(browser.get("/api/players/" + victim.id() + "/timeline?kinds=game").json());
        assertEquals("Killed by " + killer.name() + " with diamond sword", victimEntry.get("title").getAsString());

        ConsoleHttp.Response context = browser.get("/api/context?server=test-lobby&at="
                + URLEncoder.encode(victimEntry.get("at").getAsString(), StandardCharsets.UTF_8)
                + "&player=" + victim.id());
        assertEquals(200, context.status(), context.body().toString());
        String present = context.json().getAsJsonArray("present").toString();
        assertTrue(present.contains(killer.name()) && present.contains(victim.name()), present);
        String entries = context.json().getAsJsonArray("entries").toString();
        assertTrue(entries.contains("come fight me"), entries);
        assertEquals(1, jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'view_context' AND target_uuid = ?")
                .param(victim.id()).query(Integer.class).single(), "looking at the moment is logged");
    }

    @Test
    void sessionsSayWhereThePlayerWentAndWhatHappened() throws Exception {
        TestPlayer target = player("Visitor");
        CoreClient gateway = connected(GATEWAY_TOKEN, ServerRole.GATEWAY);
        gateway.send(Events.player(EventTypes.SESSION_START, target.id(), target.name(), new JsonObject()));
        awaitUntil(() -> jdbc.sql("SELECT count(*) FROM sessions WHERE player_uuid = ?").param(target.id())
                .query(Integer.class).single() == 1);
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        agent.send(Events.player(EventTypes.PLAYER_JOIN, target.id(), target.name(), null));
        JsonObject chat = new JsonObject();
        chat.addProperty("message", "hello");
        agent.send(Events.player(EventTypes.CHAT, target.id(), target.name(), chat));
        awaitUntil(() -> jdbc.sql("SELECT count(*) FROM events WHERE player_uuid = ? AND type = 'chat'")
                .param(target.id()).query(Integer.class).single() == 1);
        ConsoleHttp browser = loggedIn(TestRoles.MODERATOR);

        ConsoleHttp.Response sessions = browser.get("/api/players/" + target.id() + "/sessions");

        assertEquals(200, sessions.status(), sessions.body().toString());
        JsonObject session = sessions.json().getAsJsonArray("sessions").get(0).getAsJsonObject();
        assertEquals("test-lobby", session.getAsJsonArray("servers").get(0).getAsString());
        assertEquals(1, session.get("chat").getAsInt());
        Instant started = Instant.parse(session.get("startedAt").getAsString());
        ConsoleHttp.Response inside = browser.get("/api/players/" + target.id() + "/timeline?kinds=chat&after="
                + URLEncoder.encode(started.toString(), StandardCharsets.UTF_8));
        assertEquals(1, inside.json().getAsJsonArray("entries").size());
        ConsoleHttp.Response later = browser.get("/api/players/" + target.id() + "/timeline?kinds=chat&after="
                + URLEncoder.encode(Instant.now().plusSeconds(60).toString(), StandardCharsets.UTF_8));
        assertEquals(0, later.json().getAsJsonArray("entries").size(), "nothing from before the start");
    }

    @Test
    void aStretchComesInPagesOfTheAskedSize() throws Exception {
        TestPlayer target = player("Paged");
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        for (String message : new String[] {"one", "two", "three"}) {
            JsonObject chat = new JsonObject();
            chat.addProperty("message", message);
            agent.send(Events.player(EventTypes.CHAT, target.id(), target.name(), chat));
        }
        awaitUntil(() -> jdbc.sql("SELECT count(*) FROM events WHERE player_uuid = ? AND type = 'chat'")
                .param(target.id()).query(Integer.class).single() == 3);
        ConsoleHttp browser = loggedIn(TestRoles.MODERATOR);
        String base = "/api/players/" + target.id() + "/timeline?kinds=chat&after="
                + encode(Instant.now().minusSeconds(3600));

        JsonObject first = browser.get(base + "&limit=2").json();

        assertEquals(2, first.getAsJsonArray("entries").size());
        assertFalse(first.get("next").isJsonNull(), "there is more");
        assertEquals(3, browser.get(base + "&limit=100000").json().getAsJsonArray("entries").size(),
                "a limit above the most is capped, not refused");
    }

    @Test
    void aMarkStandsAtTheMomentItMarks() throws Exception {
        TestPlayer target = player("Marked");
        ConsoleHttp browser = loggedIn(TestRoles.MODERATOR);
        Instant moment = Instant.now().minusSeconds(600).truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
        String notes = "/api/players/" + target.id() + "/notes";

        ConsoleHttp.Response added = browser.post(notes, Map.of("body", "aims through the wall here",
                "moment", moment.toString()));

        assertEquals(200, added.status(), added.body().toString());
        assertEquals(moment, Instant.parse(added.json().get("moment").getAsString()));
        assertEquals(200, browser.post(notes, Map.of("body", "plain note")).status());
        JsonArray entries = browser.get("/api/players/" + target.id() + "/timeline?kinds=note").json()
                .getAsJsonArray("entries");
        assertEquals(2, entries.size());
        JsonObject mark = entries.get(1).getAsJsonObject();
        assertEquals(moment, Instant.parse(mark.get("at").getAsString()), "the mark stands at its moment");
        assertTrue(mark.get("title").getAsString().startsWith("Mark by"), mark.toString());
        assertTrue(mark.getAsJsonObject("data").get("mark").getAsBoolean());
        assertFalse(entries.get(0).getAsJsonObject().getAsJsonObject("data").get("mark").getAsBoolean());
        assertEquals("invalid_request", browser.post(notes, Map.of("body", "later",
                "moment", Instant.now().plusSeconds(3600).toString())).code(), "no marks in the future");
    }

    @Test
    void theStoryNamesStaffWithTheirUuid() throws Exception {
        TestPlayer target = player("Storied");
        TestPlayer member = staffMember(TestRoles.MANAGER);
        ConsoleHttp browser = loggedIn(member);
        String of = "/api/players/" + target.id();
        assertEquals(200, browser.post(of + "/notes", Map.of("body", "watch this one")).status());
        assertEquals(200, browser.post(of + "/security-ban", Map.of("justification", "sold on a forum")).status());

        JsonArray entries = browser.get(of + "/timeline?kinds=note,punishment,case").json().getAsJsonArray("entries");

        assertEquals(3, entries.size(), entries.toString());
        for (JsonElement entry : entries) {
            JsonElement by = entry.getAsJsonObject().getAsJsonObject("data").get("by");
            if (entry.getAsJsonObject().get("kind").getAsString().equals("case")) {
                assertTrue(by.isJsonNull(), "Argos opened the case for the ban by itself: " + entry);
            } else {
                assertEquals(member.id().toString(), by.getAsJsonObject().get("id").getAsString(), entry.toString());
                assertEquals(member.name(), by.getAsJsonObject().get("name").getAsString());
            }
        }
    }

    private static String encode(Instant instant) {
        return URLEncoder.encode(instant.toString(), StandardCharsets.UTF_8);
    }

    @Test
    void staffActivityShowsWhatWasDoneButNotWhoLookedToModerators() throws Exception {
        TestPlayer target = player("Watched");
        ConsoleHttp moderator = loggedIn(TestRoles.MODERATOR);
        assertEquals(200, moderator.post("/api/players/" + target.id() + "/notes", Map.of("body", "keeps asking for op"))
                .status());
        jdbc.sql("INSERT INTO audit_log (action, target_uuid) VALUES ('view_addresses', ?)").param(target.id()).update();

        String seen = moderator.get("/api/players/" + target.id() + "/staff-activity").json().toString();

        assertTrue(seen.contains("note_added"), seen);
        assertFalse(seen.contains("view_addresses"), seen);
        ConsoleHttp manager = loggedIn(TestRoles.MANAGER);
        assertTrue(manager.get("/api/players/" + target.id() + "/staff-activity").json().toString()
                .contains("view_addresses"));
    }

    @Test
    void appearanceIsKeptPerAccount() throws Exception {
        ConsoleHttp browser = loggedIn(TestRoles.SUPPORTER);
        assertEquals("peacock", browser.get("/api/account/appearance").json().get("accent").getAsString());

        assertEquals(200, browser.put("/api/account/appearance", Map.of("theme", "palenight", "accent", "violet",
                "highContrast", true, "compact", true, "reduceMotion", false)).status());
        assertEquals("invalid_request", browser.put("/api/account/appearance",
                Map.of("theme", "dark", "accent", "#ff00ff")).code());

        JsonObject stored = browser.get("/api/account/appearance").json();
        assertEquals("palenight", stored.get("theme").getAsString());
        assertEquals("violet", stored.get("accent").getAsString());
        assertTrue(stored.get("highContrast").getAsBoolean());
        assertTrue(stored.get("compact").getAsBoolean());
    }

    private ConsoleHttp loggedIn(dev.argos.core.staff.Role role) throws Exception {
        return loggedIn(staffMember(role));
    }

    private ConsoleHttp loggedIn(TestPlayer member) throws Exception {
        byte[] secret = accounts.createActive(member.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        ConsoleHttp.Response started = browser.post("/api/auth/login", Map.of("name", member.name(),
                "password", TestAccounts.PASSWORD));
        assertEquals(200, started.status(), started.body().toString());
        ConsoleHttp.Response verified = browser.post("/api/auth/code", Map.of("challenge",
                started.json().get("challenge").getAsString(), "code", TestAccounts.code(secret, 0)));
        assertEquals(200, verified.status(), verified.body().toString());
        return browser;
    }

    private static JsonObject first(JsonObject timeline) {
        JsonArray entries = timeline.getAsJsonArray("entries");
        assertFalse(entries.isEmpty(), timeline.toString());
        JsonElement entry = entries.get(0);
        return entry.getAsJsonObject();
    }
}
