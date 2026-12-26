package dev.argos.core.console.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.argos.common.CoreClient;
import dev.argos.common.LoginGuard;
import dev.argos.common.Messages;
import dev.argos.common.PunishmentCache;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.RecordingLogger;
import dev.argos.core.console.auth.AppealVisits;
import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.punishments.PunishmentService;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.TestRoles;
import dev.argos.protocol.AppealCode;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.AppealCodeRequest;
import dev.argos.protocol.rpc.AppealCodeResult;
import dev.argos.protocol.rpc.AppealRequest;
import dev.argos.protocol.rpc.AppealResult;
import dev.argos.protocol.rpc.PresenceReport;
import dev.argos.protocol.rpc.PresenceResult;
import dev.argos.protocol.rpc.QuickMuteRequest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Appeals: from the appeal page and from /appeal in game, answered by the staff in the Console. */
class AppealTest extends CoreIntegrationTest {

    private static final String WHY = "I was not cheating, my client only showed a lot of particles.";

    @Autowired
    TestAccounts accounts;

    @Autowired
    AppealVisits visits;

    @Autowired
    PunishmentService punishments;

    @Autowired
    PlayerDirectory directory;

    @Test
    void aBannedPlayerAppealsWithTheCodeFromTheirBanScreenAndReadsTheAnswer() throws Exception {
        TestPlayer target = player("Banned");
        long ban = ban(target);
        ConsoleHttp visitor = new ConsoleHttp(port);
        assertTrue(visitor.get("/api/appeal").json().get("enabled").getAsBoolean());
        assertTrue(own(visitor).isJsonNull(), "nobody is known before the code");
        assertEquals("no_permission", submit(visitor, ban, WHY).code(), "a ban ID alone proves nothing");

        String code = codeOnTheBanScreen(target, true);
        assertEquals(200, visitor.post("/api/appeal/enter", Map.of("code", code.toLowerCase())).status());
        assertEquals("not_found", new ConsoleHttp(port).post("/api/appeal/enter", Map.of("code", code)).code(),
                "each code works once");

        JsonObject own = own(visitor).getAsJsonObject();
        assertEquals(target.name(), own.get("name").getAsString());
        JsonObject before = own.getAsJsonArray("punishments").get(0).getAsJsonObject();
        assertEquals(ban, before.get("id").getAsLong());
        assertEquals("BAN", before.get("type").getAsString());
        assertTrue(before.get("active").getAsBoolean());
        assertTrue(before.get("appeal").isJsonNull() && before.get("notAppealable").isJsonNull());

        assertEquals("invalid_request", submit(visitor, ban, "unfair").code(), "an appeal needs a few words");
        ConsoleHttp.Response sent = submit(visitor, ban, WHY);
        assertEquals(200, sent.status(), sent.body().toString());
        assertEquals("OPEN", onlyAppeal(visitor).get("status").getAsString());
        assertEquals("invalid_request", submit(visitor, ban, WHY).code(), "a punishment is appealed once");

        ConsoleHttp manager = loggedIn(TestRoles.MANAGER);
        var appeals = manager.get("/api/appeals").json();
        long appeal = appeals.getAsJsonArray("appeals").asList().stream()
                .map(entry -> entry.getAsJsonObject())
                .filter(entry -> entry.getAsJsonObject("punishment").get("id").getAsLong() == ban)
                .findFirst().orElseThrow().get("id").getAsLong();
        assertEquals(WHY, manager.get("/api/appeals/" + appeal).json().get("text").getAsString());
        assertEquals("not_found", manager.get("/api/appeals/999999").code());
        assertEquals("invalid_request", manager.post("/api/appeals/" + appeal + "/decide", Map.of("accept", true,
                "reply", " ")).code(), "the player gets an answer");
        assertEquals(200, manager.post("/api/appeals/" + appeal + "/decide", Map.of("accept", true,
                "reply", "We had a look at the flags; they were false alarms.",
                "note", "Reach flags came from a lag spike on survival.")).status());

        assertNotNull(jdbc.sql("SELECT revoked_at FROM punishments WHERE id = ?").param(ban)
                .query(java.time.Instant.class).single(), "accepting revokes the ban");
        // No ban screen gives them a code any more, but this browser still knows them.
        JsonObject after = onlyAppeal(visitor);
        assertEquals("ACCEPTED", after.get("status").getAsString());
        assertTrue(after.get("reply").getAsString().contains("false alarms"));
        assertTrue(!own(visitor).toString().contains("lag spike"), "the player never sees the internal note");
        assertTrue(manager.get("/api/appeals?status=ACCEPTED").body().toString().contains("lag spike"),
                "staff do");

        visitor.post("/api/appeal/leave", Map.of());
        assertTrue(own(visitor).isJsonNull(), "the browser forgets them");
    }

    @Test
    void nobodyAppealsForSomeoneElse() throws Exception {
        TestPlayer target = player("Victim");
        TestPlayer other = player("Other");
        long ban = ban(target);
        ban(other);
        ConsoleHttp visitor = new ConsoleHttp(port);
        assertEquals(200, visitor.post("/api/appeal/enter", Map.of("code", codeOnTheBanScreen(other, true))).status());

        assertEquals("not_found", submit(visitor, ban, WHY).code(), "only one's own punishments");
        assertTrue(!own(visitor).toString().contains(target.name()));

        // Without online mode anyone can join as the player, so the ban screen gives nothing away.
        assertNull(codeOnTheBanScreen(target, false));
        // A game server cannot say who is behind an account either.
        String made = AppealCode.random();
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        ExecutionException refused = assertThrows(ExecutionException.class, () -> agent.request(Actions.APPEAL_CODE,
                new AppealCodeRequest(target.id(), made), AppealCodeResult.class).get(10, TimeUnit.SECONDS));
        assertTrue(refused.getMessage().contains("Only the proxy"), refused.getMessage());
        assertEquals("not_found", new ConsoleHttp(port).post("/api/appeal/enter", Map.of("code", made)).code());
    }

    @Test
    void aMadeUpCookieOpensNothing() {
        assertTrue(visits.find("v1:" + "A".repeat(80)).isEmpty());
        assertTrue(visits.find("").isEmpty());
        UUID player = UUID.randomUUID();
        assertEquals(player, visits.find(visits.open(player)).orElseThrow());
    }

    /**
     * Joins as the proxy sees it, with the plugin's own login check.
     *
     * @return the code on the ban screen once the Core knows it, or {@code null} if there is none
     */
    private String codeOnTheBanScreen(TestPlayer player, boolean onlineMode) throws Exception {
        RecordingLogger logger = new RecordingLogger();
        CoreClient proxy = client(GATEWAY_TOKEN, ServerRole.GATEWAY, logger);
        Messages messages = Messages.load(null, logger);
        PunishmentCache cache = new PunishmentCache(null, logger);
        LoginGuard guard = new LoginGuard(cache, messages, true);
        proxy.onWelcome(welcome -> messages.useAppealPage(welcome.appealUrl()));
        cache.bind(proxy);
        guard.bind(proxy, logger);
        proxy.start();
        awaitUntil(() -> proxy.isConnected()
                && cache.loginBlock(player.id(), null, System.currentTimeMillis()).isPresent());

        String screen = guard.check(player.id(), null, onlineMode).orElseThrow();
        Matcher code = Pattern.compile("[A-Z2-9]{4}-[A-Z2-9]{4}").matcher(screen);
        if (!code.find()) {
            return null;
        }
        assertTrue(screen.contains("/appeal"), screen);
        // Requests of one connection are answered in order, so after this one the Core has the code.
        proxy.request(Actions.PRESENCE, new PresenceReport(List.of()), PresenceResult.class).get(10, TimeUnit.SECONDS);
        return code.group();
    }

    private static ConsoleHttp.Response submit(ConsoleHttp visitor, long punishment, String text) throws Exception {
        return visitor.post("/api/appeal/submit", Map.of("punishmentId", punishment, "text", text));
    }

    private static JsonElement own(ConsoleHttp visitor) throws Exception {
        return visitor.get("/api/appeal").json().get("own");
    }

    private static JsonObject onlyAppeal(ConsoleHttp visitor) throws Exception {
        return own(visitor).getAsJsonObject().getAsJsonArray("punishments").get(0).getAsJsonObject()
                .getAsJsonObject("appeal");
    }

    @Test
    void aMutedPlayerAppealsInGameAndStaffWithoutThePermissionCannotAnswer() throws Exception {
        TestPlayer target = player("Muted");
        TestPlayer moderator = staffMember(TestRoles.MODERATOR);
        long mute = punishments.quickMute(new QuickMuteRequest(moderator.id(), target.name(), 30, "spam")).id();
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);

        AppealResult sent = agent.request(Actions.APPEAL, new AppealRequest(target.id(), target.name(), WHY),
                AppealResult.class).get(10, TimeUnit.SECONDS);
        assertTrue(sent.created());
        assertEquals(mute, sent.punishmentId());
        AppealResult asked = agent.request(Actions.APPEAL, new AppealRequest(target.id(), target.name(), ""),
                AppealResult.class).get(10, TimeUnit.SECONDS);
        assertEquals("OPEN", asked.status());

        long appeal = jdbc.sql("SELECT id FROM appeals WHERE punishment_id = ?").param(mute).query(Long.class).single();
        assertEquals("no_permission", loggedIn(TestRoles.MODERATOR).post("/api/appeals/" + appeal + "/decide",
                Map.of("accept", false, "reply", "No.")).code());
        assertEquals(200, loggedIn(TestRoles.SENIOR_MODERATOR).post("/api/appeals/" + appeal + "/decide",
                Map.of("accept", false, "reply", "The chat log shows the spam.")).status());

        AppealResult answered = agent.request(Actions.APPEAL, new AppealRequest(target.id(), target.name(), ""),
                AppealResult.class).get(10, TimeUnit.SECONDS);
        assertEquals("REJECTED", answered.status());
        assertEquals("The chat log shows the spam.", answered.reply());
        assertTrue(jdbc.sql("SELECT revoked_at IS NULL FROM punishments WHERE id = ?").param(mute)
                .query(Boolean.class).single(), "turning an appeal down keeps the mute");
    }

    private long ban(TestPlayer target) {
        long caseId = jdbc.sql("""
                INSERT INTO cases (target_uuid, origin, status, resolution, justification, decided_at)
                VALUES (?, 'PANOPTES', 'CLOSED', 'JUSTIFIED', 'test', now()) RETURNING id
                """).param(target.id()).query(Long.class).single();
        return punishments.punishAutomatically(directory.find(target.id()).orElseThrow(), "hacking", "flags",
                caseId).getFirst().id();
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
