package dev.argos.agent.panoptes;

import dev.argos.protocol.rpc.PanoptesPlayer;
import dev.argos.protocol.rpc.PanoptesRules;
import dev.argos.protocol.rpc.PanoptesRules.Action;
import dev.argos.protocol.rpc.PanoptesRules.Block;
import dev.argos.protocol.rpc.PanoptesRules.Condition;
import dev.argos.protocol.rpc.PanoptesRules.Rule;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Panoptes on the game server: runs the rules from the Core when one of their triggers happens, before anyone sees
 * what a player wrote. Thread-safe; chat arrives on its own threads, flags on the anticheats'.
 */
public final class RuleEngine {

    /** Messages per player kept for repeat and flood; more than any rule looks back on. */
    private static final int REMEMBERED = 30;
    private static final long REMEMBER_MILLIS = 300_000;
    /** Patterns run on at most this much text, so a costly pattern cannot hold up the chat for long. */
    static final int MAX_TEXT = 256;
    /** The longest window a count may look back on: a year. */
    static final long MAX_COUNT_MINUTES = 525_600;
    private static final Pattern LINK = Pattern.compile(
            "(https?://|www\\.)\\S+|\\b[\\p{L}\\p{N}-]{2,}\\s*(\\.|\\(dot\\)|\\[dot\\])\\s*(com|net|org|de|eu|gg|io|me|co|uk|fr|nl|ru|tk|xyz|info|biz|tv|us|at|ch|pl|es|it|be|dk|se|no|fi|cz)\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /**
     * What a trigger is about.
     *
     * @param text what the player wrote, {@code null} for triggers without a text
     * @param detail the check of a flag, the category of a report, the name of a command, the victim of a kill
     * @param permission whether the player has a permission
     * @param staff whether the player has a staff role in Argos
     */
    public record Context(String trigger, UUID player, String text, String detail, String world, String gameMode,
            Predicate<String> permission, long now, boolean staff) {
    }

    /**
     * What one rule did.
     *
     * @param actions every action reached, in order
     * @param counted the rule's count went up
     * @param reset the rule's count started over
     * @param reason why the text was stopped, for the player: the kind of the last text condition that held
     */
    public record Fired(Rule rule, List<Action> actions, boolean counted, boolean reset, String reason) {

        boolean did(String type) {
            return actions.stream().anyMatch(action -> type.equals(action.type()));
        }
    }

    /**
     * What all rules together decided.
     *
     * @param textAction the strongest of warn, censor, block and shadow of the rules not in test mode, {@code null}
     *     if none
     * @param decidedBy the rule that chose it
     * @param fired every rule that did something or counted, also those in test mode
     */
    public record Outcome(String textAction, Fired decidedBy, List<Fired> fired) {

        static final Outcome NONE = new Outcome(null, null, List.of());

        /** Whether others must not see the text. */
        public boolean stopped() {
            return PanoptesRules.BLOCK.equals(textAction) || PanoptesRules.SHADOW.equals(textAction);
        }

        /** The actions to carry out on this server: those of the rules not in test mode. */
        public List<Action> actions() {
            return fired.stream().filter(fired -> !fired.rule().testMode()).flatMap(fired -> fired.actions().stream())
                    .toList();
        }
    }

    /** A list of words and phrases in comparable form. */
    record Words(Set<String> words, Set<String> collapsed, List<String> phrases) {

        static final Words NONE = new Words(Set.of(), Set.of(), List.of());

        static Words of(List<String> entries) {
            Set<String> words = new HashSet<>();
            Set<String> collapsed = new HashSet<>();
            List<String> phrases = new ArrayList<>();
            for (String raw : entries) {
                String entry = Normalizer.entry(raw);
                if (entry.isEmpty()) {
                    continue;
                }
                if (entry.contains(" ")) {
                    phrases.add(" " + entry + " ");
                } else {
                    words.add(entry);
                    collapsed.add(Normalizer.collapse(entry));
                }
            }
            return new Words(Set.copyOf(words), Set.copyOf(collapsed), List.copyOf(phrases));
        }

        /** Whether this one word, in comparable form, is listed. */
        boolean listed(String word) {
            String collapsedWord = Normalizer.collapse(word);
            // Only stretched words are compared stretched: "as" must not match "ass".
            return words.contains(word) || !collapsedWord.equals(word) && collapsed.contains(collapsedWord);
        }

        boolean foundIn(String text) {
            List<String> found = Normalizer.words(text);
            for (String word : found) {
                if (listed(word)) {
                    return true;
                }
            }
            for (String run : Normalizer.spelled(text)) {
                for (int start = 0; start < run.length(); start++) {
                    for (int end = start + 3; end <= Math.min(run.length(), start + 30); end++) {
                        if (words.contains(run.substring(start, end))) {
                            return true;
                        }
                    }
                }
            }
            if (!phrases.isEmpty()) {
                String joined = " " + String.join(" ", found) + " ";
                for (String phrase : phrases) {
                    if (joined.contains(phrase)) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    /**
     * The rules, ready to run.
     *
     * @param byTrigger the rules of each trigger, in order
     * @param contains the words of each {@code contains} condition
     * @param patterns the pattern of each {@code pattern} condition; missing if it does not compile
     * @param censored what a rule's {@code censor} replaces: its contains words, and the lists if it looks for them
     */
    private record Compiled(Map<String, List<Rule>> byTrigger, Words words, Map<Condition, Words> contains,
            Map<Condition, Pattern> patterns, Map<Rule, Censored> censored, Map<Long, Keep> keep) {

        static final Compiled EMPTY = new Compiled(Map.of(), Words.NONE, Map.of(), Map.of(), Map.of(), Map.of());
    }

    /**
     * How much of a rule's count is kept: the longest window of its count conditions, and as many times as the
     * highest of them asks for. Whether n times fall within a window only needs the n newest.
     */
    record Keep(long millis, int times) {

        static final Keep NONE = new Keep(0, 0);
    }

    private record Censored(boolean lists, List<Words> words, List<Pattern> patterns) {
    }

    private record Sent(String text, long at) {
    }

    /**
     * The hits of one rule on one player that count: those after the count last started over, all together and by
     * the trigger's detail, for counts of the same detail.
     */
    private static final class Count {

        /** So a player who kills many different players cannot fill the memory. */
        static final int MAX_DETAILS = 64;

        final TreeSet<Long> times = new TreeSet<>();
        final Map<String, TreeSet<Long>> byDetail = new java.util.LinkedHashMap<>();
        long resetAt = Long.MIN_VALUE;

        void reset(long at) {
            resetAt = Math.max(resetAt, at);
            times.headSet(at, true).clear();
            byDetail.values().forEach(detail -> detail.headSet(at, true).clear());
            byDetail.values().removeIf(TreeSet::isEmpty);
        }

        void add(long at, String detail, Keep keep) {
            add(times, at, keep);
            if (detail != null) {
                String key = detail.toLowerCase(Locale.ROOT);
                TreeSet<Long> own = byDetail.remove(key);
                own = own == null ? new TreeSet<>() : own;
                add(own, at, keep);
                // The detail seen last goes to the end; the one not seen longest goes first.
                byDetail.put(key, own);
                while (byDetail.size() > MAX_DETAILS) {
                    byDetail.remove(byDetail.keySet().iterator().next());
                }
            }
        }

        TreeSet<Long> of(String detail) {
            return detail == null ? new TreeSet<>() : byDetail.getOrDefault(detail.toLowerCase(Locale.ROOT),
                    new TreeSet<>());
        }

        private static void add(TreeSet<Long> into, long at, Keep keep) {
            if (keep.millis() > 0) {
                into.headSet(at - keep.millis()).clear();
            }
            into.add(at);
            while (into.size() > Math.max(1, keep.times())) {
                into.pollFirst();
            }
        }
    }

    private record Facts(PanoptesPlayer.Facts facts, long receivedAt) {
    }

    private record Slow(long intervalMillis, long until) {
    }

    private final Supplier<String> serverName;
    private final ZoneId zone;
    private volatile Compiled compiled = Compiled.EMPTY;
    private final Map<UUID, Deque<Sent>> recent = new ConcurrentHashMap<>();
    /** When each rule counted each player; hits on other servers come from the Core. */
    private final Map<UUID, Map<Long, Count>> counts = new ConcurrentHashMap<>();
    private final Map<UUID, Facts> facts = new ConcurrentHashMap<>();
    private final Map<UUID, Slow> slowed = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastSpoken = new ConcurrentHashMap<>();

    public RuleEngine(Supplier<String> serverName, ZoneId zone) {
        this.serverName = serverName;
        this.zone = zone;
    }

    public void update(PanoptesRules rules) {
        Map<String, List<Rule>> byTrigger = new java.util.HashMap<>();
        Map<Condition, Words> contains = new IdentityHashMap<>();
        Map<Condition, Pattern> patterns = new IdentityHashMap<>();
        Map<Rule, Censored> censored = new IdentityHashMap<>();
        Map<Long, Keep> keep = new java.util.HashMap<>();
        for (Rule rule : rules.rules()) {
            for (String trigger : rule.triggers()) {
                byTrigger.computeIfAbsent(trigger, ignored -> new ArrayList<>()).add(rule);
            }
            List<Condition> conditions = new ArrayList<>();
            collect(rule.blocks(), conditions);
            boolean lists = false;
            long keepMinutes = 0;
            int keepTimes = 0;
            List<Words> words = new ArrayList<>();
            List<Pattern> rulePatterns = new ArrayList<>();
            for (Condition condition : conditions) {
                switch (condition.type()) {
                    case "words" -> lists = true;
                    case "count" -> {
                        keepMinutes = Math.max(keepMinutes, Math.min(MAX_COUNT_MINUTES,
                                condition.minutes() == null ? 10 : condition.minutes()));
                        keepTimes = Math.max(keepTimes, condition.count(1));
                    }
                    case "contains" -> {
                        Words entries = Words.of(condition.values());
                        contains.put(condition, entries);
                        words.add(entries);
                    }
                    case "pattern" -> {
                        try {
                            Pattern pattern = Pattern.compile(String.valueOf(condition.text()),
                                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
                            patterns.put(condition, pattern);
                            rulePatterns.add(pattern);
                        } catch (PatternSyntaxException e) {
                            // The Console checks patterns; one that still fails never holds.
                        }
                    }
                    case "links" -> rulePatterns.add(LINK);
                    default -> {
                    }
                }
            }
            censored.put(rule, new Censored(lists, List.copyOf(words), List.copyOf(rulePatterns)));
            keep.put(rule.id(), new Keep(keepMinutes * 60_000L, keepTimes));
        }
        byTrigger.replaceAll((trigger, list) -> List.copyOf(list));
        compiled = new Compiled(Map.copyOf(byTrigger), Words.of(rules.words()), contains, patterns, censored,
                Map.copyOf(keep));
    }

    private static void collect(List<Block> blocks, List<Condition> into) {
        for (Block block : blocks) {
            if (block.condition() != null) {
                collectCondition(block.condition(), into);
                collect(block.then(), into);
                collect(block.otherwise(), into);
            }
        }
    }

    private static void collectCondition(Condition condition, List<Condition> into) {
        into.add(condition);
        condition.of().forEach(inner -> collectCondition(inner, into));
    }

    /** Whether any rule waits for this trigger; without one, nothing needs to be prepared. */
    public boolean watches(String trigger) {
        return compiled.byTrigger().containsKey(trigger);
    }

    /** Runs the rules of the trigger. */
    public Outcome run(Context context) {
        Compiled current = compiled;
        List<Rule> rules = current.byTrigger().getOrDefault(context.trigger(), List.of());
        boolean spoken = PanoptesRules.CHAT.equals(context.trigger()) || PanoptesRules.PRIVATE.equals(context.trigger());
        List<Sent> earlier = spoken && context.text() != null
                ? remember(context.player(), context.text(), context.now()) : List.of();
        if (rules.isEmpty()) {
            return Outcome.NONE;
        }
        String textAction = null;
        Fired decidedBy = null;
        List<Fired> fired = new ArrayList<>();
        for (Rule rule : rules) {
            Run run = new Run(current, rule, context, earlier);
            run.walk(rule.blocks());
            if (run.actions.isEmpty() && !run.counted && !run.reset) {
                continue;
            }
            Fired done = new Fired(rule, List.copyOf(run.actions), run.counted, run.reset, run.reason);
            fired.add(done);
            if (!rule.testMode()) {
                for (Action action : run.actions) {
                    int strength = PanoptesRules.strength(action.type());
                    if (strength > 0 && (textAction == null || strength > PanoptesRules.strength(textAction))) {
                        textAction = action.type();
                        decidedBy = done;
                    }
                }
                if (done.did(PanoptesRules.STOP)) {
                    break;
                }
            }
        }
        return fired.isEmpty() ? Outcome.NONE : new Outcome(textAction, decidedBy, List.copyOf(fired));
    }

    /** One rule running for one trigger. */
    private final class Run {

        final Compiled current;
        final Rule rule;
        final Context context;
        final List<Sent> earlier;
        final List<Action> actions = new ArrayList<>();
        boolean counted;
        boolean reset;
        boolean stopped;
        String reason;

        Run(Compiled current, Rule rule, Context context, List<Sent> earlier) {
            this.current = current;
            this.rule = rule;
            this.context = context;
            this.earlier = earlier;
        }

        void walk(List<Block> blocks) {
            for (Block block : blocks) {
                if (stopped) {
                    return;
                }
                if (block.action() != null) {
                    act(block.action());
                } else if (block.condition() != null) {
                    walk(holds(block.condition()) ? block.then() : block.otherwise());
                }
            }
        }

        void act(Action action) {
            actions.add(action);
            switch (action.type()) {
                case PanoptesRules.RESET_COUNT -> {
                    Count count = RuleEngine.this.count(context.player(), rule.id());
                    synchronized (count) {
                        count.reset(context.now());
                    }
                    reset = true;
                }
                case PanoptesRules.STOP -> stopped = true;
                default -> {
                }
            }
        }

        boolean holds(Condition condition) {
            boolean holds = check(condition);
            if (holds && !condition.not() && PanoptesRules.TEXT_CONDITIONS.contains(condition.type())) {
                reason = condition.type();
            }
            return holds != condition.not();
        }

        private boolean check(Condition condition) {
            String text = context.text();
            if (PanoptesRules.TEXT_CONDITIONS.contains(condition.type()) && (text == null || text.isBlank())) {
                return false;
            }
            long now = context.now();
            return switch (condition.type()) {
                case "all" -> condition.of().stream().allMatch(this::holds);
                case "any" -> condition.of().stream().anyMatch(this::holds);
                case "words" -> current.words().foundIn(text);
                case "contains" -> current.contains().getOrDefault(condition, Words.NONE).foundIn(text);
                case "pattern" -> {
                    Pattern pattern = current.patterns().get(condition);
                    yield pattern != null && pattern.matcher(shortened(text)).find();
                }
                case "links" -> LINK.matcher(shortened(text)).find();
                case "caps" -> shouting(text, condition.percent() == null ? 70 : condition.percent(),
                        condition.count(8));
                case "repeat" -> repeated(text, earlier, now, condition.count(3), seconds(condition, 30));
                case "flood" -> earlier.stream().filter(sent -> now - sent.at() <= seconds(condition, 5) * 1000L)
                        .count() + 1 > condition.count(5);
                case "length" -> text.length() >= condition.count(100);
                case "count" -> count(condition) >= condition.count(1);
                case "time" -> inTime(condition, now);
                case "playtime" -> {
                    Facts known = facts.get(context.player());
                    if (known == null) {
                        yield false;
                    }
                    long minutes = known.facts().playtimeMinutes() + Math.max(0, now - known.receivedAt()) / 60_000;
                    yield compare(minutes, hours(condition) * 60L, condition.below());
                }
                case "first_seen" -> {
                    Facts known = facts.get(context.player());
                    yield known != null && compare(now - known.facts().firstSeen(), hours(condition) * 3_600_000L,
                            condition.below());
                }
                case "punishments" -> {
                    Facts known = facts.get(context.player());
                    long since = now - (condition.days() == null ? 365 : condition.days()) * 86_400_000L;
                    yield known != null && known.facts().punishments().stream().filter(at -> at >= since).count()
                            >= condition.count(1);
                }
                case "reports" -> {
                    Facts known = facts.get(context.player());
                    yield known != null && known.facts().openCases() >= condition.count(1);
                }
                case "banned_alt" -> {
                    Facts known = facts.get(context.player());
                    yield known != null && known.facts().bannedLinks() >= condition.count(1);
                }
                case "permission" -> condition.text() != null && !condition.text().isBlank()
                        && context.permission().test(condition.text().strip());
                case "staff" -> context.staff();
                case "server" -> oneOf(condition, serverName.get());
                case "world" -> oneOf(condition, context.world());
                case "gamemode" -> oneOf(condition, context.gameMode());
                case "detail" -> oneOf(condition, context.detail());
                default -> false;
            };
        }

        /** Raises the rule's count once per trigger and returns how often it counted within the condition's window. */
        private int count(Condition condition) {
            long now = context.now();
            Count count = RuleEngine.this.count(context.player(), rule.id());
            synchronized (count) {
                if (!counted) {
                    count.add(now, context.detail(), current.keep().getOrDefault(rule.id(), Keep.NONE));
                    counted = true;
                }
                long window = Math.max(1, Math.min(MAX_COUNT_MINUTES, condition.minutes() == null ? 10
                        : condition.minutes())) * 60_000L;
                TreeSet<Long> times = condition.sameDetail() ? count.of(context.detail()) : count.times;
                return times.subSet(now - window, true, now, true).size();
            }
        }

        private boolean inTime(Condition condition, long now) {
            ZonedDateTime at = Instant.ofEpochMilli(now).atZone(zone);
            if (!condition.values().isEmpty()) {
                String day = at.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH).toUpperCase(Locale.ROOT);
                if (condition.values().stream().noneMatch(value -> value.equalsIgnoreCase(day))) {
                    return false;
                }
            }
            LocalTime from = time(condition.from(), LocalTime.MIN);
            LocalTime to = time(condition.to(), LocalTime.MAX);
            LocalTime time = at.toLocalTime();
            return from.isAfter(to) ? !time.isBefore(from) || time.isBefore(to)
                    : !time.isBefore(from) && time.isBefore(to);
        }
    }

    private static LocalTime time(String value, LocalTime fallback) {
        try {
            return value == null || value.isBlank() ? fallback : LocalTime.parse(value.strip());
        } catch (java.time.format.DateTimeParseException e) {
            return fallback;
        }
    }

    private static boolean compare(long value, long limit, boolean below) {
        return below ? value < limit : value >= limit;
    }

    private static int hours(Condition condition) {
        return condition.hours() == null ? 1 : condition.hours();
    }

    private static int seconds(Condition condition, int fallback) {
        return condition.seconds() == null ? fallback : condition.seconds();
    }

    private static boolean oneOf(Condition condition, String value) {
        return value != null && condition.values().stream().anyMatch(entry -> entry.strip().equalsIgnoreCase(value));
    }

    private static String shortened(String text) {
        return text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text;
    }

    private Count count(UUID player, long rule) {
        return counts.computeIfAbsent(player, ignored -> new ConcurrentHashMap<>())
                .computeIfAbsent(rule, ignored -> new Count());
    }

    /**
     * What the Core knows about the player: their facts, and hits of theirs counted on other servers; those already
     * known change nothing.
     */
    public void learn(PanoptesPlayer player, long now) {
        if (player.facts() != null) {
            facts.put(player.player(), new Facts(player.facts(), now));
        }
        Compiled current = compiled;
        for (PanoptesPlayer.Hit hit : player.hits()) {
            Count count = count(player.player(), hit.rule());
            synchronized (count) {
                if (hit.reset()) {
                    count.reset(hit.at());
                } else if (hit.at() > count.resetAt) {
                    count.add(hit.at(), hit.detail(), current.keep().getOrDefault(hit.rule(), Keep.NONE));
                }
            }
        }
    }

    /** Whether the Core already told what it knows about the player. */
    public boolean knows(UUID player) {
        return facts.containsKey(player);
    }

    /** From now on, the player may write only every {@code seconds} for {@code minutes}. */
    public void slow(UUID player, int seconds, int minutes, long now) {
        slowed.put(player, new Slow(Math.max(1, seconds) * 1000L, now + Math.max(1, minutes) * 60_000L));
    }

    /**
     * For chat and private messages of a slowed player: how many seconds they still have to wait, 0 if they may
     * write. A message they may write counts as written.
     */
    public long waitSeconds(UUID player, long now) {
        Slow slow = slowed.get(player);
        if (slow != null && now >= slow.until()) {
            slowed.remove(player, slow);
            slow = null;
        }
        Long last = lastSpoken.get(player);
        if (slow != null && last != null && now - last < slow.intervalMillis()) {
            return (slow.intervalMillis() - (now - last) + 999) / 1000;
        }
        lastSpoken.put(player, now);
        return 0;
    }

    /** The text with what the rule censors replaced by stars: listed words by themselves, and pattern matches. */
    public String censor(Rule rule, String text) {
        Compiled current = compiled;
        Censored censored = current.censored().get(rule);
        if (censored == null || text == null) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length());
        Matcher token = Pattern.compile("\\S+").matcher(text);
        int at = 0;
        while (token.find()) {
            out.append(text, at, token.start());
            String word = token.group();
            boolean listed = false;
            for (String part : Normalizer.words(word)) {
                if (censored.lists() && current.words().listed(part)
                        || censored.words().stream().anyMatch(words -> words.listed(part))) {
                    listed = true;
                    break;
                }
            }
            out.append(listed ? stars(word) : word);
            at = token.end();
        }
        out.append(text.substring(at));
        String result = out.toString();
        for (Pattern pattern : censored.patterns()) {
            result = pattern.matcher(result).replaceAll(match -> "*".repeat(match.group().length()));
        }
        return result;
    }

    /** The word with its letters and digits replaced by stars, from the first to the last; signs around stay. */
    private static String stars(String word) {
        int start = 0;
        int end = word.length();
        while (start < end && !Character.isLetterOrDigit(word.charAt(start))) {
            start++;
        }
        while (end > start && !Character.isLetterOrDigit(word.charAt(end - 1))) {
            end--;
        }
        return word.substring(0, start) + "*".repeat(end - start) + word.substring(end);
    }

    public void forget(UUID player) {
        recent.remove(player);
        counts.remove(player);
        facts.remove(player);
        lastSpoken.remove(player);
        // A slowed player stays slowed when they come back within the time.
    }

    private static boolean repeated(String text, List<Sent> earlier, long now, int count, int seconds) {
        String same = sameness(text);
        long matching = earlier.stream()
                .filter(sent -> now - sent.at() <= seconds * 1000L && sent.text().equals(same))
                .count();
        return matching + 1 >= count;
    }

    private static boolean shouting(String text, int percent, int minLength) {
        int letters = 0;
        int capitals = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isLetter(c)) {
                letters++;
                if (Character.isUpperCase(c)) {
                    capitals++;
                }
            }
        }
        return letters >= minLength && capitals * 100 >= percent * letters;
    }

    /** The messages before this one, in the form repeat compares; this one is added for the next time. */
    private List<Sent> remember(UUID player, String text, long now) {
        Deque<Sent> messages = recent.computeIfAbsent(player, ignored -> new ArrayDeque<>());
        synchronized (messages) {
            List<Sent> earlier = new ArrayList<>(messages);
            messages.addLast(new Sent(sameness(text), now));
            while (messages.size() > REMEMBERED || now - messages.peekFirst().at() > REMEMBER_MILLIS) {
                messages.pollFirst();
            }
            return earlier;
        }
    }

    /** Two messages count as the same when they differ only in capitals, accents, spaces and punctuation. */
    private static String sameness(String text) {
        return Normalizer.collapse(String.join("", Normalizer.words(text)));
    }
}
