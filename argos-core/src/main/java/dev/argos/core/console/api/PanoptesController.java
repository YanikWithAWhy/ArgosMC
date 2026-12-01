package dev.argos.core.console.api;

import com.fasterxml.jackson.annotation.JsonRawValue;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.panoptes.PanoptesStore;
import dev.argos.core.panoptes.PanoptesStore.ListKind;
import dev.argos.core.panoptes.RulesPublisher;
import dev.argos.core.panoptes.WordListFetcher;
import dev.argos.core.staff.Permission;
import dev.argos.core.support.Sql;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.PanoptesRules;
import dev.argos.protocol.rpc.PanoptesRules.Action;
import dev.argos.protocol.rpc.PanoptesRules.Block;
import dev.argos.protocol.rpc.PanoptesRules.Condition;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Panoptes in the Console: its rules, the word lists, and what the rules did. Everyone who sees cases sees what they
 * did; changing rules and lists needs {@link Permission#PANOPTES_MANAGE}, and a rule that runs console commands
 * also {@link Permission#PANOPTES_COMMANDS}.
 */
@RestController
@RequestMapping("/api/panoptes")
class PanoptesController {

    static final int HIT_PAGE = 100;
    static final int MAX_BLOCKS = 200;
    static final int MAX_DEPTH = 8;
    static final int MAX_VALUES = 200;
    static final Set<String> DAYS = Set.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN");
    private static final Pattern PERMISSION = Pattern.compile("[A-Za-z0-9._*-]{1,100}");
    private static final Gson GSON = new Gson();
    static final int MAX_OWN_WORDS = 5_000;
    static final int MAX_UPLOAD = 2 * 1024 * 1024;

    private final PanoptesStore store;
    private final RulesPublisher publisher;
    private final WordListFetcher fetcher;
    private final AuditLog audit;
    private final Access access;
    private final JdbcClient jdbc;

    PanoptesController(PanoptesStore store, RulesPublisher publisher, WordListFetcher fetcher, AuditLog audit,
            Access access, JdbcClient jdbc) {
        this.store = store;
        this.publisher = publisher;
        this.fetcher = fetcher;
        this.audit = audit;
        this.access = access;
        this.jdbc = jdbc;
    }

    /** @param words only for the network's own list; other lists are too long to send around */
    record ListView(long id, ListKind kind, String name, String language, String url, boolean enabled, int size,
            List<String> words, Instant fetchedAt, String error) {
    }

    /** @param blocks as the Agents read them, see {@link PanoptesRules} */
    record RuleView(long id, String name, List<String> triggers, @JsonRawValue String blocks, boolean enabled,
            boolean testMode) {
    }

    /**
     * @param mayManage whether the user may change rules and lists
     * @param mayCommand whether the user may give rules console commands
     */
    record Overview(List<RuleView> rules, List<ListView> lists, boolean mayManage, boolean mayCommand) {
    }

    /** @param actions what the rule did, or would have done in test mode */
    record Hit(long id, Instant at, Views.PlayerRef player, String server, Long ruleId, String rule, String trigger,
            String text, String detail, boolean testMode, @JsonRawValue String actions, Long caseId) {
    }

    record Hits(List<Hit> hits, Long next) {
    }

    /** @param blocks as in {@link PanoptesRules}: {@code {"if": ..., "then": [...], "else": [...]}} or {@code {"do": ...}} */
    record RuleBody(String name, List<String> triggers, Object blocks, Boolean enabled, Boolean testMode) {
    }

    record ListBody(String name, String url, String text) {
    }

    record ListChange(Boolean enabled, List<String> words) {
    }

    /** Whoever manages Panoptes reads it too. */
    private void requireReading(ConsoleUser user) {
        access.require(user, user.role().has(Permission.PANOPTES_MANAGE) ? Permission.PANOPTES_MANAGE
                : Permission.PANOPTES_VIEW);
    }

    @GetMapping
    Overview overview(ConsoleUser user) {
        requireReading(user);
        List<ListView> lists = store.lists().stream()
                .map(list -> new ListView(list.id(), list.kind(), list.name(), list.language(), list.url(),
                        list.enabled(), list.words().size(), list.kind() == ListKind.OWN ? list.words() : null,
                        list.fetchedAt(), list.error()))
                .toList();
        List<RuleView> rules = store.rules().stream()
                .map(rule -> new RuleView(rule.id(), rule.name(), rule.triggers(), PanoptesStore.blocks(rule.blocks()),
                        rule.enabled(), rule.testMode()))
                .toList();
        return new Overview(rules, lists, user.role().has(Permission.PANOPTES_MANAGE),
                user.role().has(Permission.PANOPTES_COMMANDS));
    }

    /** Newest first; {@code rule} narrows to one rule. */
    @GetMapping("/hits")
    Hits hits(ConsoleUser user, @RequestParam(required = false) Long rule, @RequestParam(required = false) Long before) {
        requireReading(user);
        List<Object> params = new ArrayList<>();
        StringBuilder where = new StringBuilder("TRUE");
        if (rule != null) {
            where.append(" AND h.rule_id = ?");
            params.add(rule);
        }
        if (before != null) {
            where.append(" AND h.id < ?");
            params.add(before);
        }
        params.add(HIT_PAGE);
        List<Hit> hits = jdbc.sql("""
                SELECT h.id, h.occurred_at, h.player_uuid, p.name, s.name AS server, h.rule_id, h.rule_name,
                       h.trigger, h.text, h.detail, h.test_mode, h.actions, h.case_id
                FROM panoptes_hits h JOIN players p ON p.uuid = h.player_uuid
                LEFT JOIN servers s ON s.id = h.server_id
                """ + " WHERE " + where + " ORDER BY h.id DESC LIMIT ?")
                .params(params)
                .query((rs, row) -> new Hit(rs.getLong("id"), Sql.instant(rs, "occurred_at"),
                        new Views.PlayerRef(rs.getObject("player_uuid", UUID.class), rs.getString("name")),
                        rs.getString("server"), rs.getObject("rule_id", Long.class), rs.getString("rule_name"),
                        rs.getString("trigger"), rs.getString("text"), rs.getString("detail"),
                        rs.getBoolean("test_mode"), rs.getString("actions"), rs.getObject("case_id", Long.class)))
                .list();
        return new Hits(hits, hits.size() == HIT_PAGE ? hits.getLast().id() : null);
    }

    @PostMapping("/rules")
    Overview createRule(ConsoleUser user, @RequestBody RuleBody body) {
        access.require(user, Permission.PANOPTES_MANAGE);
        PanoptesStore.Rule rule = validate(user, 0, body);
        long id = store.createRule(rule);
        changed(user, "panoptes_rule_created", rule.name(), id);
        return overview(user);
    }

    @PutMapping("/rules/{id}")
    Overview updateRule(ConsoleUser user, @PathVariable long id, @RequestBody RuleBody body) {
        access.require(user, Permission.PANOPTES_MANAGE);
        PanoptesStore.Rule rule = validate(user, id, body);
        if (!store.updateRule(rule)) {
            throw new RequestException(ErrorCodes.NOT_FOUND, "There is no such rule");
        }
        changed(user, "panoptes_rule_updated", rule.name(), id);
        return overview(user);
    }

    /** Rules run from top to bottom; a rule that stops the others belongs above them. */
    @PostMapping("/rules/{id}/move")
    Overview moveRule(ConsoleUser user, @PathVariable long id, @RequestParam boolean up) {
        access.require(user, Permission.PANOPTES_MANAGE);
        String name = store.rule(id).map(PanoptesStore.Rule::name)
                .orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "There is no such rule"));
        if (store.move(id, up)) {
            changed(user, "panoptes_rule_moved", name, id);
        }
        return overview(user);
    }

    @DeleteMapping("/rules/{id}")
    Overview deleteRule(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.PANOPTES_MANAGE);
        String name = store.rule(id).map(PanoptesStore.Rule::name)
                .orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "There is no such rule"));
        store.deleteRule(id);
        changed(user, "panoptes_rule_deleted", name, id);
        return overview(user);
    }

    /** A list from a link: fetched at once, then once a day. */
    @PostMapping("/lists")
    Overview addLink(ConsoleUser user, @RequestBody ListBody body) {
        access.require(user, Permission.PANOPTES_MANAGE);
        String url = body.url() == null ? "" : body.url().strip();
        if (!url.toLowerCase(Locale.ROOT).startsWith("https://") || url.length() > 500) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Give a link starting with https://");
        }
        long id = store.addList(ListKind.URL, name(body.name(), url), url, List.of());
        store.list(id).ifPresent(fetcher::refresh);
        changed(user, "panoptes_list_added", url, id);
        return overview(user);
    }

    /** A list from a text file: one word or phrase per line, or a JSON array. */
    @PostMapping("/lists/upload")
    Overview upload(ConsoleUser user, @RequestBody ListBody body) {
        access.require(user, Permission.PANOPTES_MANAGE);
        if (body.text() == null || body.text().isBlank() || body.text().length() > MAX_UPLOAD) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Choose a text file of up to 2 MB");
        }
        List<String> words;
        try {
            words = WordListFetcher.parse(body.text());
        } catch (RuntimeException e) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "This is not a word list: " + e.getMessage());
        }
        long id = store.addList(ListKind.UPLOAD, name(body.name(), "Uploaded list"), null, words);
        changed(user, "panoptes_list_added", body.name(), id);
        return overview(user);
    }

    @PutMapping("/lists/{id}")
    Overview changeList(ConsoleUser user, @PathVariable long id, @RequestBody ListChange change) {
        access.require(user, Permission.PANOPTES_MANAGE);
        PanoptesStore.WordList list = store.list(id)
                .orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "There is no such word list"));
        if (change.enabled() != null) {
            store.setEnabled(id, change.enabled());
            if (change.enabled() && list.url() != null && list.fetchedAt() == null) {
                store.list(id).ifPresent(fetcher::refresh);
            }
        }
        if (change.words() != null) {
            if (list.kind() != ListKind.OWN) {
                throw new RequestException(ErrorCodes.INVALID_REQUEST, "Only the own words can be edited here");
            }
            List<String> words = WordListFetcher.parse(String.join("\n", change.words()));
            if (words.size() > MAX_OWN_WORDS) {
                throw new RequestException(ErrorCodes.INVALID_REQUEST, "Keep the own words under " + MAX_OWN_WORDS);
            }
            store.setWords(id, words);
        }
        changed(user, "panoptes_list_changed", list.name(), id);
        return overview(user);
    }

    @PostMapping("/lists/{id}/refresh")
    Overview refresh(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.PANOPTES_MANAGE);
        PanoptesStore.WordList list = store.list(id).filter(found -> found.url() != null)
                .orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "There is no such list with a link"));
        fetcher.refresh(list);
        publisher.publish();
        return overview(user);
    }

    @DeleteMapping("/lists/{id}")
    Overview deleteList(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.PANOPTES_MANAGE);
        String name = store.list(id).map(PanoptesStore.WordList::name).orElse(null);
        if (!store.deleteList(id)) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST,
                    "Only lists added by link or upload can be removed; switch the others off");
        }
        changed(user, "panoptes_list_removed", name, id);
        return overview(user);
    }

    private void changed(ConsoleUser user, String action, String name, long id) {
        JsonObject details = new JsonObject();
        details.addProperty("id", id);
        details.addProperty("name", name);
        audit.record(user.id(), action, null, details);
        publisher.publish();
    }

    private static String name(String given, String fallback) {
        String name = given == null || given.isBlank() ? fallback : given.strip();
        return name.length() > 64 ? name.substring(0, 64) : name;
    }

    private PanoptesStore.Rule validate(ConsoleUser user, long id, RuleBody body) {
        String name = body.name() == null ? "" : body.name().strip();
        if (name.isEmpty() || name.length() > 64) {
            throw invalid("Give the rule a name of up to 64 characters");
        }
        List<String> triggers = body.triggers() == null ? List.of() : body.triggers().stream()
                .map(value -> String.valueOf(value).toLowerCase(Locale.ROOT)).distinct().toList();
        if (triggers.isEmpty() || !PanoptesRules.TRIGGERS.containsAll(triggers)) {
            throw invalid("Choose what the rule waits for");
        }
        List<Block> blocks;
        try {
            Block[] parsed = GSON.fromJson(GSON.toJsonTree(body.blocks() == null ? List.of() : body.blocks()),
                    Block[].class);
            blocks = parsed == null ? List.of() : List.of(parsed);
        } catch (JsonParseException | IllegalStateException | NumberFormatException | NullPointerException e) {
            throw invalid("The rule's blocks are not readable");
        }
        if (blocks.isEmpty()) {
            throw invalid("Give the rule something to do");
        }
        Check check = new Check(user, triggers.stream().anyMatch(PanoptesRules.TEXT_TRIGGERS::contains),
                triggers.stream().anyMatch(PanoptesRules.PUNISHMENT_TRIGGERS::contains));
        check.blocks(blocks, 1);
        if (check.actions == 0) {
            throw invalid("Give the rule at least one action");
        }
        return new PanoptesStore.Rule(id, name, triggers, blocks, body.enabled() == null || body.enabled(),
                body.testMode() == null || body.testMode(), 0);
    }

    /** Checks a rule's blocks, all the way down. */
    private final class Check {

        final ConsoleUser user;
        final boolean text;
        /** The rule waits for punishments, so it may not punish itself. */
        final boolean punishments;
        int count;
        int actions;

        Check(ConsoleUser user, boolean text, boolean punishments) {
            this.user = user;
            this.text = text;
            this.punishments = punishments;
        }

        void blocks(List<Block> blocks, int depth) {
            if (depth > MAX_DEPTH) {
                throw invalid("Nest the blocks at most " + MAX_DEPTH + " deep");
            }
            for (Block block : blocks) {
                if (block == null || ++count > MAX_BLOCKS) {
                    throw invalid("Keep the rule under " + MAX_BLOCKS + " blocks");
                }
                if ((block.condition() == null) == (block.action() == null)) {
                    throw invalid("Each block is either a condition or an action");
                }
                if (block.action() != null) {
                    action(block.action());
                } else {
                    condition(block.condition(), depth);
                    blocks(block.then(), depth + 1);
                    blocks(block.otherwise(), depth + 1);
                }
            }
        }

        void condition(Condition condition, int depth) {
            if (condition == null || condition.type() == null || !PanoptesRules.CONDITIONS.contains(condition.type())) {
                throw invalid("Choose what each condition checks");
            }
            if (++count > MAX_BLOCKS || depth > MAX_DEPTH * 2) {
                throw invalid("Keep the rule under " + MAX_BLOCKS + " blocks");
            }
            if (PanoptesRules.TEXT_CONDITIONS.contains(condition.type()) && !text) {
                throw invalid("Conditions about the text need a trigger with a text, such as chat");
            }
            if (condition.values().size() > MAX_VALUES
                    || condition.values().stream().anyMatch(value -> value == null || value.length() > 100)) {
                throw invalid("Keep lists in conditions under " + MAX_VALUES + " entries of up to 100 characters");
            }
            if (condition.text() != null && condition.text().length() > 300) {
                throw invalid("Keep texts in conditions under 300 characters");
            }
            switch (condition.type()) {
                case "all", "any" -> {
                    if (condition.of().isEmpty()) {
                        throw invalid("A group needs conditions in it");
                    }
                    condition.of().forEach(inner -> condition(inner, depth + 1));
                }
                case "contains", "server", "world", "gamemode", "detail" -> {
                    if (condition.values().stream().allMatch(String::isBlank)) {
                        throw invalid("Give the condition at least one value");
                    }
                }
                case "pattern" -> {
                    if (condition.text() == null || condition.text().isBlank()) {
                        throw invalid("Give the pattern");
                    }
                    try {
                        Pattern.compile(condition.text());
                    } catch (PatternSyntaxException e) {
                        throw invalid("The pattern is not valid: " + e.getDescription());
                    }
                }
                case "caps" -> {
                    bounded(condition.percent(), 70, 50, 100, "percent of capitals");
                    bounded(condition.count(), 8, 1, 500, "number of letters");
                }
                case "repeat" -> {
                    bounded(condition.count(), 3, 2, 50, "number of repeats");
                    bounded(condition.seconds(), 30, 1, 3600, "seconds");
                }
                case "flood" -> {
                    bounded(condition.count(), 5, 1, 100, "number of messages");
                    bounded(condition.seconds(), 5, 1, 3600, "seconds");
                }
                case "length" -> bounded(condition.count(), 100, 1, 10_000, "length");
                case "count" -> {
                    bounded(condition.count(), 1, 1, 1000, "count");
                    if (condition.minutes() != null && (condition.minutes() < 1 || condition.minutes() > 525_600)) {
                        throw invalid("Count within a time span of a minute up to a year");
                    }
                }
                case "time" -> {
                    time(condition.from());
                    time(condition.to());
                    if (!DAYS.containsAll(condition.values().stream().map(day -> day.toUpperCase(Locale.ROOT))
                            .toList())) {
                        throw invalid("Days are MON, TUE, WED, THU, FRI, SAT or SUN");
                    }
                }
                case "playtime", "first_seen" -> bounded(condition.hours(), 1, 0, 100_000, "hours");
                case "punishments" -> {
                    bounded(condition.count(), 1, 1, 1000, "number of punishments");
                    bounded(condition.days(), 365, 1, 365, "days");
                }
                case "reports" -> bounded(condition.count(), 1, 1, 100, "number of open cases");
                case "banned_alt" -> bounded(condition.count(), 1, 1, 10, "number of banned accounts");
                case "permission" -> {
                    if (condition.text() == null || !PERMISSION.matcher(condition.text().strip()).matches()) {
                        throw invalid("Give a permission, such as argos.panoptes.links");
                    }
                }
                default -> {
                }
            }
        }

        void action(Action action) {
            if (action.type() == null || !PanoptesRules.ACTIONS.contains(action.type())) {
                throw invalid("Choose what each action does");
            }
            actions++;
            if (action.text() != null && action.text().length() > 256) {
                throw invalid("Keep texts in actions under 256 characters");
            }
            if (punishments && PanoptesRules.PUNISHING.contains(action.type())) {
                throw invalid("A rule that waits for punishments cannot punish, kick or mute, or it would set itself "
                        + "off again");
            }
            switch (action.type()) {
                case PanoptesRules.MESSAGE -> {
                    if (action.text() == null || action.text().isBlank()) {
                        throw invalid("Give the message for the player");
                    }
                }
                case PanoptesRules.SLOW -> {
                    bounded(action.seconds(), 5, 1, 600, "seconds between messages");
                    bounded(action.minutes(), 5, 1, 1440, "minutes");
                }
                case PanoptesRules.MUTE -> bounded(action.minutes(), 10, 1, PanoptesRules.MAX_MUTE_MINUTES,
                        "minutes of the mute");
                case PanoptesRules.PUNISH -> {
                    if (action.reasonId() == null || !jdbc.sql(
                            "SELECT EXISTS (SELECT 1 FROM punishment_reasons WHERE id = ? AND active)")
                            .param(action.reasonId()).query(Boolean.class).single()) {
                        throw invalid("Choose a reason from the catalogue for every punishment");
                    }
                }
                case PanoptesRules.COMMAND_ACTION -> {
                    access.require(user, Permission.PANOPTES_COMMANDS);
                    if (action.text() == null || action.text().isBlank()) {
                        throw invalid("Give the command to run");
                    }
                }
                default -> {
                }
            }
        }

        private static void time(String value) {
            if (value == null || value.isBlank()) {
                return;
            }
            try {
                LocalTime.parse(value.strip());
            } catch (DateTimeParseException e) {
                throw invalid("Give times as HH:mm, such as 22:00");
            }
        }
    }

    private static RequestException invalid(String message) {
        return new RequestException(ErrorCodes.INVALID_REQUEST, message);
    }

    private static int bounded(Integer value, int fallback, int min, int max, String what) {
        int given = value == null ? fallback : value;
        if (given < min || given > max) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Keep the " + what + " between " + min + " and "
                    + max);
        }
        return given;
    }
}
