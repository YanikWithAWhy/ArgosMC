package dev.argos.core.console.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.RecordingLogger;
import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.TestRoles;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.PanoptesPlayer;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.Topics;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Linked accounts in the Console and for Panoptes: who may see them, and that a join knows a banned partner. */
class LinkedAccountsTest extends CoreIntegrationTest {

    @Autowired
    TestAccounts accounts;

    @Test
    void onlyStaffWithThePermissionSeeLinkedAccountsAndEveryLookIsLogged() throws Exception {
        CoreClient gateway = connected(GATEWAY_TOKEN, ServerRole.GATEWAY);
        String ip = randomAddress();
        TestPlayer player = player("Lnk");
        TestPlayer partner = player("Lnk");
        login(gateway, partner, ip);
        login(gateway, player, ip);
        awaitUntil(() -> links(player.id()) == 1);

        Staff moderator = loggedIn(TestRoles.MODERATOR);
        assertEquals("no_permission", moderator.browser().get("/api/players/" + player.id() + "/links").code());

        Staff admin = loggedIn(TestRoles.ADMIN);
        ConsoleHttp.Response response = admin.browser().get("/api/players/" + player.id() + "/links");
        assertEquals(200, response.status(), response.body().toString());
        JsonArray linked = response.body().getAsJsonArray();
        assertEquals(1, linked.size());
        JsonObject link = linked.get(0).getAsJsonObject();
        assertEquals(partner.id().toString(), link.getAsJsonObject("account").get("id").getAsString());
        assertEquals("HIGH", link.get("strength").getAsString());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'view_links' AND actor_uuid = ?")
                .param(admin.member().id()).query(Integer.class).single());
    }

    @Test
    void aJoinBeforeTheLoginArrivesStillKnowsTheBannedPartner() throws Exception {
        CoreClient gateway = connected(GATEWAY_TOKEN, ServerRole.GATEWAY);
        List<PanoptesPlayer> received = new CopyOnWriteArrayList<>();
        CoreClient agent = client(AGENT_TOKEN, ServerRole.AGENT, new RecordingLogger());
        agent.onPush(Topics.PANOPTES_PLAYER, json -> received.add(Payloads.fromJson(json, PanoptesPlayer.class)));
        agent.start();
        awaitUntil(agent::isConnected);
        String ip = randomAddress();
        TestPlayer banned = player("Ban");
        TestPlayer evader = player("Eva");
        login(gateway, banned, ip);
        awaitUntil(() -> sessions(banned.id()) == 1);
        jdbc.sql("INSERT INTO punishments (target_uuid, type, justification, source) VALUES (?, 'BAN', 'test', 'CONSOLE')")
                .param(banned.id())
                .update();

        // The game server's batch first, as it may happen at a login.
        agent.send(Events.player(EventTypes.PLAYER_JOIN, evader.id(), evader.name(), null));
        Thread.sleep(1500);
        login(gateway, evader, ip);

        awaitUntil(() -> received.stream().anyMatch(player -> player.player().equals(evader.id())
                && player.facts() != null));
        PanoptesPlayer facts = received.stream().filter(player -> player.player().equals(evader.id())).findFirst()
                .orElseThrow();
        assertEquals(1, facts.facts().bannedLinks(), "the facts waited for the login and its links");
    }

    @Test
    void rulesAskForAtLeastOneBannedAccount() throws Exception {
        Staff manager = loggedIn(TestRoles.MANAGER);
        String name = "Evasion " + System.nanoTime();

        assertEquals("invalid_request", manager.browser().post("/api/panoptes/rules", rule(name, 0)).code());
        ConsoleHttp.Response saved = manager.browser().post("/api/panoptes/rules", rule(name, 2));
        assertEquals(200, saved.status(), saved.body().toString());
    }

    private static Map<String, Object> rule(String name, int count) {
        return Map.of("name", name, "triggers", List.of("join"), "testMode", true, "blocks",
                List.of(Map.of("if", Map.of("type", "banned_alt", "count", count),
                        "then", List.of(Map.of("do", Map.of("type", "notify"))))));
    }

    private static void login(CoreClient gateway, TestPlayer player, String ip) {
        JsonObject data = new JsonObject();
        data.addProperty("ip", ip);
        gateway.send(Events.player(EventTypes.SESSION_START, player.id(), player.name(), data));
    }

    /** A private address of this test's own, so no other test shares it. */
    private static String randomAddress() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return "10." + random.nextInt(256) + "." + random.nextInt(256) + "." + (1 + random.nextInt(254));
    }

    private int links(UUID player) {
        return jdbc.sql("SELECT count(*) FROM alt_links WHERE account_a = ? OR account_b = ?").params(player, player)
                .query(Integer.class).single();
    }

    private int sessions(UUID player) {
        return jdbc.sql("SELECT count(*) FROM sessions WHERE player_uuid = ?").param(player)
                .query(Integer.class).single();
    }

    private record Staff(TestPlayer member, ConsoleHttp browser) {
    }

    private Staff loggedIn(Role role) throws Exception {
        TestPlayer member = staffMember(role);
        byte[] secret = accounts.createActive(member.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        ConsoleHttp.Response started = browser.post("/api/auth/login", Map.of("name", member.name(),
                "password", TestAccounts.PASSWORD));
        assertEquals(200, started.status(), started.body().toString());
        ConsoleHttp.Response verified = browser.post("/api/auth/code", Map.of("challenge",
                started.json().get("challenge").getAsString(), "code", TestAccounts.code(secret, 0)));
        assertEquals(200, verified.status(), verified.body().toString());
        assertTrue(verified.status() == 200);
        return new Staff(member, browser);
    }
}
