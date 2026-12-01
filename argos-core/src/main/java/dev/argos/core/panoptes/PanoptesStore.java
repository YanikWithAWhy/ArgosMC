package dev.argos.core.panoptes;

import dev.argos.core.support.Sql;
import dev.argos.protocol.rpc.PanoptesPlayer;
import dev.argos.protocol.rpc.PanoptesRules;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import dev.argos.core.players.AltLinks;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Panoptes' rules, word lists and what the rules did. */
@Repository
public class PanoptesStore {

    /**
     * @param triggers what the rule waits for, see {@link PanoptesRules}
     * @param blocks what it does, from top to bottom
     */
    public record Rule(long id, String name, List<String> triggers, List<PanoptesRules.Block> blocks, boolean enabled,
            boolean testMode, int sortOrder) {
    }

    public enum ListKind {
        /** One language of the LDNOOBW collection. */
        BUILTIN,
        URL,
        UPLOAD,
        /** The network's own words, typed in the Console. */
        OWN
    }

    public record WordList(long id, ListKind kind, String name, String language, String url, boolean enabled,
            List<String> words, Instant fetchedAt, String error) {
    }

    private static final String RULE_COLUMNS = "id, name, triggers, blocks, enabled, test_mode, sort_order";
    private static final String LIST_COLUMNS = "id, kind, name, language, url, enabled, words, fetched_at, error";

    private final JdbcClient jdbc;

    private final AltLinks altLinks;

    public PanoptesStore(JdbcClient jdbc, AltLinks altLinks) {
        this.jdbc = jdbc;
        this.altLinks = altLinks;
    }

    /** Whether the player's session of this login is stored, which the links found at login come with. */
    boolean hasOpenSession(UUID player) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM sessions WHERE player_uuid = ? AND ended_at IS NULL)")
                .param(player)
                .query(Boolean.class)
                .single();
    }

    public List<Rule> rules() {
        return jdbc.sql("SELECT " + RULE_COLUMNS + " FROM panoptes_rules ORDER BY sort_order, id")
                .query(PanoptesStore::rule)
                .list();
    }

    public Optional<Rule> rule(long id) {
        return jdbc.sql("SELECT " + RULE_COLUMNS + " FROM panoptes_rules WHERE id = ?").param(id)
                .query(PanoptesStore::rule).optional();
    }

    public long createRule(Rule rule) {
        return jdbc.sql("""
                INSERT INTO panoptes_rules (name, triggers, blocks, enabled, test_mode, sort_order)
                VALUES (?, ?::text[], ?::jsonb, ?, ?, (SELECT COALESCE(max(sort_order), 0) + 10 FROM panoptes_rules))
                RETURNING id
                """)
                .params(rule.name(), array(rule.triggers()), blocks(rule.blocks()), rule.enabled(), rule.testMode())
                .query(Long.class)
                .single();
    }

    public boolean updateRule(Rule rule) {
        return jdbc.sql("""
                UPDATE panoptes_rules SET name = ?, triggers = ?::text[], blocks = ?::jsonb, enabled = ?, test_mode = ?
                WHERE id = ?
                """)
                .params(rule.name(), array(rule.triggers()), blocks(rule.blocks()), rule.enabled(), rule.testMode(),
                        rule.id())
                .update() == 1;
    }

    /** Moves the rule one place up or down; rules run in this order. */
    public boolean move(long id, boolean up) {
        List<Long> order = new java.util.ArrayList<>(jdbc.sql("SELECT id FROM panoptes_rules ORDER BY sort_order, id")
                .query(Long.class).list());
        int at = order.indexOf(id);
        int to = up ? at - 1 : at + 1;
        if (at < 0 || to < 0 || to >= order.size()) {
            return false;
        }
        java.util.Collections.swap(order, at, to);
        for (int i = 0; i < order.size(); i++) {
            jdbc.sql("UPDATE panoptes_rules SET sort_order = ? WHERE id = ?").params((i + 1) * 10, order.get(i))
                    .update();
        }
        return true;
    }

    public boolean deleteRule(long id) {
        return jdbc.sql("DELETE FROM panoptes_rules WHERE id = ?").param(id).update() == 1;
    }

    public List<WordList> lists() {
        return jdbc.sql("SELECT " + LIST_COLUMNS + " FROM panoptes_word_lists ORDER BY kind = 'OWN' DESC, "
                        + "kind = 'BUILTIN', name")
                .query(PanoptesStore::list)
                .list();
    }

    public Optional<WordList> list(long id) {
        return jdbc.sql("SELECT " + LIST_COLUMNS + " FROM panoptes_word_lists WHERE id = ?").param(id)
                .query(PanoptesStore::list).optional();
    }

    /** Every word of the enabled lists, once. */
    public List<String> enabledWords() {
        return jdbc.sql("""
                SELECT DISTINCT word FROM panoptes_word_lists, unnest(words) AS word
                WHERE enabled AND word <> '' ORDER BY word
                """)
                .query(String.class)
                .list();
    }

    public long addList(ListKind kind, String name, String url, List<String> words) {
        return jdbc.sql("""
                INSERT INTO panoptes_word_lists (kind, name, url, words, fetched_at)
                VALUES (?, ?, ?, ?::text[], CASE WHEN ? THEN now() END)
                RETURNING id
                """)
                .params(kind.name(), name, url, array(words), !words.isEmpty())
                .query(Long.class)
                .single();
    }

    public boolean setEnabled(long id, boolean enabled) {
        return jdbc.sql("UPDATE panoptes_word_lists SET enabled = ? WHERE id = ?").params(enabled, id).update() == 1;
    }

    public void setWords(long id, List<String> words) {
        jdbc.sql("UPDATE panoptes_word_lists SET words = ?::text[], fetched_at = now(), error = NULL WHERE id = ?")
                .params(array(words), id)
                .update();
    }

    public void setError(long id, String error) {
        jdbc.sql("UPDATE panoptes_word_lists SET error = ?, fetched_at = now() WHERE id = ?").params(error, id).update();
    }

    public boolean deleteList(long id) {
        return jdbc.sql("DELETE FROM panoptes_word_lists WHERE id = ? AND kind IN ('URL', 'UPLOAD')").param(id)
                .update() == 1;
    }

    /** Enabled lists with a link that were never fetched, or not since {@code before}. */
    public List<WordList> due(Instant before) {
        return jdbc.sql("SELECT " + LIST_COLUMNS + """
                 FROM panoptes_word_lists
                WHERE enabled AND url IS NOT NULL AND (fetched_at IS NULL OR fetched_at < ?)
                """)
                .param(Sql.utc(before))
                .query(PanoptesStore::list)
                .list();
    }

    /** @param actions the actions the rule reached, as JSON */
    public long addHit(Instant at, UUID player, Long serverId, Long ruleId, String ruleName, String trigger,
            String text, String detail, boolean testMode, String actions, boolean counted, boolean reset) {
        return jdbc.sql("""
                INSERT INTO panoptes_hits (occurred_at, player_uuid, server_id, rule_id, rule_name, trigger, text, detail,
                                           test_mode, actions, counted, reset)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?)
                RETURNING id
                """)
                .params(Sql.utc(at), player, serverId, ruleId, ruleName, trigger, text, detail, testMode, actions,
                        counted, reset)
                .query(Long.class)
                .single();
    }

    /**
     * The player's hits that may still count for the enabled rules: per rule, within the longest window of its count
     * conditions and only as many as the highest of them asks for, newest first. One that started the count over is
     * enough to know that the ones before no longer count.
     */
    public List<PanoptesPlayer.Hit> countingHits(UUID player) {
        List<PanoptesPlayer.Hit> hits = new java.util.ArrayList<>();
        for (Rule rule : rules()) {
            int[] keep = {0, 0};
            keep(rule.blocks(), keep);
            if (!rule.enabled() || keep[1] == 0) {
                continue;
            }
            hits.addAll(jdbc.sql("""
                    SELECT occurred_at, reset, detail FROM panoptes_hits
                    WHERE player_uuid = ? AND rule_id = ? AND (counted OR reset)
                      AND occurred_at > now() - make_interval(mins => ?)
                    ORDER BY occurred_at DESC
                    LIMIT ?
                    """)
                    .params(player, rule.id(), keep[0], keep[1] + 1)
                    .query((rs, row) -> new PanoptesPlayer.Hit(rule.id(), Sql.instant(rs, "occurred_at").toEpochMilli(),
                            rs.getBoolean("reset"), rs.getString("detail")))
                    .list());
        }
        return hits;
    }

    /** The longest window, in minutes, and the highest count of the rule's count conditions. */
    private static void keep(List<PanoptesRules.Block> blocks, int[] keep) {
        for (PanoptesRules.Block block : blocks) {
            if (block.condition() != null) {
                keep(block.condition(), keep);
                keep(block.then(), keep);
                keep(block.otherwise(), keep);
            }
        }
    }

    private static void keep(PanoptesRules.Condition condition, int[] keep) {
        if ("count".equals(condition.type())) {
            keep[0] = Math.max(keep[0], condition.minutes() == null ? 10 : condition.minutes());
            keep[1] = Math.max(keep[1], condition.count(1));
        }
        condition.of().forEach(inner -> keep(inner, keep));
    }

    /** What the rules may ask about the player; {@code null} for a player the Core does not know. */
    public PanoptesPlayer.Facts facts(UUID player) {
        var basics = jdbc.sql("""
                SELECT p.first_seen, p.playtime_seconds + COALESCE((
                    SELECT extract(epoch FROM now() - s.started_at)::bigint FROM sessions s
                    WHERE s.player_uuid = p.uuid AND s.ended_at IS NULL ORDER BY s.started_at DESC LIMIT 1), 0) AS played,
                    (SELECT count(*) FROM cases c WHERE c.target_uuid = p.uuid AND c.status <> 'CLOSED') AS open_cases
                FROM players p WHERE p.uuid = ?
                """)
                .param(player)
                .query((rs, row) -> new Basics(Sql.instant(rs, "first_seen"), rs.getLong("played"),
                        rs.getInt("open_cases")))
                .optional();
        if (basics.isEmpty()) {
            return null;
        }
        List<Long> punishments = jdbc.sql("""
                SELECT starts_at FROM punishments
                WHERE target_uuid = ? AND revoked_at IS NULL AND starts_at > now() - interval '365 days'
                ORDER BY starts_at DESC LIMIT 200
                """)
                .param(player)
                .query((rs, row) -> Sql.instant(rs, "starts_at").toEpochMilli())
                .list();
        return new PanoptesPlayer.Facts(basics.get().playedSeconds() / 60, basics.get().firstSeen().toEpochMilli(),
                punishments, basics.get().openCases(), altLinks.bannedPartners(player).size());
    }

    private record Basics(Instant firstSeen, long playedSeconds, int openCases) {
    }

    private static Rule rule(ResultSet rs, int row) throws SQLException {
        return new Rule(rs.getLong("id"), rs.getString("name"), strings(rs.getArray("triggers")),
                blocks(rs.getString("blocks")), rs.getBoolean("enabled"), rs.getBoolean("test_mode"),
                rs.getInt("sort_order"));
    }

    private static WordList list(ResultSet rs, int row) throws SQLException {
        return new WordList(rs.getLong("id"), ListKind.valueOf(rs.getString("kind")), rs.getString("name"),
                rs.getString("language"), rs.getString("url"), rs.getBoolean("enabled"), strings(rs.getArray("words")),
                Sql.instant(rs, "fetched_at"), rs.getString("error"));
    }

    private static List<String> strings(Array array) throws SQLException {
        return array == null ? List.of() : Arrays.asList((String[]) array.getArray());
    }

    private static final com.google.gson.Gson GSON = new com.google.gson.Gson();

    /** The blocks as JSON, in the form the Agents read. */
    public static String blocks(List<PanoptesRules.Block> blocks) {
        return GSON.toJson(blocks);
    }

    public static List<PanoptesRules.Block> blocks(String json) {
        PanoptesRules.Block[] blocks = GSON.fromJson(json, PanoptesRules.Block[].class);
        return blocks == null ? List.of() : List.of(blocks);
    }

    /** A Postgres array literal, every element quoted. */
    static String array(List<String> values) {
        StringBuilder out = new StringBuilder("{");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append('"').append(values.get(i).replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
        }
        return out.append('}').toString();
    }
}
