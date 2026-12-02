package dev.argos.core.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.cases.CaseRepository;
import dev.argos.core.cases.CaseService;
import dev.argos.core.cases.Resolution;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.emergency.EmergencyMode;
import dev.argos.core.punishments.PunishmentService;
import dev.argos.core.punishments.PunishmentSource;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.TestRoles;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Discord webhooks: only Discord's addresses, the secret never shown again, and messages that ping nobody. */
class NotificationsTest extends CoreIntegrationTest {

    private static final String URL = "https://discord.com/api/webhooks/123456789012345678/"
            + "abcdefghijklmnopqrstuvwxyzABCDEF0123456789_-";

    @Autowired
    RecordingSender sender;

    @Autowired
    Notifications notifications;

    @Autowired
    CaseRepository cases;

    @Autowired
    CaseService service;

    @Autowired
    PunishmentService punishments;

    @Autowired
    EmergencyMode emergency;

    @Autowired
    TestAccounts accounts;

    @AfterEach
    void removeWebhooks() {
        jdbc.sql("DELETE FROM notification_webhooks").update();
        sender.nextError = null;
    }

    @Test
    void onlyDiscordWebhooksAreTakenAndTheSecretStaysHidden() throws Exception {
        Browser manager = loggedIn();

        for (String wrong : List.of("http://localhost:8080/api/webhooks/1/abc", "https://evil.example/api/webhooks/"
                + "123456789012345678/abcdefghijklmnopqrstuvwxyz", "https://discord.com.evil.example/api/webhooks/"
                + "123456789012345678/abcdefghijklmnopqrstuvwxyz")) {
            HttpResponse<String> refused = manager.send("POST", "/api/notifications",
                    "{\"name\":\"staff\",\"url\":\"" + wrong + "\",\"events\":[\"appeal\"]}");
            assertEquals(400, refused.statusCode(), wrong + " " + refused.body());
        }
        HttpResponse<String> created = manager.send("POST", "/api/notifications",
                "{\"name\":\"#staff\",\"url\":\"" + URL + "\",\"events\":[\"appeal\",\"critical_case\"]}");
        assertEquals(200, created.statusCode(), created.body());
        assertTrue(created.body().contains("Discord webhook 123456789012345678"), created.body());
        assertFalse(created.body().contains("abcdefghijklmnop"), "the token never comes back");
        assertFalse(jdbc.sql("SELECT url FROM notification_webhooks").query(String.class).single().contains("abcdef"),
                "the address is stored encrypted");
        assertEquals(0, jdbc.sql("SELECT count(*) FROM audit_log WHERE details::text LIKE '%abcdefghij%'")
                .query(Integer.class).single(), "nor is it in the audit log");
        assertEquals(403, loggedIn(TestRoles.ADMIN).send("GET", "/api/notifications", null).statusCode(),
                "only roles with notifications.manage see them");
    }

    @Test
    void eventsReachTheWebhooksThatChoseThemAndPingNobody() throws Exception {
        notifications.create(staffMember(TestRoles.MANAGER).id(), "staff", URL, List.of("appeal", "critical_case"));
        sender.sent.clear();

        notifications.panoptes("Spammer", "Links", "buy cheap coins", null);
        notifications.appeal("Banned_Bob", "ban", 42, false, "@everyone I did *nothing* wrong");
        awaitUntil(() -> !sender.sent.isEmpty());
        TestPlayer target = player("Crit");
        long caseId = cases.openOrCreate(target.id());
        assertTrue(cases.markCritical(caseId));
        assertFalse(cases.markCritical(caseId), "a case is announced as critical once");
        notifications.criticalCase(caseId, target.name(), 91);
        awaitUntil(() -> sender.sent.size() >= 2);

        JsonObject appeal = embed(sender.sent.get(0).message());
        assertEquals("New appeal", appeal.get("title").getAsString());
        assertTrue(appeal.get("description").getAsString().contains("\\@everyone"), "mentions are written out");
        assertTrue(appeal.get("description").getAsString().contains("\\*nothing\\*"), "formatting is written out");
        assertEquals(0, sender.sent.get(0).message().getAsJsonObject("allowed_mentions").getAsJsonArray("parse").size());
        JsonObject critical = embed(sender.sent.get(1).message());
        assertEquals("Critical case #" + caseId, critical.get("title").getAsString());
        assertTrue(critical.get("url").getAsString().endsWith("/cases/" + caseId));
        assertEquals(2, sender.sent.size(), "Panoptes was not chosen for this webhook");
        assertEquals(URL, sender.sent.get(0).url());
    }

    @Test
    void securityBansAndTheEmergencyModeAreTold() throws Exception {
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        notifications.create(manager.id(), "staff", URL, List.of("security_ban", "emergency"));
        sender.sent.clear();
        TestPlayer target = player("Sec");

        punishments.securityBan(manager.id(), target.id(), "Account *stolen*", PunishmentSource.CONSOLE);
        awaitUntil(() -> sender.sent.size() == 1);
        emergency.enable(manager.id(), "The Console is down");
        awaitUntil(() -> sender.sent.size() == 2);
        emergency.disable(manager.id());
        awaitUntil(() -> sender.sent.size() == 3);

        JsonObject ban = embed(sender.sent.get(0).message());
        assertEquals("New security ban", ban.get("title").getAsString());
        assertEquals("> Account \\*stolen\\*", ban.get("description").getAsString());
        assertEquals(target.name(), field(ban, "Player"));
        assertEquals(manager.name(), field(ban, "Banned by"));
        long caseId = cases.openCaseOf(target.id()).orElseThrow();
        assertTrue(ban.get("url").getAsString().endsWith("/cases/" + caseId));
        JsonObject on = embed(sender.sent.get(1).message());
        assertEquals("Emergency mode on", on.get("title").getAsString());
        assertEquals(manager.name(), field(on, "Switched on by"));
        assertTrue(field(on, "Ends").matches("<t:\\d+:f>"), field(on, "Ends"));
        JsonObject off = embed(sender.sent.get(2).message());
        assertEquals("Emergency mode off", off.get("title").getAsString());
        assertEquals(manager.name(), field(off, "Switched off by"));
    }

    @Test
    void aRefusedSecurityBanIsNotTold() throws Exception {
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        notifications.create(manager.id(), "staff", URL, List.of("security_ban", "appeal"));
        sender.sent.clear();
        TestPlayer target = player("Sec");
        punishments.securityBan(manager.id(), target.id(), "Stolen", PunishmentSource.CONSOLE);
        awaitUntil(() -> !sender.sent.isEmpty());
        sender.sent.clear();

        assertThrows(RequestException.class, () -> punishments.securityBan(manager.id(), target.id(), "Again",
                PunishmentSource.CONSOLE));

        // Messages go out in order, so the appeal comes after anything the refused ban would have sent.
        notifications.appeal("Banned_Bob", "ban", 42, false, "Please");
        awaitUntil(() -> !sender.sent.isEmpty());
        assertEquals("New appeal", embed(sender.sent.getFirst().message()).get("title").getAsString());
    }

    @Test
    void aPermanentBanThatWaitsForApprovalIsToldWithItsReasons() throws Exception {
        TestPlayer decider = staffMember(needsApproval());
        notifications.create(decider.id(), "staff", URL, List.of("approval"));
        sender.sent.clear();
        TestPlayer target = player("Alt");
        long caseId = cases.openOrCreate(target.id());
        service.assign(caseId, decider.id(), decider.id());

        service.decide(caseId, decider.id(), Resolution.JUSTIFIED, List.of("ban_evasion"), false, "Same account");

        awaitUntil(() -> !sender.sent.isEmpty());
        JsonObject approval = embed(sender.sent.getFirst().message());
        assertEquals("Permanent ban to review: case #" + caseId, approval.get("title").getAsString());
        assertEquals("> Same account", approval.get("description").getAsString());
        assertEquals(target.name(), field(approval, "Player"));
        assertEquals(decider.name(), field(approval, "Verdict by"));
        assertEquals(jdbc.sql("SELECT name FROM punishment_reasons WHERE code = 'ban_evasion'").query(String.class)
                .single(), field(approval, "Reasons"), "the name, not the code");
    }

    private Role needsApproval() {
        long id = jdbc.sql("""
                INSERT INTO staff_roles (name, rank, permissions, second_approval)
                VALUES (?, ?, '{cases.view,cases.take,cases.decide,cases.assign,punish.permanent}', true) RETURNING id
                """)
                .params("Test " + UUID.randomUUID().toString().substring(0, 8),
                        -5_000_000 - ThreadLocalRandom.current().nextInt(1_000_000))
                .query(Long.class)
                .single();
        return roles.find(id).orElseThrow();
    }

    private static String field(JsonObject embed, String name) {
        return embed.getAsJsonArray("fields").asList().stream().map(JsonElement::getAsJsonObject)
                .filter(field -> field.get("name").getAsString().equals(name)).findFirst().orElseThrow()
                .get("value").getAsString();
    }

    @Test
    void aFailedTestShowsAtTheWebhook() throws Exception {
        Browser manager = loggedIn();
        long id = notifications.create(staffMember(TestRoles.MANAGER).id(), "staff", URL, List.of("panoptes"));
        sender.nextError = "Discord does not know this webhook any more (HTTP 404)";

        HttpResponse<String> test = manager.send("POST", "/api/notifications/" + id + "/test", "{}");

        assertTrue(test.body().contains("\"sent\":false"), test.body());
        assertTrue(manager.send("GET", "/api/notifications", null).body().contains("does not know this webhook"));
    }

    private static JsonObject embed(JsonObject message) {
        return message.getAsJsonArray("embeds").get(0).getAsJsonObject();
    }

    private Browser loggedIn() throws Exception {
        return loggedIn(TestRoles.MANAGER);
    }

    private Browser loggedIn(dev.argos.core.staff.Role role) throws Exception {
        TestPlayer member = staffMember(role);
        byte[] secret = accounts.createActive(member.id());
        Browser browser = new Browser();
        HttpResponse<String> started = browser.send("POST", "/api/auth/login",
                "{\"name\":\"" + member.name() + "\",\"password\":\"" + TestAccounts.PASSWORD + "\"}");
        String challenge = com.google.gson.JsonParser.parseString(started.body()).getAsJsonObject().get("challenge")
                .getAsString();
        browser.send("POST", "/api/auth/code", "{\"challenge\":\"" + challenge + "\",\"code\":\""
                + TestAccounts.code(secret, 0) + "\"}");
        return browser;
    }

    /** A logged-in Console: keeps the cookie and sends the Console's header. */
    private final class Browser {

        private final HttpClient http = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

        HttpResponse<String> send(String method, String path, String json) throws Exception {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                    .header("X-Argos-Console", "1");
            if (json == null) {
                request.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                request.header("Content-Type", "application/json")
                        .method(method, HttpRequest.BodyPublishers.ofString(json));
            }
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
