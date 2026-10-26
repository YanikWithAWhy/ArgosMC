package dev.argos.core.console.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.RecordingLogger;
import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.RoleSync;
import dev.argos.core.staff.TestRoles;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.RoleNodes;
import dev.argos.protocol.rpc.Topics;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Roles from permission nodes such as argos.role.moderator, reported by the proxy. */
class RoleNodesTest extends CoreIntegrationTest {

    @Autowired
    RoleSync sync;

    @Autowired
    TestAccounts accounts;

    @Autowired
    OnlinePlayers online;

    private Role role(Role template) {
        return roles.findByName(template.name()).orElseThrow();
    }

    private void report(TestPlayer player, boolean wildcard, Role... has) {
        sync.reported(player.id(), player.name(), java.util.Arrays.stream(has).map(Role::id).toList(), wildcard, true,
                "proxy", Instant.now());
    }

    private Optional<String> roleName(TestPlayer player) {
        return staff.roleOf(player.id()).map(Role::name);
    }

    @Test
    void lowerRolesAndNoneTakeEffectAtOnce() {
        rolesFrom("NODES");
        TestPlayer member = staffMember(TestRoles.SENIOR_MODERATOR);

        report(member, false, role(TestRoles.MODERATOR), role(TestRoles.SUPPORTER));
        assertEquals(Optional.of("Moderator"), roleName(member), "the highest of the nodes counts");

        report(member, false);
        assertEquals(Optional.empty(), roleName(member));
    }

    @Test
    void higherRolesWaitForAManagerAndADeclineIsNotAskedAgain() {
        rolesFrom("NODES");
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        TestPlayer member = player("Nod");

        report(member, false, role(TestRoles.MODERATOR));
        assertEquals(Optional.empty(), roleName(member), "a first role is an upgrade too");
        assertEquals("PENDING", sync.request(member.id()).orElseThrow().status());

        sync.approve(manager.id(), member.id());
        assertEquals(Optional.of("Moderator"), roleName(member));
        assertTrue(sync.request(member.id()).isEmpty());

        report(member, false, role(TestRoles.ADMIN));
        sync.decline(manager.id(), member.id());
        report(member, false, role(TestRoles.ADMIN));
        assertEquals("DECLINED", sync.request(member.id()).orElseThrow().status(), "not asked again");
        assertEquals(Optional.of("Moderator"), roleName(member));

        report(member, false, role(TestRoles.MODERATOR));
        assertTrue(sync.request(member.id()).isEmpty(), "the node is gone, and so is the declined request");
    }

    @Test
    void aWildcardAsksForTheHighestRoleAndManagersAreLeftAlone() {
        rolesFrom("NODES");
        TestPlayer member = staffMember(TestRoles.MODERATOR);
        TestPlayer manager = staffMember(TestRoles.MANAGER);

        report(member, true);
        report(manager, true);

        assertEquals(Optional.of("Moderator"), roleName(member), "a higher role still waits for a Manager");
        assertEquals("Admin", sync.request(member.id()).orElseThrow().role(),
                "whoever has * has every role node, so the highest one counts");
        assertEquals(Optional.of("Manager"), roleName(manager), "Manager never comes from or goes with a node");
    }

    @Test
    void reportsCountOnlyWithRolesFromNodes() {
        rolesFrom("CONSOLE");
        TestPlayer member = staffMember(TestRoles.MODERATOR);

        report(member, false);

        assertEquals(Optional.of("Moderator"), roleName(member));
    }

    @Test
    void theConsoleWantsTheRoleConfirmedInGame() throws Exception {
        rolesFrom("NODES");
        TestPlayer member = staffMember(TestRoles.MODERATOR);
        byte[] secret = accounts.createActive(member.id());

        ConsoleHttp browser = new ConsoleHttp(port);
        assertEquals("confirm_in_game", login(browser, member.name()).code(), "never confirmed");

        report(member, false, role(TestRoles.MODERATOR));
        assertEquals(200, login(browser, member.name()).status());

        jdbc.sql("UPDATE staff SET confirmed_at = now() - interval '25 hours' WHERE uuid = ?").param(member.id())
                .update();
        assertEquals("confirm_in_game", login(new ConsoleHttp(port), member.name()).code(), "confirmed too long ago");
        jdbc.sql("INSERT INTO core_settings (key, value) VALUES ('console_game_check', '{\"enabled\": false}') "
                + "ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value").update();
        try {
            assertEquals(200, login(new ConsoleHttp(port), member.name()).status(), "without the game check");
        } finally {
            jdbc.sql("DELETE FROM core_settings WHERE key = 'console_game_check'").update();
        }
        assertTrue(secret.length > 0);
    }

    private static ConsoleHttp.Response login(ConsoleHttp browser, String name) throws Exception {
        return browser.post("/api/auth/login", Map.of("name", name, "password", TestAccounts.PASSWORD));
    }

    @Test
    void switchingToNodesLocksOutStaffWhoAreOffline() {
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        TestPlayer away = staffMember(TestRoles.MODERATOR);
        TestPlayer here = staffMember(TestRoles.MODERATOR);
        Instant now = Instant.now();
        jdbc.sql("UPDATE staff SET confirmed_at = now() WHERE uuid IN (?, ?)").params(away.id(), here.id()).update();
        online.online(here.id());

        sync.switchSource(manager.id(), dev.argos.core.staff.RoleSettings.Source.NODES);

        assertFalse(sync.confirmed(away.id(), role(TestRoles.MODERATOR), now), "until they join once");
        assertTrue(sync.confirmed(here.id(), role(TestRoles.MODERATOR), now));
        assertEquals(Optional.of("Moderator"), roleName(away), "the role itself stays until the proxy checks");

        report(here, false, role(TestRoles.ADMIN));
        sync.switchSource(manager.id(), dev.argos.core.staff.RoleSettings.Source.CONSOLE);
        assertEquals(Optional.of("Moderator"), roleName(here), "roles carry over as they are");
        assertTrue(sync.request(here.id()).isEmpty(), "requests are dropped");
        online.offline(here.id());
    }

    @Test
    void theProbeAndDuplicateNodesAreRefused() throws Exception {
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        byte[] secret = accounts.createActive(manager.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        browser.post("/api/auth/code", Map.of("challenge", login(browser, manager.name()).json().get("challenge")
                .getAsString(), "code", TestAccounts.code(secret, 0)));

        String code = TestAccounts.code(secret, 1);
        ConsoleHttp.Response probe = browser.post("/api/roles", Map.of("name", "Probe role", "permissions", List.of(),
                "node", "wildcard-probe"), code);
        assertEquals(400, probe.status(), probe.body().toString());
        assertTrue(probe.body().toString().contains("reserved"));
        ConsoleHttp.Response taken = browser.post("/api/roles", Map.of("name", "Second mod", "permissions", List.of(),
                "node", RoleNodes.PREFIX + "moderator"), code);
        assertTrue(taken.body().toString().contains("already uses"), taken.body().toString());
    }

    @Test
    void onlyLoginServersReportAndTheyGetTheNodes() throws Exception {
        rolesFrom("NODES");
        TestPlayer member = staffMember(TestRoles.SUPPORTER);
        AtomicReference<RoleNodes> nodes = new AtomicReference<>();
        CoreClient proxy = client(GATEWAY_TOKEN, ServerRole.GATEWAY, new RecordingLogger());
        proxy.onPush(Topics.ROLE_NODES, json -> nodes.set(Payloads.fromJson(json, RoleNodes.class)));
        proxy.start();
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        awaitUntil(() -> nodes.get() != null);

        assertTrue(nodes.get().active());
        assertEquals(RoleNodes.PREFIX + RoleSync.PROBE, nodes.get().probe());
        assertTrue(nodes.get().roles().stream().anyMatch(node -> node.node().equals(RoleNodes.PREFIX + "moderator")));
        assertTrue(nodes.get().staff().contains(member.id()));

        agent.send(Events.player(EventTypes.STAFF_NODES, member.id(), member.name(), nodesData()));
        awaitUntil(() -> jdbc.sql("SELECT count(*) FROM events WHERE player_uuid = ? AND type = 'staff_nodes'")
                .param(member.id()).query(Integer.class).single() == 1);
        assertEquals(Optional.of("Supporter"), roleName(member), "a game server behind the proxy has no say");

        proxy.send(Events.player(EventTypes.STAFF_NODES, member.id(), member.name(), nodesData()));
        awaitUntil(() -> staff.roleOf(member.id()).isEmpty());
    }

    private static JsonObject nodesData() {
        JsonObject data = new JsonObject();
        data.add("roles", new JsonArray());
        data.addProperty("wildcard", false);
        data.addProperty("online", true);
        return data;
    }
}
