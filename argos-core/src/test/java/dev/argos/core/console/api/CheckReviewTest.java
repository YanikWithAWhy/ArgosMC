package dev.argos.core.console.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.cases.CaseRepository;
import dev.argos.core.cases.CaseService;
import dev.argos.core.cases.Resolution;
import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.flags.FlagIngest;
import dev.argos.core.staff.TestRoles;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Only verdicts for cheating confirm a check, and players no case judges can be reviewed. */
class CheckReviewTest extends CoreIntegrationTest {

    @Autowired
    TestAccounts accounts;

    @Autowired
    FlagIngest flags;

    @Autowired
    CaseRepository cases;

    @Autowired
    CaseService caseService;

    @Test
    void onlyVerdictsForCheatingConfirmACheck() throws Exception {
        String check = "Review" + UUID.randomUUID().toString().substring(0, 8);
        TestPlayer senior = staffMember(TestRoles.SENIOR_MODERATOR);
        TestPlayer cheater = player("Cheat");
        TestPlayer rude = player("Rude");
        TestPlayer unseen = player("Unseen");
        for (TestPlayer flagged : List.of(cheater, rude, unseen)) {
            flag(flagged, check);
        }
        decide(senior, cheater, "hacking");
        decide(senior, rude, "insult");
        ConsoleHttp browser = loggedIn();

        JsonObject stats = stats(browser, check);

        assertEquals(1, stats.get("justified").getAsInt(), "the verdict for hacking confirms the check");
        assertEquals(1, stats.get("otherReasons").getAsInt(), "the verdict for insults says nothing about it");
        assertEquals(1, stats.get("unreviewed").getAsInt());
        JsonArray unreviewed = browser.get("/api/checks/argos/" + check + "/unreviewed").body().getAsJsonArray();
        assertEquals(1, unreviewed.size());
        assertEquals(unseen.name(), unreviewed.get(0).getAsJsonObject().getAsJsonObject("player").get("name")
                .getAsString());
    }

    @Test
    void theCatalogueSaysWhichReasonsAreCheating() throws Exception {
        ConsoleHttp browser = loggedIn();

        JsonArray catalog = browser.get("/api/catalog").body().getAsJsonArray();

        boolean hacking = false;
        boolean insult = true;
        for (JsonElement element : catalog) {
            JsonObject reason = element.getAsJsonObject();
            switch (reason.get("code").getAsString()) {
                case "hacking" -> hacking = reason.get("anticheat").getAsBoolean();
                case "insult" -> insult = reason.get("anticheat").getAsBoolean();
                default -> {
                }
            }
        }
        assertTrue(hacking);
        assertTrue(!insult);
    }

    private void flag(TestPlayer player, String check) {
        long server = jdbc.sql("SELECT id FROM servers WHERE name = 'test-lobby'").query(Long.class).single();
        JsonObject data = new JsonObject();
        data.addProperty("source", "argos");
        data.addProperty("check", check);
        data.addProperty("count", 3);
        data.addProperty("violations", 4);
        data.addProperty("silent", true);
        flags.record(UUID.randomUUID(), Instant.now().minusSeconds(60), player.id(), server, data);
    }

    private void decide(TestPlayer staff, TestPlayer target, String reason) {
        long caseId = cases.openOrCreate(target.id());
        caseService.assign(caseId, staff.id(), staff.id());
        caseService.decide(caseId, staff.id(), Resolution.JUSTIFIED, List.of(reason), false, "seen on the replay");
    }

    private JsonObject stats(ConsoleHttp browser, String check) throws Exception {
        for (JsonElement element : browser.get("/api/checks").body().getAsJsonArray()) {
            JsonObject stats = element.getAsJsonObject();
            if (stats.get("check").getAsString().equals(check)) {
                return stats;
            }
        }
        throw new AssertionError("no stats for " + check);
    }

    private ConsoleHttp loggedIn() throws Exception {
        TestPlayer member = staffMember(TestRoles.MANAGER);
        byte[] secret = accounts.createActive(member.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        ConsoleHttp.Response started = browser.post("/api/auth/login", Map.of("name", member.name(),
                "password", TestAccounts.PASSWORD));
        browser.post("/api/auth/code", Map.of("challenge", started.json().get("challenge").getAsString(),
                "code", TestAccounts.code(secret, 0)));
        return browser;
    }
}
