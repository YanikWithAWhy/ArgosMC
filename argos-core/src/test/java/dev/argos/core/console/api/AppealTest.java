package dev.argos.core.console.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.common.CoreClient;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.punishments.PunishmentService;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.TestRoles;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.AppealRequest;
import dev.argos.protocol.rpc.AppealResult;
import dev.argos.protocol.rpc.QuickMuteRequest;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Appeals: from the appeal page and from /appeal in game, answered by the staff in the Console. */
class AppealTest extends CoreIntegrationTest {

    private static final String WHY = "I was not cheating, my client only showed a lot of particles.";

    @Autowired
    TestAccounts accounts;

    @Autowired
    PunishmentService punishments;

    @Autowired
    PlayerDirectory directory;

    @Test
    void aBannedPlayerAppealsOnTheAppealPageAndReadsTheAnswer() throws Exception {
        TestPlayer target = player("Banned");
        long ban = ban(target);
        ConsoleHttp visitor = new ConsoleHttp(port);

        assertEquals(true, visitor.get("/api/appeal").json().get("enabled").getAsBoolean());
        assertEquals("not_found", visitor.post("/api/appeal/lookup", Map.of("name", "SomeoneElse", "banId", ban))
                .code(), "the name must belong to the ban");
        var before = visitor.post("/api/appeal/lookup", Map.of("name", target.name().toLowerCase(), "banId", ban))
                .json();
        assertEquals("BAN", before.get("type").getAsString());
        assertTrue(before.get("appeal") == null || before.get("appeal").isJsonNull(), "not appealed yet");
        assertTrue(before.get("notAppealable") == null || before.get("notAppealable").isJsonNull());

        assertEquals("invalid_request", visitor.post("/api/appeal/submit", Map.of("name", target.name(),
                "banId", ban, "text", "unfair")).code(), "an appeal needs a few words");
        ConsoleHttp.Response sent = visitor.post("/api/appeal/submit", Map.of("name", target.name(), "banId", ban,
                "text", WHY));
        assertEquals(200, sent.status(), sent.body().toString());
        assertEquals("OPEN", sent.json().get("status").getAsString());
        assertEquals("invalid_request", visitor.post("/api/appeal/submit", Map.of("name", target.name(),
                "banId", ban, "text", WHY)).code(), "a punishment is appealed once");
        assertEquals("OPEN", visitor.post("/api/appeal/lookup", Map.of("name", target.name(), "banId", ban)).json()
                .getAsJsonObject("appeal").get("status").getAsString(), "the same name and ID show the appeal");

        ConsoleHttp manager = loggedIn(TestRoles.MANAGER);
        var appeals = manager.get("/api/appeals").json();
        long appeal = appeals.getAsJsonArray("appeals").asList().stream()
                .map(entry -> entry.getAsJsonObject())
                .filter(entry -> entry.getAsJsonObject("punishment").get("id").getAsLong() == ban)
                .findFirst().orElseThrow().get("id").getAsLong();
        assertEquals("invalid_request", manager.post("/api/appeals/" + appeal + "/decide", Map.of("accept", true,
                "reply", " ")).code(), "the player gets an answer");
        assertEquals(200, manager.post("/api/appeals/" + appeal + "/decide", Map.of("accept", true,
                "reply", "We had a look at the flags; they were false alarms.",
                "note", "Reach flags came from a lag spike on survival.")).status());

        assertNotNull(jdbc.sql("SELECT revoked_at FROM punishments WHERE id = ?").param(ban)
                .query(java.time.Instant.class).single(), "accepting revokes the ban");
        var after = visitor.post("/api/appeal/lookup", Map.of("name", target.name(), "banId", ban)).json()
                .getAsJsonObject("appeal");
        assertEquals("ACCEPTED", after.get("status").getAsString());
        assertTrue(after.get("reply").getAsString().contains("false alarms"));
        assertTrue(!after.toString().contains("lag spike"), "the player never sees the internal note");
        assertTrue(manager.get("/api/appeals?status=ACCEPTED").body().toString().contains("lag spike"),
                "staff do");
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
