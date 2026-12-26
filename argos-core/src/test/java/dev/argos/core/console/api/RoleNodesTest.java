package dev.argos.core.console.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.RecordingLogger;
import dev.argos.core.cli.CommandLineTools;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.transaction.support.TransactionTemplate;

/** Roles from permission nodes such as argos.role.moderator, reported by the proxy. */
class RoleNodesTest extends CoreIntegrationTest {

    @Autowired
    RoleSync sync;

    @Autowired
    TestAccounts accounts;

    @Autowired
    OnlinePlayers online;

    @Autowired
    CommandLineTools commandLine;

    @Autowired
    TransactionTemplate transactions;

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
    void whileSomeoneIsManagerNoOtherRoleIsAskedForOrGiven() throws Exception {
        rolesFrom("NODES");
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        byte[] secret = accounts.createActive(manager.id());
        ConsoleHttp browser = loggedIn(manager, secret);
        TestPlayer member = player("Star");
        report(member, true);
        assertEquals("Admin", staffRow(browser, member).getAsJsonObject("request").get("role").getAsString());

        String role = "/api/staff/" + member.id() + "/role";
        assertEquals(200, browser.put(role, Map.of("roleId", roles.owner().id()), freshCode(manager, secret)).status());
        assertTrue(staffRow(browser, member).get("request").isJsonNull());
        report(member, true);
        assertTrue(sync.request(member.id()).isEmpty());

        // One from before Argos cleared them, still open in someone's browser.
        jdbc.sql("INSERT INTO staff_role_requests (player_uuid, role_id, server) VALUES (?, ?, 'proxy')")
                .params(member.id(), role(TestRoles.ADMIN).id()).update();
        assertTrue(staffRow(browser, member).get("request").isJsonNull());
        assertEquals("invalid_request", browser.post(role + "-request/approve", null, freshCode(manager, secret)).code());
        assertEquals(Optional.of("Manager"), roleName(member), "accepting it would have made them Admin");
        report(member, true);
        assertTrue(sync.request(member.id()).isEmpty(), "the next report clears it");
    }

    @Test
    void anotherManagerTakesManagerAwayAndThenTheNodesCountAgain() throws Exception {
        rolesFrom("NODES");
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        byte[] secret = accounts.createActive(manager.id());
        ConsoleHttp browser = loggedIn(manager, secret);
        TestPlayer other = staffMember(TestRoles.MANAGER);
        List<RoleNodes> pushed = new CopyOnWriteArrayList<>();
        CoreClient proxy = client(GATEWAY_TOKEN, ServerRole.GATEWAY, new RecordingLogger());
        proxy.onPush(Topics.ROLE_NODES, json -> pushed.add(Payloads.fromJson(json, RoleNodes.class)));
        proxy.start();
        awaitUntil(() -> !pushed.isEmpty());
        assertFalse(pushed.getFirst().recheck());

        assertEquals("invalid_request", browser.delete("/api/staff/" + manager.id() + "/role", freshCode(manager, secret))
                .code(), "nobody takes their own role");
        assertEquals(200, browser.delete("/api/staff/" + other.id() + "/role", freshCode(manager, secret)).status());
        assertEquals(Optional.empty(), roleName(other));
        awaitUntil(() -> pushed.stream().anyMatch(RoleNodes::recheck));

        JsonObject everything = nodesData();
        everything.addProperty("wildcard", true);
        proxy.send(Events.player(EventTypes.STAFF_NODES, other.id(), other.name(), everything));
        awaitUntil(() -> sync.request(other.id()).isPresent());
        assertEquals("Admin", staffRow(browser, other).getAsJsonObject("request").get("role").getAsString());
        assertEquals(200, browser.post("/api/staff/" + other.id() + "/role-request/approve", null,
                freshCode(manager, secret)).status());
        assertEquals(Optional.of("Admin"), roleName(other));
    }

    @Test
    void theTeamIsListedByRankWithOrWithoutAnAccount() throws Exception {
        rolesFrom("NODES");
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        ConsoleHttp browser = loggedIn(manager, accounts.createActive(manager.id()));
        TestPlayer supporter = staffMember(TestRoles.SUPPORTER);
        accounts.createActive(supporter.id());
        TestPlayer newManager = staffMember(TestRoles.MANAGER);
        TestPlayer asking = player("Star");
        report(asking, true);

        List<String> listed = browser.get("/api/staff").body().getAsJsonArray().asList().stream()
                .map(row -> row.getAsJsonObject().get("id").getAsString()).toList();
        int waiting = listed.indexOf(asking.id().toString());
        int withoutAccount = listed.indexOf(newManager.id().toString());
        assertTrue(waiting < withoutAccount, "whoever waits for an answer comes first");
        assertTrue(withoutAccount < listed.indexOf(supporter.id().toString()), "then the highest role");
    }

    @Test
    void neitherNodesNorTheCommandLineTakeManagerAway() {
        rolesFrom("NODES");
        TestPlayer manager = staffMember(TestRoles.MANAGER);

        report(manager, false);
        report(manager, false, role(TestRoles.SUPPORTER));
        assertEquals(Optional.of("Manager"), roleName(manager));

        String[] remove = {"--remove-role=" + manager.name()};
        String[] lower = {"--set-role=" + manager.name(), "--role=admin"};
        for (String[] line : List.of(remove, lower)) {
            String refused = assertThrows(IllegalArgumentException.class,
                    () -> commandLine.run(new DefaultApplicationArguments(line))).getMessage();
            assertTrue(refused.contains("Only another Manager"), refused);
        }
        assertEquals(Optional.of("Manager"), roleName(manager));
    }

    @Test
    void whoeverBecomesManagerDuringAReportStaysManager() throws Exception {
        TestPlayer lowered = staffMember(TestRoles.MODERATOR);
        TestPlayer removed = staffMember(TestRoles.MODERATOR);
        List<CompletableFuture<Boolean>> reports = transactions.execute(status -> {
            staff.assign(lowered.id(), roles.owner());
            staff.assign(removed.id(), roles.owner());
            // Not committed yet: both wait for it, having read the old role.
            List<CompletableFuture<Boolean>> waiting = List.of(
                    CompletableFuture.supplyAsync(() -> staff.assignUnlessOwner(lowered.id(), role(TestRoles.SUPPORTER))),
                    CompletableFuture.supplyAsync(() -> staff.revokeUnlessOwner(removed.id())));
            untilBothWait();
            return waiting;
        });
        assertFalse(reports.get(0).get(10, TimeUnit.SECONDS), "a lower role");
        assertFalse(reports.get(1).get(10, TimeUnit.SECONDS), "no role");
        assertEquals(Optional.of("Manager"), roleName(lowered));
        assertEquals(Optional.of("Manager"), roleName(removed));

        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        assertTrue(staff.assignUnlessOwner(moderator.id(), role(TestRoles.SUPPORTER)));
        assertEquals(Optional.of("Supporter"), roleName(moderator));
        assertTrue(staff.revokeUnlessOwner(moderator.id()));
        assertEquals(Optional.empty(), roleName(moderator));
    }

    private void untilBothWait() {
        try {
            awaitUntil(() -> jdbc.sql("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'")
                    .query(Integer.class).single() >= 2);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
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

    private ConsoleHttp loggedIn(TestPlayer player, byte[] secret) throws Exception {
        ConsoleHttp browser = new ConsoleHttp(port);
        assertEquals(200, browser.post("/api/auth/code", Map.of("challenge", login(browser, player.name()).json()
                .get("challenge").getAsString(), "code", TestAccounts.code(secret, 0))).status());
        return browser;
    }

    /** Every code works once; a test needs more than there are in its few seconds. */
    private String freshCode(TestPlayer player, byte[] secret) {
        jdbc.sql("UPDATE console_accounts SET totp_last_step = 0 WHERE staff_uuid = ?").param(player.id()).update();
        return TestAccounts.code(secret, 0);
    }

    private static JsonObject staffRow(ConsoleHttp browser, TestPlayer player) throws Exception {
        return browser.get("/api/staff").body().getAsJsonArray().asList().stream().map(JsonElement::getAsJsonObject)
                .filter(row -> row.get("id").getAsString().equals(player.id().toString())).findFirst().orElseThrow();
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
    void theServersCheckAgainOnlyOnceTheNewSourceIsSaved() throws Exception {
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        List<RoleNodes> pushed = new CopyOnWriteArrayList<>();
        CoreClient proxy = client(GATEWAY_TOKEN, ServerRole.GATEWAY, new RecordingLogger());
        proxy.onPush(Topics.ROLE_NODES, json -> pushed.add(Payloads.fromJson(json, RoleNodes.class)));
        proxy.start();
        awaitUntil(() -> !pushed.isEmpty());

        transactions.executeWithoutResult(status -> {
            sync.switchSource(manager.id(), dev.argos.core.staff.RoleSettings.Source.NODES);
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            assertTrue(pushed.stream().noneMatch(RoleNodes::recheck),
                    "what they report before it is saved is ignored, and an unchanged result only repeated hourly");
        });
        awaitUntil(() -> pushed.stream().anyMatch(push -> push.recheck() && push.active()));
    }

    @Test
    void theProbeAndDuplicateNodesAreRefused() throws Exception {
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        byte[] secret = accounts.createActive(manager.id());
        ConsoleHttp browser = loggedIn(manager, secret);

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
