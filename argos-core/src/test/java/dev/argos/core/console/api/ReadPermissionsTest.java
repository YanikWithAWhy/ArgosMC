package dev.argos.core.console.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.cases.CaseRepository;
import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.flags.FlagIngest;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.TestRoles;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The texts Panoptes caught and its settings need panoptes.view; staff who only read cases, such as a Supporter, see
 * only the titles of what a rule did, and the rest of a case with its anticheat flags.
 */
class ReadPermissionsTest extends CoreIntegrationTest {

    @Autowired
    TestAccounts accounts;

    @Autowired
    FlagIngest flags;

    @Autowired
    CaseRepository cases;

    @Test
    void aSupporterReadsTheAnticheatFlagsWithTheCase() throws Exception {
        TestPlayer target = player("Flg");
        flag(target);
        long caseId = cases.openOrCreate(target.id());
        ConsoleHttp supporter = loggedIn(TestRoles.SUPPORTER);

        JsonObject detail = supporter.get("/api/cases/" + caseId).json();
        assertFalse(detail.getAsJsonArray("flags").isEmpty());
        assertTrue(detail.getAsJsonObject("summary").get("flags").getAsInt() > 0);
        assertFalse(supporter.get("/api/players/" + target.id()).json().getAsJsonArray("flags").isEmpty());
        assertTrue(kinds(supporter, target).contains("flag"));
        assertTrue(supporter.get("/api/dashboard").json().get("flagsLastHour").getAsInt() > 0);
        assertEquals(200, supporter.get("/api/checks").status());
    }

    @Test
    void aSupporterSeesOnlyTheTitlesOfWhatPanoptesDid() throws Exception {
        TestPlayer target = player("Pan");
        jdbc.sql("""
                INSERT INTO panoptes_hits (occurred_at, player_uuid, rule_name, trigger, text, test_mode, actions)
                VALUES (now() - interval '1 minute', ?, 'Words', 'chat', 'idiot', false, '[{"type": "block"}]'::jsonb)
                """)
                .param(target.id())
                .update();
        ConsoleHttp supporter = loggedIn(TestRoles.SUPPORTER);

        assertEquals("no_permission", supporter.get("/api/panoptes").code());
        assertEquals("no_permission", supporter.get("/api/panoptes/hits").code());
        JsonObject titleOnly = filtered(supporter, target);
        assertEquals("Panoptes: blocked (Words)", titleOnly.get("title").getAsString());
        assertTrue(titleOnly.get("detail").isJsonNull(), "not what the player wrote");
        assertFalse(titleOnly.getAsJsonObject("data").has("trigger"));
        assertFalse(titleOnly.getAsJsonObject("data").has("ruleId"), "no way to a page they may not open");

        ConsoleHttp moderator = loggedIn(TestRoles.MODERATOR);
        assertEquals(200, moderator.get("/api/panoptes").status());
        assertEquals("idiot", filtered(moderator, target).get("detail").getAsString());
    }

    private static JsonObject filtered(ConsoleHttp browser, TestPlayer player) throws Exception {
        ConsoleHttp.Response timeline = browser.get("/api/players/" + player.id() + "/timeline?kinds=filtered");
        assertEquals(200, timeline.status(), timeline.body().toString());
        assertEquals(1, timeline.json().getAsJsonArray("entries").size(), timeline.body().toString());
        return timeline.json().getAsJsonArray("entries").get(0).getAsJsonObject();
    }

    @Test
    void flagsViewIsGoneAndOnlyRolesThatWorkOnCasesReadPanoptes() {
        assertEquals(0, jdbc.sql("SELECT count(*) FROM staff_roles WHERE 'flags.view' = ANY (permissions)")
                .query(Integer.class).single(), "V26 took flags.view back");
        assertEquals(List.of(false, false), granted("Supporter"));
        assertEquals(List.of(false, true), granted("Moderator"));
    }

    private List<Boolean> granted(String role) {
        return jdbc.sql("""
                SELECT 'flags.view' = ANY (permissions) AS flags, 'panoptes.view' = ANY (permissions) AS panoptes
                FROM staff_roles WHERE name = ?
                """)
                .param(role)
                .query((rs, row) -> List.of(rs.getBoolean("flags"), rs.getBoolean("panoptes")))
                .single();
    }

    private static List<String> kinds(ConsoleHttp browser, TestPlayer player) throws Exception {
        ConsoleHttp.Response timeline = browser.get("/api/players/" + player.id() + "/timeline?kinds=flag,filtered,report");
        assertEquals(200, timeline.status(), timeline.body().toString());
        List<String> kinds = new java.util.ArrayList<>();
        for (JsonElement entry : timeline.json().getAsJsonArray("entries")) {
            kinds.add(entry.getAsJsonObject().get("kind").getAsString());
        }
        return kinds;
    }

    private void flag(TestPlayer player) {
        long server = jdbc.sql("SELECT id FROM servers WHERE name = ?").param(AGENT_SERVER).query(Long.class).single();
        JsonObject data = new JsonObject();
        data.addProperty("source", "grim");
        data.addProperty("check", "Reach");
        data.addProperty("count", 3);
        data.addProperty("violations", 4);
        flags.record(UUID.randomUUID(), Instant.now().minusSeconds(60), player.id(), server, data);
    }

    private ConsoleHttp loggedIn(Role role) throws Exception {
        TestPlayer member = staffMember(role);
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
}
