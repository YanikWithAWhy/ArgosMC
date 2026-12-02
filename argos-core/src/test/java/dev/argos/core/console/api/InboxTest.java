package dev.argos.core.console.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.cases.CaseRepository;
import dev.argos.core.cases.CaseService;
import dev.argos.core.cases.Resolution;
import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.inbox.Inbox;
import dev.argos.core.staff.Role;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The bell: news about one's own cases, followed cases and verdicts to review, for those who may see them. */
class InboxTest extends CoreIntegrationTest {

    private static final String WORK = "cases.view,cases.take,cases.decide,cases.assign,cases.take_over";

    @Autowired
    CaseService service;

    @Autowired
    CaseRepository cases;

    @Autowired
    Inbox inbox;

    @Autowired
    TestAccounts accounts;

    @Test
    void handingOnAndTakingOverTellTheOnesWhoseCaseItIs() {
        int rank = uniqueRank();
        TestPlayer lead = member(rank + 1, WORK, false);
        TestPlayer helper = member(rank, WORK, false);
        TestPlayer target = player("Tgt");
        long caseId = cases.openOrCreate(target.id());

        service.assign(caseId, lead.id(), helper.id());
        assertEquals(List.of(lead.name() + " gave you case #" + caseId + " (" + target.name() + ")"), texts(helper));
        assertTrue(texts(lead).isEmpty(), "nobody hears of what they did themselves");

        service.assign(caseId, lead.id(), lead.id());
        assertEquals(lead.name() + " took over your case #" + caseId + " (" + target.name() + ")",
                texts(helper).getFirst());
    }

    @Test
    void followersHearOfNotesAndTheVerdictButOnlyWithCasesView() throws Exception {
        int rank = uniqueRank();
        TestPlayer decider = member(rank, WORK + ",notes.write", false);
        TestPlayer follower = member(rank + 1, "cases.view", false);
        TestPlayer blind = member(rank + 2, "alerts.reports", false);
        TestPlayer target = player("Tgt");
        long caseId = cases.openOrCreate(target.id());
        service.assign(caseId, decider.id(), decider.id());
        inbox.follow(follower.id(), caseId, true);
        inbox.follow(blind.id(), caseId, true);

        service.decide(caseId, decider.id(), Resolution.UNCLEAR, List.of(), false, "not enough to tell");

        assertEquals(List.of(decider.name() + " closed case #" + caseId + " (" + target.name() + ") as unclear"),
                texts(follower));
        assertTrue(texts(blind).isEmpty(), "a role without cases.view hears nothing about cases");
        assertTrue(texts(decider).isEmpty());
    }

    @Test
    void aVerdictToReviewGoesToThoseWhoMayApproveAndTheAnswerToItsDecider() {
        int rank = uniqueRank();
        TestPlayer decider = member(rank, WORK + ",punish.permanent", true);
        TestPlayer approver = member(rank + 1, WORK + ",punish.permanent", false);
        TestPlayer lower = member(rank - 1, WORK + ",punish.permanent", false);
        TestPlayer target = player("Alt");
        long caseId = cases.openOrCreate(target.id());
        service.assign(caseId, decider.id(), decider.id());

        service.decide(caseId, decider.id(), Resolution.JUSTIFIED, List.of("ban_evasion"), false, "alt");

        assertEquals(List.of(decider.name() + " wants to ban " + target.name() + " permanently: case #" + caseId
                + " waits for a review"), texts(approver));
        assertTrue(texts(lower).isEmpty(), "a lower rank may not approve it");
        service.assign(caseId, approver.id(), approver.id());
        service.decline(caseId, approver.id(), "Shared network");
        assertTrue(texts(decider).getFirst().startsWith(approver.name() + " declined your verdict in case #" + caseId),
                texts(decider).toString());
    }

    @Test
    void theBellListsMarksReadAndFollowsByTheApi() throws Exception {
        int rank = uniqueRank();
        TestPlayer member = member(rank, WORK, false);
        TestPlayer other = member(rank + 1, WORK, false);
        long caseId = cases.openOrCreate(player("Tgt").id());
        ConsoleHttp browser = loggedIn(member);

        JsonObject followed = browser.put("/api/cases/" + caseId + "/follow", Map.of()).json();
        assertTrue(followed.get("following").getAsBoolean());
        service.assign(caseId, other.id(), other.id());
        service.decide(caseId, other.id(), Resolution.UNJUSTIFIED, List.of(), false, "nothing there");

        assertEquals(1, browser.get("/api/inbox/unread").json().get("unread").getAsInt());
        JsonObject page = browser.get("/api/inbox").json();
        JsonArray items = page.getAsJsonArray("items");
        assertEquals(1, items.size());
        assertEquals("/cases/" + caseId, items.get(0).getAsJsonObject().get("link").getAsString());
        assertFalse(items.get(0).getAsJsonObject().get("read").getAsBoolean());
        assertEquals(0, browser.post("/api/inbox/read", Map.of()).json().get("unread").getAsInt());
        assertFalse(browser.delete("/api/cases/" + caseId + "/follow").json().get("following").getAsBoolean());
    }

    @Test
    void mutedTopicsStayQuietAndOwnCasesCountApartFromFollowedOnes() {
        int rank = uniqueRank();
        TestPlayer author = member(rank, WORK, false);
        TestPlayer holder = member(rank + 1, WORK, false);
        TestPlayer follower = member(rank + 2, "cases.view", false);
        long caseId = cases.openOrCreate(player("Tgt").id());
        service.assign(caseId, holder.id(), holder.id());
        inbox.follow(holder.id(), caseId, true);
        inbox.follow(follower.id(), caseId, true);
        inbox.mute(holder.id(), List.of("followed.verdict"));
        inbox.mute(follower.id(), List.of("followed.verdict", "not.a.topic"));

        service.decide(caseId, holder.id(), Resolution.UNCLEAR, List.of(), false, "unclear");
        assertTrue(texts(follower).isEmpty(), "muted");
        assertEquals(List.of("followed.verdict"), inbox.muted(follower.id()), "unknown topics are left out");

        long other = cases.openOrCreate(player("Tgt").id());
        service.assign(other, holder.id(), holder.id());
        inbox.follow(holder.id(), other, true);
        inbox.mute(holder.id(), List.of("followed.note"));
        inbox.aboutCase(other, author.id(), "note", "A note on your case");
        assertTrue(texts(holder).contains("A note on your case"),
                "it is the holder's own case, so muting notes on followed cases does not apply");
    }

    @Test
    void theSettingsPageReadsAndKeepsTheMutedTopicsAndListsFollowedCases() throws Exception {
        TestPlayer member = member(uniqueRank(), WORK, false);
        long caseId = cases.openOrCreate(player("Tgt").id());
        inbox.follow(member.id(), caseId, true);
        ConsoleHttp browser = loggedIn(member);

        JsonObject settings = browser.get("/api/inbox/settings").json();
        assertEquals(Inbox.TOPICS.size(), settings.getAsJsonArray("topics").size());
        assertTrue(settings.getAsJsonArray("muted").isEmpty(), "everything on to begin with");
        JsonObject saved = browser.put("/api/inbox/settings", Map.of("muted", List.of("own.note", "wave.done"))).json();
        assertEquals(2, saved.getAsJsonArray("muted").size());
        assertEquals(List.of("own.note", "wave.done"), inbox.muted(member.id()));
        JsonArray following = browser.get("/api/inbox/following").body().getAsJsonArray();
        assertEquals(caseId, following.get(0).getAsJsonObject().get("caseId").getAsLong());
    }

    private List<String> texts(TestPlayer person) {
        return inbox.of(person.id(), null).stream().map(Inbox.Item::text).toList();
    }

    private TestPlayer member(int rank, String permissions, boolean secondApproval) {
        long id = jdbc.sql("""
                INSERT INTO staff_roles (name, rank, permissions, second_approval) VALUES (?, ?, ?::text[], ?)
                RETURNING id
                """)
                .params("Test " + UUID.randomUUID().toString().substring(0, 8), rank, "{" + permissions + "}",
                        secondApproval)
                .query(Long.class)
                .single();
        TestPlayer player = player("Stf");
        Role role = roles.find(id).orElseThrow();
        staff.assign(player.id(), role);
        return player;
    }

    private static int uniqueRank() {
        return -3_000_000 - ThreadLocalRandom.current().nextInt(100_000) * 10;
    }

    private ConsoleHttp loggedIn(TestPlayer member) throws Exception {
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
