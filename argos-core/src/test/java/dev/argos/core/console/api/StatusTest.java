package dev.argos.core.console.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.TestRoles;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.ServerRole;
import java.util.Map;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

/** The status page: only with its permission, with the servers, their events and recent problems. */
class StatusTest extends CoreIntegrationTest {

    @Autowired
    TestAccounts accounts;

    @Test
    void adminsSeeServersEventsAndProblems() throws Exception {
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        TestPlayer player = player("Status");
        agent.send(Events.player(EventTypes.PLAYER_JOIN, player.id(), player.name(), null));
        awaitUntil(() -> jdbc.sql("SELECT count(*) FROM events WHERE player_uuid = ?").param(player.id())
                .query(Integer.class).single() > 0);
        LoggerFactory.getLogger(StatusTest.class).warn("Something to look at, from the status test");

        assertEquals("no_permission", loggedIn(TestRoles.MODERATOR).get("/api/status").code());
        ConsoleHttp.Response response = loggedIn(TestRoles.ADMIN).get("/api/status");
        assertEquals(200, response.status(), response.body().toString());
        JsonObject status = response.json();

        assertTrue(status.getAsJsonObject("database").get("reachable").getAsBoolean());
        JsonObject geoIp = status.getAsJsonObject("core").getAsJsonObject("geoIp");
        assertFalse(geoIp.get("downloads").getAsBoolean(), "no MaxMind key in the tests");
        assertTrue(geoIp.get("databases").isJsonArray());
        JsonObject lobby = StreamSupport.stream(status.getAsJsonArray("servers").spliterator(), false)
                .map(JsonElement::getAsJsonObject)
                .filter(server -> server.get("name").getAsString().equals("test-lobby"))
                .findFirst().orElseThrow();
        assertTrue(lobby.get("connected").getAsBoolean());
        int events = StreamSupport.stream(lobby.getAsJsonArray("eventsPerMinute").spliterator(), false)
                .mapToInt(JsonElement::getAsInt).sum();
        assertTrue(events >= 1, "the join was counted");
        assertTrue(status.getAsJsonArray("problems").toString().contains("Something to look at"));
    }

    private ConsoleHttp loggedIn(Role role) throws Exception {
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
