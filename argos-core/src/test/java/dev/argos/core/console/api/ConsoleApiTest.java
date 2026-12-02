package dev.argos.core.console.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.RecordingLogger;
import dev.argos.core.cases.CaseRepository;
import dev.argos.core.console.auth.ConsoleAuth;
import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.staff.TestRoles;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.ConsoleConfirmPrompt;
import dev.argos.protocol.rpc.ConsoleConfirmRequest;
import dev.argos.protocol.rpc.ConsoleConfirmResult;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.Topics;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The Console API over HTTP, as the browser uses it. */
class ConsoleApiTest extends CoreIntegrationTest {

    @Autowired
    TestAccounts accounts;

    @Autowired
    ConsoleAuth auth;

    @Autowired
    OnlinePlayers online;

    @Autowired
    CaseRepository cases;

    @Autowired
    dev.argos.core.punishments.PunishmentService punishmentService;

    @Autowired
    dev.argos.core.cases.CaseService caseService;

    @Autowired
    dev.argos.core.audit.AuditLog auditLog;

    @Test
    void setupWaitsForApprovalThenLoginWorks() throws Exception {
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        byte[] adminSecret = accounts.createActive(manager.id());
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        online.online(moderator.id());

        String url = auth.setupLink(moderator.id()).url();
        String token = url.substring(url.indexOf('#') + 1);
        ConsoleHttp browser = new ConsoleHttp(port);
        ConsoleHttp.Response started = browser.post("/api/setup/start", Map.of("token", token));
        assertEquals(200, started.status(), started.body().toString());
        String secret = started.json().get("secret").getAsString();
        assertEquals(moderator.name(), started.json().get("name").getAsString());

        assertEquals(400, browser.post("/api/setup/password", Map.of("token", token, "password", "Minecraft2024!"))
                .status(), "refused before the authenticator app");
        assertEquals(200, browser.post("/api/setup/password", Map.of("token", token, "password", TestAccounts.PASSWORD))
                .status());
        assertEquals(404, browser.post("/api/setup/password", Map.of("token", "wrong", "password",
                TestAccounts.PASSWORD)).status(), "only with a setup link");
        assertEquals(400, browser.post("/api/setup/complete", Map.of("token", token, "password", "Minecraft2024!",
                "code", TestAccounts.code(secret, 0))).status());
        ConsoleHttp.Response done = browser.post("/api/setup/complete", Map.of("token", token,
                "password", TestAccounts.PASSWORD, "code", TestAccounts.code(secret, 0)));
        assertEquals(200, done.status(), done.body().toString());
        assertEquals("PENDING", done.json().get("status").getAsString());
        assertEquals(10, done.json().getAsJsonArray("backupCodes").size());
        assertEquals(404, browser.post("/api/setup/start", Map.of("token", token)).status(), "links work once");

        assertEquals("account_pending", browser.post("/api/auth/login",
                Map.of("name", moderator.name(), "password", TestAccounts.PASSWORD)).code());

        ConsoleHttp admin = new ConsoleHttp(port);
        login(admin, manager.name(), adminSecret);
        // Approving needs a code with the request, even right after logging in.
        assertEquals("code_required", admin.post("/api/staff/" + moderator.id() + "/approve", null).code());
        assertEquals(200, admin.post("/api/staff/" + moderator.id() + "/approve", null,
                TestAccounts.code(adminSecret, 1)).status());

        login(browser, moderator.name(), TestAccounts.code(secret, 1));
        ConsoleHttp.Response me = browser.get("/api/me");
        assertEquals("Moderator", me.json().get("role").getAsString());
        assertTrue(me.json().getAsJsonArray("permissions").contains(new JsonPrimitive("cases.decide")));
        assertFalse(me.json().getAsJsonArray("permissions").contains(new JsonPrimitive("staff.manage")));
        assertEquals("no_permission", browser.get("/api/staff").code());
    }

    @Test
    void requestsNeedTheConsoleHeaderAndALogin() throws Exception {
        assertEquals("forbidden_origin", new ConsoleHttp(port).withoutConsoleHeader().get("/api/me").code());
        ConsoleHttp.Response anonymous = new ConsoleHttp(port).get("/api/me");
        assertEquals(401, anonymous.status());

        HttpResponse<String> raw = new ConsoleHttp(port).raw("/api/me");
        assertTrue(raw.headers().firstValue("Content-Security-Policy").orElse("").contains("frame-ancestors 'none'"));
        assertEquals("no-store", raw.headers().firstValue("Cache-Control").orElse(""));
    }

    @Test
    void wrongNamesAndPasswordsLookAlikeAndGetThrottled() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        accounts.createActive(moderator.id());
        ConsoleHttp browser = new ConsoleHttp(port);

        ConsoleHttp.Response unknown = browser.post("/api/auth/login", Map.of("name", "nobody-" + moderator.name(),
                "password", "whatever-it-is"));
        ConsoleHttp.Response wrong = browser.post("/api/auth/login", Map.of("name", moderator.name(),
                "password", "whatever-it-is"));
        assertEquals(unknown.json(), wrong.json());
        for (int i = 0; i < 4; i++) {
            browser.post("/api/auth/login", Map.of("name", moderator.name(), "password", "still wrong " + i));
        }

        ConsoleHttp.Response throttled = browser.post("/api/auth/login", Map.of("name", moderator.name(),
                "password", TestAccounts.PASSWORD));
        assertEquals(429, throttled.status());
        assertEquals("throttled", throttled.code());
    }

    @Test
    void backupCodesWorkOnce() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        accounts.createActive(moderator.id());
        String code = accounts.backupCodes(moderator.id()).getFirst();

        login(new ConsoleHttp(port), moderator.name(), code);
        ConsoleHttp again = new ConsoleHttp(port);
        String challenge = again.post("/api/auth/login", Map.of("name", moderator.name(),
                "password", TestAccounts.PASSWORD)).json().get("challenge").getAsString();
        assertEquals("invalid_code", again.post("/api/auth/code", Map.of("challenge", challenge, "code", code)).code());
    }

    @Test
    void loginIsConfirmedByClickingTheNumberInGame() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        accounts.createActive(moderator.id());
        online.online(moderator.id());
        AtomicReference<ConsoleConfirmPrompt> prompt = new AtomicReference<>();
        CoreClient agent = client(AGENT_TOKEN, ServerRole.AGENT, new RecordingLogger());
        agent.onPush(Topics.CONSOLE_CONFIRM_PROMPT, json -> prompt.set(Payloads.fromJson(json, ConsoleConfirmPrompt.class)));
        agent.start();
        awaitUntil(agent::isConnected);
        ConsoleHttp browser = new ConsoleHttp(port);

        ConsoleHttp.Response started = browser.post("/api/auth/login", Map.of("name", moderator.name(),
                "password", TestAccounts.PASSWORD));
        assertTrue(started.json().get("inGameConfirmation").getAsBoolean());
        String challenge = started.json().get("challenge").getAsString();
        int number = browser.post("/api/auth/in-game", Map.of("challenge", challenge)).json().get("number").getAsInt();
        awaitUntil(() -> prompt.get() != null);
        assertTrue(number >= 1000 && number <= 9999, "a four-digit number to type");
        assertEquals(challenge, prompt.get().challenge());
        assertFalse(browser.post("/api/auth/in-game/status", Map.of("challenge", challenge)).json().get("done").getAsBoolean());

        onAgent(moderator);
        ConsoleConfirmResult result = agent.request(Actions.CONSOLE_CONFIRM, new ConsoleConfirmRequest(moderator.id(),
                challenge, number), ConsoleConfirmResult.class).get(10, TimeUnit.SECONDS);

        assertTrue(result.confirmed());
        assertTrue(browser.post("/api/auth/in-game/status", Map.of("challenge", challenge)).json().get("done").getAsBoolean());
        assertEquals(200, browser.get("/api/me").status());
    }

    @Test
    void wrongNumberInGameCancelsTheLogin() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        accounts.createActive(moderator.id());
        online.online(moderator.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        String challenge = browser.post("/api/auth/login", Map.of("name", moderator.name(),
                "password", TestAccounts.PASSWORD)).json().get("challenge").getAsString();
        int number = browser.post("/api/auth/in-game", Map.of("challenge", challenge)).json().get("number").getAsInt();

        assertFalse(auth.confirmInGame(moderator.id(), challenge, number == 9999 ? 9998 : number + 1));

        assertEquals(401, browser.post("/api/auth/in-game/status", Map.of("challenge", challenge)).status());
    }

    @Test
    void confirmationsInGameAreLimited() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        accounts.createActive(moderator.id());
        online.online(moderator.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        for (int i = 0; i < 3; i++) {
            String challenge = browser.post("/api/auth/login", Map.of("name", moderator.name(),
                    "password", TestAccounts.PASSWORD)).json().get("challenge").getAsString();
            assertEquals(200, browser.post("/api/auth/in-game", Map.of("challenge", challenge)).status());
        }
        String challenge = browser.post("/api/auth/login", Map.of("name", moderator.name(),
                "password", TestAccounts.PASSWORD)).json().get("challenge").getAsString();

        assertEquals("throttled", browser.post("/api/auth/in-game", Map.of("challenge", challenge)).code(),
                "a fourth prompt within 15 minutes is refused");
    }

    @Test
    void moderatorDecidesACaseAndMayCorrectIt() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        byte[] secret = accounts.createActive(moderator.id());
        TestPlayer target = player("Api");
        long caseId = cases.openOrCreate(target.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        login(browser, moderator.name(), secret);

        ConsoleHttp.Response queue = browser.get("/api/cases?view=all&q=" + target.name());
        assertEquals(caseId, queue.json().getAsJsonArray("items").get(0).getAsJsonObject().get("id").getAsLong());
        ConsoleHttp.Response detail = browser.get("/api/cases/" + caseId);
        assertEquals(target.name(), detail.json().getAsJsonObject("player").get("name").getAsString());

        assertEquals("no_permission", browser.post("/api/cases/" + caseId + "/verdict", Map.of("resolution", "UNCLEAR",
                "justification", "not taken yet")).code(), "only whoever took the case decides it");
        assertEquals(200, browser.post("/api/cases/" + caseId + "/assign", Map.of("assignee", moderator.id())).status());
        assertEquals("no_permission", browser.get("/api/cases/" + caseId + "/breakdown").code(),
                "Moderators see the priority, not the breakdown");
        ConsoleHttp.Response decided = browser.post("/api/cases/" + caseId + "/verdict", Map.of(
                "resolution", "JUSTIFIED", "reasons", List.of("spam"), "ipBan", false,
                "justification", "Spammed links in chat"));
        assertEquals(200, decided.status(), decided.body().toString());
        assertEquals("CLOSED", decided.json().getAsJsonObject("summary").get("status").getAsString());
        assertNotNull(decided.json().get("correctableUntil").getAsString());
        assertEquals(1, decided.json().getAsJsonArray("punishments").size());

        ConsoleHttp.Response reopened = browser.post("/api/cases/" + caseId + "/reopen", null);
        assertEquals("IN_PROGRESS", reopened.json().getAsJsonObject("summary").get("status").getAsString());
        assertTrue(reopened.json().getAsJsonArray("punishments").get(0).getAsJsonObject().get("revokedAt").isJsonPrimitive());
    }

    @Test
    void theChecksPageCountsFalseAlarms() throws Exception {
        TestPlayer supporter = staffMember(TestRoles.SUPPORTER);
        byte[] secret = accounts.createActive(supporter.id());
        TestPlayer target = player("Chk");
        long caseId = cases.openOrCreate(target.id());
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        JsonObject flag = new JsonObject();
        flag.addProperty("source", "argos");
        flag.addProperty("check", "Hitbox");
        flag.addProperty("count", 4);
        flag.addProperty("silent", true);
        agent.send(Events.player(EventTypes.FLAG, target.id(), target.name(), flag));
        awaitUntil(() -> jdbc.sql("SELECT count(*) FROM flags WHERE player_uuid = ?").param(target.id())
                .query(Integer.class).single() == 1);
        jdbc.sql("UPDATE cases SET status = 'CLOSED', resolution = 'UNJUSTIFIED', decided_at = now() WHERE id = ?")
                .param(caseId).update();
        ConsoleHttp browser = new ConsoleHttp(port);
        login(browser, supporter.name(), secret);

        ConsoleHttp.Response checks = browser.get("/api/checks");

        assertEquals(200, checks.status(), checks.body().toString());
        JsonObject hitbox = null;
        for (var element : checks.body().getAsJsonArray()) {
            JsonObject row = element.getAsJsonObject();
            if (row.get("source").getAsString().equals("argos") && row.get("check").getAsString().equals("Hitbox")) {
                hitbox = row;
            }
        }
        assertNotNull(hitbox, checks.body().toString());
        assertTrue(hitbox.get("silent").getAsBoolean());
        assertTrue(hitbox.get("unjustified").getAsInt() >= 1);
        assertEquals("COLLECTING", hitbox.get("verdict").getAsString(), "too few verdicts to tell");
    }

    @Test
    void supportersReadButDoNotDecide() throws Exception {
        TestPlayer supporter = staffMember(TestRoles.SUPPORTER);
        byte[] secret = accounts.createActive(supporter.id());
        TestPlayer target = player("Api");
        long caseId = cases.openOrCreate(target.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        login(browser, supporter.name(), secret);

        assertEquals(200, browser.get("/api/cases/" + caseId).status());
        assertEquals(200, browser.get("/api/players/" + target.id() + "/timeline").status());
        assertEquals("no_permission", browser.post("/api/cases/" + caseId + "/verdict", Map.of("resolution",
                "UNCLEAR", "justification", "no idea")).code());
        assertEquals("no_permission", browser.get("/api/players/" + target.id() + "/addresses").code());
    }

    @Test
    void adminsSeeAddressDetailsAndItIsLogged() throws Exception {
        TestPlayer admin = staffMember(TestRoles.ADMIN);
        byte[] secret = accounts.createActive(admin.id());
        TestPlayer target = player("Api");
        CoreClient gateway = connected(GATEWAY_TOKEN, ServerRole.GATEWAY);
        JsonObject session = new JsonObject();
        session.addProperty("ip", "192.0.2.77");
        gateway.send(Events.player(EventTypes.SESSION_START, target.id(), target.name(), session));
        awaitUntil(() -> jdbc.sql("SELECT count(*) FROM sessions WHERE player_uuid = ?").param(target.id())
                .query(Integer.class).single() == 1);
        ConsoleHttp browser = new ConsoleHttp(port);
        login(browser, admin.name(), secret);

        ConsoleHttp.Response addresses = browser.get("/api/players/" + target.id() + "/addresses");

        assertEquals(200, addresses.status(), addresses.body().toString());
        String hash = addresses.body().getAsJsonArray().get(0).getAsJsonObject().get("hash").getAsString();
        assertEquals(10, hash.length());
        assertFalse(addresses.body().toString().contains("192.0.2.77"));
        assertEquals(1, jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'view_addresses' AND target_uuid = ?")
                .param(target.id()).query(Integer.class).single());
    }

    @Test
    void onlyTheProxyTakesConsoleAccessAwayAndNeverFromManager() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        accounts.createActive(moderator.id());
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        accounts.createActive(manager.id());
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        CoreClient proxy = connected(GATEWAY_TOKEN, ServerRole.GATEWAY);

        JsonObject denied = new JsonObject();
        denied.addProperty("granted", false);
        agent.send(Events.player(EventTypes.CONSOLE_ACCESS, moderator.id(), moderator.name(), denied));
        agent.send(Events.player(EventTypes.SERVER_SWITCH, moderator.id(), moderator.name(), switchTo(false)));
        proxy.send(Events.player(EventTypes.SERVER_SWITCH, manager.id(), manager.name(), switchTo(false)));
        Thread.sleep(2_500);

        assertEquals("ACTIVE", accountStatus(moderator), "a game server behind the proxy cannot lock anyone");
        assertEquals("ACTIVE", accountStatus(manager), "Manager never comes from a node, so a node cannot take it away");

        proxy.send(Events.player(EventTypes.SERVER_SWITCH, moderator.id(), moderator.name(), switchTo(true)));
        Thread.sleep(1_500);
        assertEquals("ACTIVE", accountStatus(moderator), "with the permission nothing happens");
        proxy.send(Events.player(EventTypes.SERVER_SWITCH, moderator.id(), moderator.name(), switchTo(false)));
        awaitUntil(() -> "LOCKED".equals(accountStatus(moderator)));
    }

    /** A switch the proxy reports, with whether the player has {@code argos.console.access} there. */
    private static JsonObject switchTo(boolean consoleAccess) {
        JsonObject data = new JsonObject();
        data.addProperty("to", AGENT_SERVER);
        data.addProperty("consoleAccess", consoleAccess);
        return data;
    }

    @Test
    void losingTheRoleOrThePermissionEndsAccess() throws Exception {
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        byte[] secret = accounts.createActive(moderator.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        login(browser, moderator.name(), secret);

        CoreClient proxy = connected(GATEWAY_TOKEN, ServerRole.GATEWAY);
        proxy.send(Events.player(EventTypes.SERVER_SWITCH, moderator.id(), moderator.name(), switchTo(false)));
        awaitUntil(() -> "LOCKED".equals(accountStatus(moderator)));

        assertEquals(401, browser.get("/api/me").status());
        ConsoleHttp.Response locked = browser.post("/api/auth/login", Map.of("name", moderator.name(),
                "password", TestAccounts.PASSWORD));
        ConsoleHttp.Response wrong = browser.post("/api/auth/login", Map.of("name", moderator.name(),
                "password", "not the password"));
        assertEquals(401, locked.status());
        assertEquals(wrong.body(), locked.body(), "a locked account looks like a wrong password");
    }

    private void login(ConsoleHttp browser, String name, byte[] secret) throws Exception {
        login(browser, name, TestAccounts.code(secret, 0));
    }

    private void login(ConsoleHttp browser, String name, String code) throws Exception {
        ConsoleHttp.Response started = browser.post("/api/auth/login", Map.of("name", name,
                "password", TestAccounts.PASSWORD));
        assertEquals(200, started.status(), started.body().toString());
        ConsoleHttp.Response verified = browser.post("/api/auth/code", Map.of("challenge",
                started.json().get("challenge").getAsString(), "code", code));
        assertEquals(200, verified.status(), verified.body().toString());
    }

    @Test
    void adminsSeeWhatTheScoreIsMadeOf() throws Exception {
        TestPlayer admin = staffMember(TestRoles.ADMIN);
        byte[] secret = accounts.createActive(admin.id());
        TestPlayer target = player("Api");
        long caseId = cases.openOrCreate(target.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        login(browser, admin.name(), secret);

        ConsoleHttp.Response ofCase = browser.get("/api/cases/" + caseId + "/breakdown");
        ConsoleHttp.Response ofPlayer = browser.get("/api/players/" + target.id() + "/breakdown");

        assertFalse(ofCase.body().getAsJsonArray().isEmpty(), ofCase.body().toString());
        assertFalse(ofPlayer.body().getAsJsonArray().isEmpty(), ofPlayer.body().toString());
        assertEquals(2, jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'view_score_breakdown' AND target_uuid = ?")
                .param(target.id()).query(Integer.class).single(), "looking at the breakdown is logged");
    }

    @Test
    void theAuditLogNarrowsByEveryFilter() throws Exception {
        TestPlayer admin = staffMember(TestRoles.ADMIN);
        byte[] secret = accounts.createActive(admin.id());
        TestPlayer first = staffMember(TestRoles.MODERATOR);
        TestPlayer second = staffMember(TestRoles.MODERATOR);
        TestPlayer target = player("Aud");
        TestPlayer other = player("Aud");
        String marker = "marker-" + java.util.UUID.randomUUID().toString().substring(0, 8);
        long caseId = 900_000_000L + java.util.concurrent.ThreadLocalRandom.current().nextInt(1_000_000);
        auditLog.record(first.id(), "case_verdict", target.id(), details(marker, "case", caseId));
        auditLog.record(second.id(), "kick", other.id(), details(marker, null, 0));
        auditLog.record(null, "panoptes_punished", target.id(), details(marker, null, 0));
        JsonObject wave = details(marker, null, 0);
        com.google.gson.JsonArray cases = new com.google.gson.JsonArray();
        cases.add(caseId);
        wave.add("cases", cases);
        auditLog.record(first.id(), "ban_wave", null, wave);
        ConsoleHttp browser = new ConsoleHttp(port);
        login(browser, admin.name(), secret);

        assertEquals(4, auditCount(browser, "q=" + marker), "the text is found in the details");
        assertEquals(4, auditCount(browser, "q=" + marker.toUpperCase(java.util.Locale.ROOT)), "in any case");
        assertEquals(2, auditCount(browser, "q=" + marker + "&actor=" + first.id()));
        assertEquals(1, auditCount(browser, "q=" + marker + "&automatic=true"), "what Argos did by itself");
        assertEquals(3, auditCount(browser, "q=" + marker + "&actor=" + first.id() + "&actor=" + second.id()),
                "any of several staff members");
        assertEquals(2, auditCount(browser, "q=" + marker + "&actor=" + second.id() + "&automatic=true"),
                "a staff member or Argos itself");
        assertEquals(3, auditCount(browser, "q=" + marker + "&player=" + target.name() + "&player=" + other.name()));
        assertEquals(2, auditCount(browser, "case=" + caseId + "&case=" + (caseId + 1)), "any of several cases");
        assertEquals(2, auditCount(browser, "q=" + marker + "&player=" + target.name().toLowerCase(java.util.Locale.ROOT)));
        assertEquals(1, auditCount(browser, "q=" + marker + "&target=" + other.id()));
        assertEquals(2, auditCount(browser, "q=" + marker + "&actions=kick,panoptes_punished"));
        assertEquals(1, auditCount(browser, "q=" + marker + "&action=kick"));
        assertEquals(2, auditCount(browser, "case=" + caseId), "the case, also from a wave that lists it");
        assertEquals(0, auditCount(browser, "q=" + marker + "&from=" + java.time.Instant.now().plusSeconds(3600)));
        assertEquals(0, auditCount(browser, "q=" + marker + "&to=" + java.time.Instant.now().minusSeconds(3600)));
        assertEquals(4, auditCount(browser, "q=" + marker + "&from=" + java.time.Instant.now().minusSeconds(3600)));
        assertEquals("invalid_request", browser.get("/api/audit?from=yesterday").code());
        assertEquals(0, auditCount(browser, "player=" + "%25"), "a % in the name is taken literally");

        com.google.gson.JsonArray actors = browser.get("/api/audit/actors").body().getAsJsonArray();
        assertTrue(actors.toString().contains(first.id().toString()) && actors.toString().contains(second.id().toString()));
    }

    private static JsonObject details(String marker, String key, long value) {
        JsonObject details = new JsonObject();
        details.addProperty("note", marker);
        if (key != null) {
            details.addProperty(key, value);
        }
        return details;
    }

    private static int auditCount(ConsoleHttp browser, String query) throws Exception {
        ConsoleHttp.Response page = browser.get("/api/audit?" + query);
        assertEquals(200, page.status(), page.body().toString());
        return page.json().getAsJsonArray("entries").size();
    }

    @Test
    void theConsoleWeighsActionsByTheRulesOfTheOwnRole() throws Exception {
        long roleId = jdbc.sql("""
                INSERT INTO staff_roles (name, rank, permissions, rules) VALUES (?, ?, ?::text[], ?::jsonb) RETURNING id
                """)
                .params("Rules " + java.util.UUID.randomUUID().toString().substring(0, 8),
                        -3_000_000 - java.util.concurrent.ThreadLocalRandom.current().nextInt(100_000) * 10,
                        "{cases.view,cases.take,cases.decide,cases.correct_others}",
                        "{\"correctionMinutes\":12,\"correctOthers\":\"ANY\"}")
                .query(Long.class)
                .single();
        TestPlayer corrector = staffMember(roles.find(roleId).orElseThrow());
        byte[] secret = accounts.createActive(corrector.id());
        TestPlayer admin = staffMember(TestRoles.ADMIN);
        long caseId = cases.openOrCreate(player("Api").id());
        caseService.assign(caseId, admin.id(), admin.id());
        caseService.decide(caseId, admin.id(), dev.argos.core.cases.Resolution.UNCLEAR, List.of(), false,
                "nothing found");
        ConsoleHttp browser = new ConsoleHttp(port);
        login(browser, corrector.name(), secret);

        assertEquals(12, browser.get("/api/me").json().getAsJsonObject("rules").get("correctionMinutes").getAsInt(),
                "the session's role has the role's own rules");
        assertFalse(browser.get("/api/cases/" + caseId).json().get("correctableUntil").isJsonNull(),
                "a higher rank's verdict, where the rule says any rank");
    }

    @Test
    void onlyManagersManageStaff() throws Exception {
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        byte[] adminSecret = accounts.createActive(manager.id());
        TestPlayer admin = staffMember(TestRoles.ADMIN);
        byte[] secret = accounts.createActive(admin.id());
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        accounts.createActive(moderator.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        login(browser, admin.name(), secret);

        assertEquals("no_permission", browser.get("/api/staff").code());
        assertEquals("no_permission", browser.post("/api/staff/" + moderator.id() + "/lock",
                Map.of("reason", "left the team")).code());
        assertEquals("no_permission", browser.get("/api/roles").code());

        ConsoleHttp owner = new ConsoleHttp(port);
        login(owner, manager.name(), adminSecret);
        Map<String, String> reason = Map.of("reason", "left the team");
        assertEquals("code_required", owner.post("/api/staff/" + moderator.id() + "/lock", reason).code(),
                "a fresh login is not enough: every lock needs its own code");
        String used = TestAccounts.code(adminSecret, 0);
        assertEquals("invalid_code", owner.post("/api/staff/" + moderator.id() + "/lock", reason, used).code(),
                "the login code cannot be used again");
        assertEquals("ACTIVE", accountStatus(moderator));
        assertEquals(200, owner.post("/api/staff/" + moderator.id() + "/lock", reason, freshCode(manager, adminSecret)).status());
        assertEquals("LOCKED", accountStatus(moderator));
        assertEquals("code_required", owner.post("/api/staff/" + moderator.id() + "/unlock", null).code());
        assertEquals(200, owner.post("/api/staff/" + moderator.id() + "/unlock", null, freshCode(manager, adminSecret)).status());
        assertEquals("ACTIVE", accountStatus(moderator));
    }

    @Test
    void refusedActionsLeaveTheCodeUnused() throws Exception {
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        byte[] secret = accounts.createActive(manager.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        login(browser, manager.name(), secret);
        String code = freshCode(manager, secret);

        assertEquals("invalid_request", browser.post("/api/roles", Map.of("name", " ", "permissions", List.of()),
                code).code());
        assertEquals(200, browser.post("/api/roles", Map.of("name", "Unused " + manager.name(),
                "permissions", List.of()), code).status(), "the refused request did not use up the code");
    }

    @Test
    void managersCreateRolesWithChosenPermissions() throws Exception {
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        byte[] secret = accounts.createActive(manager.id());
        TestPlayer member = player("Role");
        ConsoleHttp browser = new ConsoleHttp(port);
        login(browser, manager.name(), secret);
        String name = "Trial " + member.name();

        ConsoleHttp.Response created = browser.post("/api/roles", Map.of("name", name,
                "permissions", List.of("cases.view", "alerts.reports")), freshCode(manager, secret));
        assertEquals(200, created.status(), created.body().toString());
        JsonObject role = roleNamed(created, name);
        long id = role.get("id").getAsLong();
        assertEquals(2, role.getAsJsonArray("permissions").size());
        String code = freshCode(manager, secret);
        assertEquals("invalid_request", browser.post("/api/roles", Map.of("name", name.toUpperCase(java.util.Locale.ROOT),
                "permissions", List.of()), code).code(), "names are unique");
        assertEquals("invalid_request", browser.put("/api/roles/" + id, Map.of("name", name,
                "permissions", List.of("staff.manage")), code).code(), "managing staff stays with Managers");
        long owner = roles.owner().id();
        assertEquals("invalid_request", browser.put("/api/roles/" + owner, Map.of("name", "Boss",
                "permissions", List.of()), code).code(), "the owner role is fixed");

        assertEquals("code_required", browser.post("/api/staff", Map.of("name", member.name(), "roleId", id)).code());
        assertEquals(200, browser.post("/api/staff", Map.of("name", member.name(), "roleId", id), code).status());
        assertEquals(name, staff.roleOf(member.id()).orElseThrow().name());
        assertEquals("invalid_request", browser.delete("/api/roles/" + id, freshCode(manager, secret)).code(),
                "roles in use stay");

        ConsoleHttp.Response updated = browser.put("/api/roles/" + id, Map.of("name", name,
                "permissions", List.of("cases.view", "cases.take")), freshCode(manager, secret));
        assertEquals(200, updated.status(), updated.body().toString());
        assertTrue(staff.roleOf(member.id()).orElseThrow().has(dev.argos.core.staff.Permission.CASES_TAKE));
        assertTrue(staff.active().stream().filter(s -> s.id().equals(member.id())).findFirst().orElseThrow()
                .has("cases.take"), "servers get the new permissions with the next sync");

        // New roles start at the bottom; put this one on top, below Manager.
        int rank = roleNamed(updated, name).get("rank").getAsInt();
        List<Long> order = new java.util.ArrayList<>(roles.all().stream().filter(r -> !r.owner()).map(r -> r.id())
                .filter(other -> other != id).toList());
        order.addFirst(id);
        assertEquals(200, browser.put("/api/roles/order", Map.of("ids", order), freshCode(manager, secret)).status());
        assertTrue(roles.find(id).orElseThrow().rank() > rank);
        assertEquals(id, roles.all().get(1).id(), "right below Manager");
        order.removeFirst();
        order.addLast(id);
        assertEquals(200, browser.put("/api/roles/order", Map.of("ids", order), freshCode(manager, secret)).status());
        assertEquals(rank, roles.find(id).orElseThrow().rank(), "and back to the bottom with its old rank");

        assertEquals(200, browser.delete("/api/staff/" + member.id() + "/role", freshCode(manager, secret)).status());
        assertEquals(200, browser.delete("/api/roles/" + id, freshCode(manager, secret)).status());
        assertTrue(roles.find(id).isEmpty());
        assertEquals(3, jdbc.sql("SELECT count(*) FROM audit_log WHERE action LIKE 'role_%' AND details->>'role' = ?")
                .param(name).query(Integer.class).single(), "created, updated, deleted");
        assertEquals(2, jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'roles_reordered' AND details::text LIKE ?")
                .param("%" + name + "%").query(Integer.class).single());
    }

    @Test
    void seniorModeratorsHandCasesToLowerRanks() throws Exception {
        TestPlayer senior = staffMember(TestRoles.SENIOR_MODERATOR);
        byte[] secret = accounts.createActive(senior.id());
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        byte[] moderatorSecret = accounts.createActive(moderator.id());
        TestPlayer admin = staffMember(TestRoles.ADMIN);
        TestPlayer target = player("Asgn");
        long caseId = cases.openOrCreate(target.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        login(browser, senior.name(), secret);

        ConsoleHttp.Response assignees = browser.get("/api/cases/" + caseId + "/assignees");
        assertEquals(200, assignees.status(), assignees.body().toString());
        String listed = assignees.body().toString();
        assertTrue(listed.contains(moderator.name()) && listed.contains(senior.name()), listed);
        assertFalse(listed.contains(admin.name()), "cases go to the same rank or below");

        assertEquals(200, browser.post("/api/cases/" + caseId + "/assign", Map.of("assignee", moderator.id())).status());
        assertEquals(moderator.id(), cases.find(caseId).orElseThrow().assignee());
        assertEquals("no_permission", browser.post("/api/cases/" + caseId + "/assign",
                Map.of("assignee", admin.id())).code());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'case_assigned' AND target_uuid = ?")
                .param(target.id()).query(Integer.class).single());

        ConsoleHttp mod = new ConsoleHttp(port);
        login(mod, moderator.name(), moderatorSecret);
        assertEquals("no_permission", mod.get("/api/cases/" + caseId + "/assignees").code());
        assertEquals("no_permission", mod.post("/api/cases/" + caseId + "/assign",
                Map.of("assignee", senior.id())).code(), "Moderators only take cases for themselves");
        assertEquals(200, mod.post("/api/cases/" + caseId + "/notes", Map.of("body", "Asked the reporter")).status());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'note_added' AND target_uuid = ?")
                .param(target.id()).query(Integer.class).single());
    }

    /** A code the account has not used yet, as if the app had just shown the next one. */
    private String freshCode(TestPlayer player, byte[] secret) {
        jdbc.sql("UPDATE console_accounts SET totp_last_step = 0 WHERE staff_uuid = ?").param(player.id()).update();
        return TestAccounts.code(secret, 0);
    }

    private static JsonObject roleNamed(ConsoleHttp.Response response, String name) {
        for (var element : response.json().getAsJsonArray("roles")) {
            if (element.getAsJsonObject().get("name").getAsString().equals(name)) {
                return element.getAsJsonObject();
            }
        }
        throw new AssertionError("No role " + name + " in " + response.body());
    }

    @Test
    void searchFindsCasesAndPlayers() throws Exception {
        TestPlayer supporter = staffMember(TestRoles.SUPPORTER);
        byte[] secret = accounts.createActive(supporter.id());
        TestPlayer target = player("Srch");
        long caseId = cases.openOrCreate(target.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        login(browser, supporter.name(), secret);

        ConsoleHttp.Response byName = browser.get("/api/search?q=" + target.name());
        ConsoleHttp.Response byNumber = browser.get("/api/search?q=%23" + caseId);

        assertEquals(target.name(), byName.json().getAsJsonArray("players").get(0).getAsJsonObject().get("name").getAsString());
        assertEquals(caseId, byName.json().getAsJsonArray("cases").get(0).getAsJsonObject().get("id").getAsLong());
        assertEquals(caseId, byNumber.json().getAsJsonArray("cases").get(0).getAsJsonObject().get("id").getAsLong());
    }

    @Test
    void banIdsFindTheirPunishmentWhateverTheFilter() throws Exception {
        TestPlayer senior = staffMember(TestRoles.SENIOR_MODERATOR);
        TestPlayer supporter = staffMember(TestRoles.SUPPORTER);
        byte[] secret = accounts.createActive(supporter.id());
        TestPlayer target = player("BanId");
        long id = punishmentService.securityBan(senior.id(), target.id(), "Testing the search",
                dev.argos.core.punishments.PunishmentSource.CONSOLE).id();
        ConsoleHttp browser = new ConsoleHttp(port);
        login(browser, supporter.name(), secret);

        ConsoleHttp.Response search = browser.get("/api/search?q=%23" + id);
        assertEquals(id, search.json().getAsJsonArray("punishments").get(0).getAsJsonObject().get("id").getAsLong());
        ConsoleHttp.Response revoked = browser.get("/api/punishments?filter=revoked&q=%23" + id);
        assertEquals(1, revoked.json().get("total").getAsInt(), "the ban is active, but its ID still finds it");
        assertEquals(0, browser.get("/api/punishments?filter=revoked&q=" + target.name()).json().get("total").getAsInt(),
                "names still follow the filter");
    }

    @Test
    void catalogLevelsCanChangeTheKindOfPunishment() throws Exception {
        TestPlayer manager = staffMember(TestRoles.MANAGER);
        byte[] secret = accounts.createActive(manager.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        login(browser, manager.name(), secret);
        String code = "lvl_" + manager.name().substring(4).toLowerCase(java.util.Locale.ROOT);

        ConsoleHttp.Response created = browser.post("/api/catalog", Map.of("code", code, "name", "Escalating test",
                "levels", List.of(Map.of("kind", "WARN"), Map.of("kind", "MUTE", "duration", "PT6H"),
                        Map.of("kind", "BAN", "duration", "P7D"))));

        assertEquals(200, created.status(), created.body().toString());
        assertEquals("[{\"kind\":\"WARN\"},{\"kind\":\"MUTE\",\"duration\":\"PT6H\"},{\"kind\":\"BAN\",\"duration\":\"P7D\"}]",
                jdbc.sql("SELECT levels::text FROM punishment_reasons WHERE code = ?").param(code).query(String.class)
                        .single().replace(" ", ""));
        assertEquals(400, browser.post("/api/catalog", Map.of("code", code + "x", "name", "No duration",
                "levels", List.of(Map.of("kind", "BAN")))).status());
    }

    private String accountStatus(TestPlayer player) {
        return jdbc.sql("SELECT status FROM console_accounts WHERE staff_uuid = ?").param(player.id())
                .query(String.class).single();
    }
}
