package dev.argos.core.console.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.zaxxer.hikari.HikariDataSource;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.ConsoleErrors;
import dev.argos.core.console.auth.Onboarding;
import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.console.auth.TestBootstrap;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.RoleSync;
import dev.argos.core.staff.TestRoles;
import dev.argos.protocol.ServerRole;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Setting up Argos in the browser, from the bootstrap code to the last step. */
class OnboardingTest extends CoreIntegrationTest {

    @Autowired
    TestBootstrap bootstrap;

    @Autowired
    TestAccounts accounts;

    @Autowired
    Onboarding onboarding;

    @Autowired
    OnlinePlayers online;

    @Autowired
    RoleSync sync;

    @Autowired
    HikariDataSource pool;

    private List<UUID> otherManagers;
    private String code;

    /** The database is shared, so the Managers of other tests step aside: the onboarding is for having none. */
    @BeforeEach
    void withoutManagers() {
        otherManagers = jdbc.sql("""
                UPDATE console_accounts SET status = 'PENDING' WHERE status = 'ACTIVE' AND staff_uuid IN (
                    SELECT s.uuid FROM staff s JOIN staff_roles r ON r.id = s.role_id WHERE r.owner)
                RETURNING staff_uuid
                """).query(UUID.class).list();
        jdbc.sql("DELETE FROM core_settings WHERE key = 'onboarding'").update();
        code = bootstrap.renew();
    }

    @AfterEach
    void managersAgain() {
        otherManagers.forEach(id -> jdbc.sql("UPDATE console_accounts SET status = 'ACTIVE' WHERE staff_uuid = ?")
                .param(id).update());
    }

    /** The page asks every few seconds, so a database connection each request keeps would stop the whole Core. */
    @Test
    void waitingForAPlayerToJoinDoesNotUseUpTheDatabase() throws Exception {
        ConsoleHttp browser = new ConsoleHttp(port);
        browser.post("/api/onboarding/enter", Map.of("code", code));
        for (int i = 0; i <= pool.getMaximumPoolSize(); i++) {
            assertEquals(200, browser.get("/api/onboarding/players").status(), "request " + i);
        }
    }

    @Test
    void fromTheBootstrapCodeToALoggedInManager() throws Exception {
        ConsoleHttp browser = new ConsoleHttp(port);
        JsonObject before = browser.get("/api/onboarding").json();
        assertTrue(before.get("open").getAsBoolean());
        assertTrue(before.get("visit").isJsonNull());
        assertEquals("onboarding_ended", browser.get("/api/onboarding/servers").code(), "only with the code");
        assertEquals("onboarding_ended", browser.get("/api/onboarding/players").code());

        assertEquals("invalid_code", browser.post("/api/onboarding/enter", Map.of("code", "AAAA-AAAA-AAAA")).code());
        ConsoleHttp.Response entered = browser.post("/api/onboarding/enter",
                Map.of("code", " " + code.toLowerCase().replace("-", "") + " "));
        assertEquals(200, entered.status(), entered.body().toString());
        assertTrue(entered.json().getAsJsonObject("visit").get("player").isJsonNull());
        ConsoleHttp other = new ConsoleHttp(port);
        assertEquals(200, other.post("/api/onboarding/enter", Map.of("code", code)).status(), "entering does not use it up");

        String proxy = "ob-" + UUID.randomUUID().toString().substring(0, 8);
        String token = browser.post("/api/onboarding/servers", Map.of("name", proxy, "role", "GATEWAY")).json()
                .get("token").getAsString();
        assertFalse(server(browser, proxy).get("connected").getAsBoolean());
        assertTrue(browser.get("/api/onboarding/servers").json().get("address").getAsString().startsWith("ws://"));
        connected(token, ServerRole.GATEWAY);
        assertTrue(server(browser, proxy).get("connected").getAsBoolean());
        assertEquals("invalid_request", browser.post("/api/onboarding/servers/token", Map.of("name", proxy)).code(),
                "a server in use is not cut off without a login");
        assertEquals("invalid_request", browser.post("/api/onboarding/servers/remove", Map.of("name", proxy)).code());

        TestPlayer owner = player("Own");
        TestPlayer away = player("Own");
        online.online(owner.id());
        JsonArray found = browser.get("/api/onboarding/players?q=" + owner.name()).body().getAsJsonArray();
        assertEquals(1, found.size());
        assertTrue(found.get(0).getAsJsonObject().get("online").getAsBoolean());
        JsonArray all = browser.get("/api/onboarding/players?q=Own").body().getAsJsonArray();
        assertTrue(all.get(0).getAsJsonObject().get("online").getAsBoolean(), "online players come first");
        TestPlayer later = player("Own");
        online.online(later.id());
        List<String> names = browser.get("/api/onboarding/players?q=Own").body().getAsJsonArray().asList().stream()
                .map(JsonElement::getAsJsonObject).filter(row -> row.get("online").getAsBoolean())
                .map(row -> row.get("name").getAsString()).toList();
        assertEquals(names.stream().sorted(String.CASE_INSENSITIVE_ORDER).toList(), names, "and keep their place");
        assertTrue(names.size() >= 2);

        browser.post("/api/onboarding/choose", Map.of("id", away.id()));
        String secret = browser.post("/api/onboarding/choose", Map.of("id", owner.id())).json().get("secret").getAsString();
        assertEquals(secret, browser.get("/api/onboarding").json().getAsJsonObject("visit").getAsJsonObject("player")
                .get("secret").getAsString(), "reloading the page shows the same key");
        assertTrue(staff.roleOf(owner.id()).isEmpty(), "choosing alone gives nobody a role");

        assertEquals("invalid_request", browser.post("/api/onboarding/password", Map.of("password", "Minecraft2024!")).code());
        assertEquals(200, browser.post("/api/onboarding/password", Map.of("password", TestAccounts.PASSWORD)).status());
        assertEquals("invalid_code", browser.post("/api/onboarding/complete",
                Map.of("password", TestAccounts.PASSWORD, "code", "abcdef")).code());
        assertTrue(staff.roleOf(owner.id()).isEmpty());

        ConsoleHttp.Response done = browser.post("/api/onboarding/complete",
                Map.of("password", TestAccounts.PASSWORD, "code", TestAccounts.code(secret, 0)));
        assertEquals(200, done.status(), done.body().toString());
        assertEquals(10, done.json().getAsJsonArray("backupCodes").size());
        assertTrue(done.json().getAsJsonObject("me").get("owner").getAsBoolean());
        assertEquals(owner.name(), browser.get("/api/me").json().get("name").getAsString(), "logged in at once");
        assertTrue(staff.roleOf(owner.id()).map(Role::owner).orElse(false));
        assertTrue(staff.roleOf(away.id()).isEmpty());

        assertFalse(browser.get("/api/onboarding").json().get("open").getAsBoolean());
        assertEquals("onboarding_ended", other.get("/api/onboarding/players").code(), "every visit is over");
        assertEquals("onboarding_ended", other.post("/api/onboarding/enter", Map.of("code", code)).code());

        assertEquals("TEAM", browser.get("/api/onboarding/progress").json().get("next").getAsString());
        rolesFrom("NODES");
        TestPlayer moderator = player("Mod");
        long role = roles.findByName(TestRoles.MODERATOR.name()).orElseThrow().id();
        Map<String, Object> team = Map.of("source", "CONSOLE",
                "people", List.of(Map.of("id", moderator.id(), "roleId", role)));
        assertEquals("code_required", browser.post("/api/onboarding/team", team).code());
        ConsoleHttp.Response saved = browser.post("/api/onboarding/team", team, TestAccounts.code(secret, 1));
        assertEquals(200, saved.status(), saved.body().toString());
        assertEquals(TestRoles.MODERATOR.name(), staff.roleOf(moderator.id()).orElseThrow().name());
        assertEquals("CONSOLE", browser.get("/api/roles").json().get("source").getAsString());
        assertEquals("RULES", browser.put("/api/onboarding/progress", Map.of("next", "RULES")).json().get("next").getAsString());
        assertEquals("DONE", browser.put("/api/onboarding/progress", Map.of("next", "DONE")).json().get("next").getAsString());
    }

    /** Whoever sets up Argos often has * in game, and joins before they are Manager. */
    @Test
    void theRoleSomeoneHasInGameIsNotAskedForOnceTheyAreManager() throws Exception {
        rolesFrom("NODES");
        TestPlayer owner = player("Own");
        sync.reported(owner.id(), owner.name(), List.of(), true, true, "proxy", Instant.now());
        assertEquals(TestRoles.ADMIN.name(), sync.request(owner.id()).orElseThrow().role());

        ConsoleHttp browser = entered();
        String secret = browser.post("/api/onboarding/choose", Map.of("id", owner.id())).json().get("secret").getAsString();
        assertEquals(200, browser.post("/api/onboarding/complete",
                Map.of("password", TestAccounts.PASSWORD, "code", TestAccounts.code(secret, 0))).status());
        assertTrue(staffRow(browser, owner).get("request").isJsonNull());

        sync.reported(owner.id(), owner.name(), List.of(), true, true, "proxy", Instant.now());
        assertTrue(staffRow(browser, owner).get("request").isJsonNull(), "nor when they join again");
        assertTrue(staffRow(browser, owner).getAsJsonObject("role").get("owner").getAsBoolean());
    }

    private static JsonObject staffRow(ConsoleHttp browser, TestPlayer player) throws Exception {
        return browser.get("/api/staff").body().getAsJsonArray().asList().stream().map(JsonElement::getAsJsonObject)
                .filter(row -> row.get("id").getAsString().equals(player.id().toString())).findFirst().orElseThrow();
    }

    @Test
    void aServerThatNeverConnectedCanBeTakenBack() throws Exception {
        ConsoleHttp browser = entered();
        String name = "typo-" + UUID.randomUUID().toString().substring(0, 8);
        String first = browser.post("/api/onboarding/servers", Map.of("name", name, "role", "AGENT")).json()
                .get("token").getAsString();
        assertEquals("invalid_request", browser.post("/api/onboarding/servers", Map.of("name", name, "role", "AGENT")).code());

        String second = browser.post("/api/onboarding/servers/token", Map.of("name", name)).json().get("token").getAsString();
        assertFalse(first.equals(second));
        assertEquals(200, browser.post("/api/onboarding/servers/remove", Map.of("name", name)).status());
        assertEquals("not_found", browser.post("/api/onboarding/servers/remove", Map.of("name", name)).code());
        assertEquals(200, browser.post("/api/onboarding/servers", Map.of("name", name, "role", "GATEWAY")).status(),
                "the name is free again");
        browser.post("/api/onboarding/servers/remove", Map.of("name", name));
    }

    @Test
    void closedAsSoonAsAManagerHasAccess() throws Exception {
        ConsoleHttp browser = entered();
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        accounts.createActive(manager.id());

        assertFalse(browser.get("/api/onboarding").json().get("open").getAsBoolean());
        assertEquals("onboarding_ended", browser.get("/api/onboarding/servers").code());
        assertEquals("onboarding_ended", browser.post("/api/onboarding/choose", Map.of("id", player("Own").id())).code());
        assertEquals("onboarding_ended", new ConsoleHttp(port).post("/api/onboarding/enter", Map.of("code", code)).code());
    }

    @Test
    void playersWithAnAccountAreRefused() throws Exception {
        ConsoleHttp browser = entered();
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        accounts.createActive(moderator.id());

        assertTrue(browser.get("/api/onboarding/players?q=" + moderator.name()).body().getAsJsonArray().get(0)
                .getAsJsonObject().get("hasAccount").getAsBoolean());
        assertEquals("invalid_request", browser.post("/api/onboarding/choose", Map.of("id", moderator.id())).code());
        assertEquals("unknown_player", browser.post("/api/onboarding/choose", Map.of("id", UUID.randomUUID())).code());
        assertEquals("invalid_request", browser.post("/api/onboarding/complete",
                Map.of("password", TestAccounts.PASSWORD, "code", "123456")).code(), "nobody chosen");
    }

    @Test
    void guessingTheCodeIsSlowedDown() {
        for (int i = 0; i < 20; i++) {
            RequestException wrong = assertThrows(RequestException.class, () -> onboarding.enter("wrong", "203.0.113.77"));
            assertEquals(ConsoleErrors.INVALID_CODE, wrong.code());
        }
        RequestException refused = assertThrows(RequestException.class, () -> onboarding.enter(code, "203.0.113.77"));
        assertEquals(ConsoleErrors.THROTTLED, refused.code());
    }

    @Test
    void theStepsAfterTheAccountAreForManagers() throws Exception {
        assertEquals(401, new ConsoleHttp(port).get("/api/onboarding/progress").status());
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        byte[] secret = accounts.createActive(moderator.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        login(browser, moderator.name(), TestAccounts.code(secret, 0));
        assertEquals("no_permission", browser.get("/api/onboarding/progress").code());
        assertEquals("no_permission", browser.put("/api/onboarding/progress", Map.of("next", "DONE")).code());
        assertEquals("no_permission", browser.post("/api/onboarding/team", Map.of("source", "CONSOLE"),
                TestAccounts.code(secret, 1)).code());
    }

    @Test
    void nothingIsLeftWithoutTheOnboarding() throws Exception {
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        byte[] secret = accounts.createActive(manager.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        login(browser, manager.name(), TestAccounts.code(secret, 0));
        assertEquals("DONE", browser.get("/api/onboarding/progress").json().get("next").getAsString());

        // Roles from nodes and people with roles from the Console contradict each other, so neither is saved.
        TestPlayer moderator = player("Mod");
        long role = roles.findByName(TestRoles.MODERATOR.name()).orElseThrow().id();
        assertEquals("invalid_request", browser.post("/api/onboarding/team", Map.of("source", "NODES",
                "people", List.of(Map.of("id", moderator.id(), "roleId", role))), TestAccounts.code(secret, 1)).code());
        assertEquals("CONSOLE", browser.get("/api/roles").json().get("source").getAsString());
    }

    private ConsoleHttp entered() throws Exception {
        ConsoleHttp browser = new ConsoleHttp(port);
        assertEquals(200, browser.post("/api/onboarding/enter", Map.of("code", code)).status());
        return browser;
    }

    private static JsonObject server(ConsoleHttp browser, String name) throws Exception {
        for (var server : browser.get("/api/onboarding/servers").json().getAsJsonArray("servers")) {
            if (server.getAsJsonObject().get("name").getAsString().equals(name)) {
                return server.getAsJsonObject();
            }
        }
        throw new AssertionError("no server " + name);
    }

    private static void login(ConsoleHttp browser, String name, String code) throws Exception {
        String challenge = browser.post("/api/auth/login", Map.of("name", name, "password", TestAccounts.PASSWORD)).json()
                .get("challenge").getAsString();
        assertEquals(200, browser.post("/api/auth/code", Map.of("challenge", challenge, "code", code)).status());
    }
}
