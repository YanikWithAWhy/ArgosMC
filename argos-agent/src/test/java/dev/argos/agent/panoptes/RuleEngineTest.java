package dev.argos.agent.panoptes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import dev.argos.protocol.rpc.PanoptesPlayer;
import dev.argos.protocol.rpc.PanoptesRules;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RuleEngineTest {

    private static final Gson GSON = new Gson();
    private static final String BLOCK = "[{\"do\": {\"type\": \"block\"}}]";

    private final RuleEngine rules = new RuleEngine(() -> "lobby", ZoneOffset.UTC);
    private final UUID player = UUID.randomUUID();
    private Set<String> permissions = Set.of();

    private static PanoptesRules.Rule rule(long id, String blocks, String... triggers) {
        return new PanoptesRules.Rule(id, "Rule " + id, List.of(triggers.length == 0
                ? new String[] {PanoptesRules.CHAT, PanoptesRules.PRIVATE, PanoptesRules.SIGN} : triggers), false,
                List.of(GSON.fromJson(blocks, PanoptesRules.Block[].class)));
    }

    /** A rule that blocks when the condition holds. */
    private static PanoptesRules.Rule blocking(long id, String condition) {
        return rule(id, "[{\"if\": " + condition + ", \"then\": " + BLOCK + "}]");
    }

    private void use(String words, PanoptesRules.Rule... rules) {
        this.rules.update(new PanoptesRules(List.of(rules),
                words.isEmpty() ? List.of() : List.of(words.split(","))));
    }

    private RuleEngine.Outcome run(String trigger, String text, long now) {
        return run(trigger, text, null, now, false);
    }

    private RuleEngine.Outcome run(String trigger, String text, String detail, long now, boolean staff) {
        return rules.run(new RuleEngine.Context(trigger, player, text, detail, "world", "survival",
                permissions::contains, now, staff));
    }

    private boolean stopped(String text) {
        return run(PanoptesRules.CHAT, text, System.currentTimeMillis()).stopped();
    }

    @Test
    void listedWordsAreFoundHoweverTheyAreWritten() {
        use("bitch,son of a gun", blocking(1, "{\"type\": \"words\"}"));

        assertTrue(stopped("what a bitch"));
        assertTrue(stopped("what a B1TCH"));
        assertTrue(stopped("what a bіtch"), "with a Cyrillic i");
        assertTrue(stopped("what a b i t c h"));
        assertTrue(stopped("what a b.i.t.c.h"));
        assertTrue(stopped("what a biiiitch"));
        assertTrue(stopped("you SON of a gun"));
        assertFalse(stopped("what a pitch"));
    }

    @Test
    void wordsInsideOtherWordsAndShortenedOnesAreFine() {
        use("ass", blocking(1, "{\"type\": \"words\"}"));

        assertFalse(stopped("as we said, a classic"));
        assertFalse(stopped("passing by"));
        assertTrue(stopped("you asss"));
    }

    @Test
    void theSameMessageAgainIsRepeat() {
        use("", blocking(2, "{\"type\": \"repeat\", \"count\": 3, \"seconds\": 30}"));
        long now = 1_000;

        assertFalse(run(PanoptesRules.CHAT, "buy ranks now", now).stopped());
        assertFalse(run(PanoptesRules.CHAT, "Buy ranks now!", now + 1_000).stopped());
        assertTrue(run(PanoptesRules.CHAT, "buy  RANKS now", now + 2_000).stopped());
        assertFalse(run(PanoptesRules.CHAT, "buy ranks now", now + 60_000).stopped(), "after the window");
    }

    @Test
    void manyMessagesInAShortTimeAreFlood() {
        use("", blocking(3, "{\"type\": \"flood\", \"count\": 3, \"seconds\": 5}"));

        assertFalse(run(PanoptesRules.CHAT, "a", 0).stopped());
        assertFalse(run(PanoptesRules.CHAT, "b", 1_000).stopped());
        assertFalse(run(PanoptesRules.CHAT, "c", 2_000).stopped());
        assertTrue(run(PanoptesRules.CHAT, "d", 3_000).stopped());
    }

    @Test
    void capitalsAreFoundOnlyInLongerMessages() {
        use("", blocking(4, "{\"type\": \"caps\", \"percent\": 70, \"count\": 8}"));

        assertTrue(stopped("WHY IS NOBODY HELPING ME"));
        assertFalse(stopped("OK"), "too short to count");
        assertFalse(stopped("Hello there, I am Steve"));
    }

    @Test
    void patternsAndLinksLookAtTheTextAsWritten() {
        use("", blocking(5, "{\"type\": \"pattern\", \"text\": \"discord\\\\.gg/\\\\w+\"}"),
                blocking(6, "{\"type\": \"links\"}"));

        assertTrue(stopped("join DISCORD.GG/free"));
        assertTrue(stopped("come to coolserver.net"));
        assertTrue(stopped("see https://example.org/x"));
        assertFalse(stopped("our discord is in /help, e.g. there"));
    }

    @Test
    void aRuleInTestModeRecordsWithoutStopping() {
        PanoptesRules.Rule tested = new PanoptesRules.Rule(7, "Tested", List.of(PanoptesRules.CHAT), true,
                blocking(7, "{\"type\": \"words\"}").blocks());
        use("bitch", tested);

        RuleEngine.Outcome outcome = run(PanoptesRules.CHAT, "bitch", 0);

        assertFalse(outcome.stopped());
        assertEquals(1, outcome.fired().size());
        assertTrue(outcome.actions().isEmpty(), "nothing is carried out");
    }

    @Test
    void rulesOnlyRunForTheirTriggers() {
        use("bitch", rule(8, "[{\"if\": {\"type\": \"words\"}, \"then\": " + BLOCK + "}]", PanoptesRules.CHAT));

        assertFalse(run(PanoptesRules.BOOK, "bitch", 0).stopped());
        assertTrue(run(PanoptesRules.CHAT, "bitch", 0).stopped());
        assertFalse(rules.watches(PanoptesRules.JOIN));
    }

    @Test
    void elseBranchesGroupsAndNegationDecide() {
        permissions = Set.of("argos.links");
        use("", rule(9, """
                [{"if": {"type": "all", "of": [{"type": "links"}, {"type": "permission", "text": "argos.links", "not": true}]},
                  "then": [{"do": {"type": "block"}}],
                  "else": [{"if": {"type": "any", "of": [{"type": "length", "count": 50}, {"type": "caps", "count": 3}]},
                            "then": [{"do": {"type": "warn"}}]}]}]
                """));

        assertFalse(stopped("see coolserver.net"), "who may post links may");
        assertEquals(PanoptesRules.WARN, run(PanoptesRules.CHAT, "LOOK HERE", 0).textAction());
        permissions = Set.of();
        assertTrue(stopped("see coolserver.net"));
        assertNull(run(PanoptesRules.CHAT, "hello", 0).textAction());
    }

    @Test
    void theCountEscalatesAndStartsOver() {
        use("bitch", rule(10, """
                [{"if": {"type": "words"}, "then": [
                  {"if": {"type": "count", "count": 3, "minutes": 10},
                   "then": [{"do": {"type": "shadow"}}, {"do": {"type": "reset_count"}}],
                   "else": [{"if": {"type": "count", "count": 2, "minutes": 10},
                             "then": [{"do": {"type": "block"}}],
                             "else": [{"do": {"type": "warn"}}]}]}]}]
                """));
        List<String> done = new ArrayList<>();
        long now = 0;
        for (int hit = 0; hit < 5; hit++) {
            done.add(run(PanoptesRules.CHAT, "bitch", now += 1_000).textAction());
        }

        assertEquals(List.of("warn", "block", "shadow", "warn", "block"), done,
                "the count rises once per message, however often it is asked, and starts over");
    }

    @Test
    void aCountMayLookBackForWeeks() {
        use("bitch", rule(18, """
                [{"if": {"type": "words"}, "then": [{"if": {"type": "count", "count": 3, "minutes": 20160},
                  "then": [{"do": {"type": "block"}}], "else": [{"do": {"type": "warn"}}]}]}]
                """));
        long day = 86_400_000L;

        assertEquals("warn", run(PanoptesRules.CHAT, "bitch", 0).textAction());
        assertEquals("warn", run(PanoptesRules.CHAT, "bitch", 5 * day).textAction());
        assertEquals("block", run(PanoptesRules.CHAT, "bitch", 13 * day).textAction(), "three times within two weeks");
        assertEquals("warn", run(PanoptesRules.CHAT, "bitch", 40 * day).textAction(), "the others are too long ago");
    }

    @Test
    void hitsOutsideTheWindowAreForgotten() {
        use("bitch", rule(11, """
                [{"if": {"type": "words"}, "then": [{"if": {"type": "count", "count": 2, "minutes": 10},
                  "then": [{"do": {"type": "block"}}], "else": [{"do": {"type": "warn"}}]}]}]
                """));

        assertEquals("warn", run(PanoptesRules.CHAT, "bitch", 0).textAction());
        assertEquals("warn", run(PanoptesRules.CHAT, "bitch", 11 * 60_000).textAction());
        assertEquals("block", run(PanoptesRules.CHAT, "bitch", 12 * 60_000).textAction());
    }

    @Test
    void hitsOnOtherServersCountToo() {
        use("bitch", rule(12, """
                [{"if": {"type": "words"}, "then": [{"if": {"type": "count", "count": 3, "minutes": 10},
                  "then": [{"do": {"type": "block"}}, {"do": {"type": "reset_count"}}],
                  "else": [{"do": {"type": "warn"}}]}]}]
                """));

        rules.learn(new PanoptesPlayer(player, null, List.of(new PanoptesPlayer.Hit(12, 1_000, false),
                new PanoptesPlayer.Hit(12, 2_000, false))), 2_000);
        rules.learn(new PanoptesPlayer(player, null, List.of(new PanoptesPlayer.Hit(12, 2_000, false))), 2_000);
        RuleEngine.Outcome third = run(PanoptesRules.CHAT, "bitch", 3_000);
        assertEquals("block", third.textAction(), "the third hit, the second one only known once");
        assertTrue(third.fired().getFirst().reset());

        rules.learn(new PanoptesPlayer(player, null, List.of(new PanoptesPlayer.Hit(12, 2_500, false))), 3_500);
        assertEquals("warn", run(PanoptesRules.CHAT, "bitch", 4_000).textAction(),
                "a hit from before the count started over no longer counts");
        rules.learn(new PanoptesPlayer(player, null, List.of(new PanoptesPlayer.Hit(12, 4_500, false),
                new PanoptesPlayer.Hit(12, 5_000, true))), 5_000);
        assertEquals("warn", run(PanoptesRules.CHAT, "bitch", 6_000).textAction(),
                "a count started over elsewhere starts over here");
    }

    @Test
    void factsFromTheCoreAnswerPlayerConditions() {
        long now = 10L * 86_400_000L;
        use("", rule(13, """
                [{"if": {"type": "all", "of": [{"type": "playtime", "hours": 2, "below": true},
                                               {"type": "punishments", "count": 2, "days": 30}]},
                  "then": [{"do": {"type": "notify"}}]}]
                """, PanoptesRules.JOIN));

        assertTrue(run(PanoptesRules.JOIN, null, now).fired().isEmpty(), "unknown players match nothing");
        rules.learn(new PanoptesPlayer(player, new PanoptesPlayer.Facts(30, now - 3_600_000L,
                List.of(now - 86_400_000L, now - 2 * 86_400_000L), 0, 0), List.of()), now);
        assertEquals(PanoptesRules.NOTIFY, run(PanoptesRules.JOIN, null, now).actions().getFirst().type());
        assertTrue(run(PanoptesRules.JOIN, null, now + 2 * 3_600_000L).fired().isEmpty(),
                "the time played since counts too");
    }

    @Test
    void aJoinRuleNoticesAnAccountLinkedToABannedOne() {
        long now = 10L * 86_400_000L;
        use("", rule(14, """
                [{"if": {"type": "banned_alt"}, "then": [{"do": {"type": "open_case"}}]}]
                """, PanoptesRules.JOIN));

        rules.learn(new PanoptesPlayer(player, new PanoptesPlayer.Facts(600, now - 86_400_000L, List.of(), 0, 0),
                List.of()), now);
        assertTrue(run(PanoptesRules.JOIN, null, now).fired().isEmpty(), "no banned partner");
        rules.learn(new PanoptesPlayer(player, new PanoptesPlayer.Facts(600, now - 86_400_000L, List.of(), 0, 1),
                List.of()), now);
        assertEquals(PanoptesRules.OPEN_CASE, run(PanoptesRules.JOIN, null, now).actions().getFirst().type());
    }

    @Test
    void killsOfTheSameVictimCountApartFromOthers() {
        long now = 1_000_000;
        use("", rule(15, """
                [{"if": {"type": "count", "count": 3, "minutes": 2, "sameDetail": true},
                  "then": [{"do": {"type": "notify"}}]}]
                """, PanoptesRules.KILL));

        assertTrue(run(PanoptesRules.KILL, null, "Steve", now, false).actions().isEmpty());
        assertTrue(run(PanoptesRules.KILL, null, "Alex", now + 1_000, false).actions().isEmpty());
        assertTrue(run(PanoptesRules.KILL, null, "steve", now + 2_000, false).actions().isEmpty(),
                "Alex does not count for Steve; names count without regard to case");
        assertEquals(PanoptesRules.NOTIFY,
                run(PanoptesRules.KILL, null, "Steve", now + 3_000, false).actions().getFirst().type());
        assertTrue(run(PanoptesRules.KILL, null, "Alex", now + 4_000, false).actions().isEmpty());
        assertTrue(run(PanoptesRules.KILL, null, "Steve", now + 200_000, false).actions().isEmpty(),
                "the earlier kills are out of the two minutes");
    }

    @Test
    void killsCountedOnOtherServersCountForTheSameVictim() {
        long now = 1_000_000;
        use("", rule(16, """
                [{"if": {"type": "count", "count": 3, "minutes": 2, "sameDetail": true},
                  "then": [{"do": {"type": "notify"}}]}]
                """, PanoptesRules.KILL));
        rules.learn(new PanoptesPlayer(player, null, List.of(new PanoptesPlayer.Hit(16, now - 2_000, false, "Steve"),
                new PanoptesPlayer.Hit(16, now - 1_000, false, "Alex"))), now);
        assertTrue(run(PanoptesRules.KILL, null, "Steve", now, false).actions().isEmpty());

        rules.learn(new PanoptesPlayer(player, null, List.of(new PanoptesPlayer.Hit(16, now + 500, false, "Steve"))),
                now + 500);
        assertEquals(PanoptesRules.NOTIFY,
                run(PanoptesRules.KILL, null, "Steve", now + 1_000, false).actions().getFirst().type());
    }

    @Test
    void aGameModeRuleCanLeaveStaffAlone() {
        long now = 1_000_000;
        use("", rule(17, """
                [{"if": {"type": "all", "of": [{"type": "staff", "not": true},
                                               {"type": "detail", "values": ["creative"]}]},
                  "then": [{"do": {"type": "kick"}}]}]
                """, PanoptesRules.GAMEMODE));

        assertTrue(run(PanoptesRules.GAMEMODE, null, "creative", now, true).actions().isEmpty(), "staff");
        assertTrue(run(PanoptesRules.GAMEMODE, null, "survival", now, false).actions().isEmpty(), "survival");
        assertEquals(PanoptesRules.KICK,
                run(PanoptesRules.GAMEMODE, null, "creative", now, false).actions().getFirst().type());
    }

    @Test
    void placeTimeAndDetailAreChecked() {
        use("", rule(14, """
                [{"if": {"type": "all", "of": [{"type": "server", "values": ["Lobby"]}, {"type": "detail", "values": ["Fly"]},
                                               {"type": "time", "from": "22:00", "to": "06:00"}]},
                  "then": [{"do": {"type": "open_case"}}]}]
                """, PanoptesRules.FLAG));
        long night = 23 * 3_600_000L;
        long noon = 12 * 3_600_000L;

        assertFalse(flagged("fly", night).isEmpty());
        assertTrue(flagged("fly", noon).isEmpty());
        assertTrue(flagged("speed", night).isEmpty());
    }

    private List<RuleEngine.Fired> flagged(String check, long now) {
        return rules.run(new RuleEngine.Context(PanoptesRules.FLAG, player, null, check, "world", "survival",
                permissions::contains, now, false)).fired();
    }

    @Test
    void stopEndsTheRulesBelow() {
        permissions = Set.of("argos.staff");
        use("bitch", rule(15, "[{\"if\": {\"type\": \"permission\", \"text\": \"argos.staff\"}, \"then\": [{\"do\": {\"type\": \"stop\"}}]}]"),
                blocking(16, "{\"type\": \"words\"}"));

        assertFalse(stopped("bitch"));
        permissions = Set.of();
        assertTrue(stopped("bitch"));
    }

    @Test
    void censorReplacesListedWordsAndMatches() {
        PanoptesRules.Rule censoring = rule(17, """
                [{"if": {"type": "any", "of": [{"type": "words"}, {"type": "contains", "values": ["noob"]}, {"type": "links"}]},
                  "then": [{"do": {"type": "censor"}}]}]
                """);
        use("bitch", censoring);

        RuleEngine.Outcome outcome = run(PanoptesRules.CHAT, "you B1TCH, noob, see coolserver.net", 0);

        assertEquals(PanoptesRules.CENSOR, outcome.textAction());
        assertEquals("you *****, ****, see **************", rules.censor(outcome.decidedBy().rule(),
                "you B1TCH, noob, see coolserver.net"));
    }

    @Test
    void aSlowedPlayerWaits() {
        rules.slow(player, 5, 1, 0);

        assertEquals(0, rules.waitSeconds(player, 1_000));
        assertEquals(3, rules.waitSeconds(player, 3_000));
        assertEquals(0, rules.waitSeconds(player, 6_000));
        assertEquals(0, rules.waitSeconds(player, 61_000));
        assertEquals(0, rules.waitSeconds(player, 61_500), "after the minute");
    }
}
