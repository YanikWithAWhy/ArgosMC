package dev.argos.protocol.rpc;

import com.google.gson.annotations.SerializedName;
import java.util.List;
import java.util.Set;

/**
 * Panoptes' rules, for the Agents, which run them on the game server, so a message is checked before anyone sees it.
 * Sent after the Welcome and whenever a rule or word list changes. What a rule did is reported as
 * {@link dev.argos.protocol.EventTypes#PANOPTES}.
 *
 * <p>A rule waits for one of its triggers, then walks its blocks from top to bottom: an <em>if</em> block runs its
 * {@code then} blocks when its condition holds and its {@code else} blocks otherwise; a <em>do</em> block is an
 * action. Every action reached is done. In JSON a block is {@code {"if": {...}, "then": [...], "else": [...]}} or
 * {@code {"do": {...}}}.
 *
 * @param words every word and phrase of the enabled word lists, as the lists have them; the Agent normalises them
 */
public record PanoptesRules(List<Rule> rules, List<String> words) {

    public PanoptesRules {
        rules = rules == null ? List.of() : List.copyOf(rules);
        words = words == null ? List.of() : List.copyOf(words);
    }

    /** A chat message. */
    public static final String CHAT = "chat";
    /** A private message, by one of the commands the Agent treats as messages. */
    public static final String PRIVATE = "private";
    public static final String SIGN = "sign";
    public static final String BOOK = "book";
    /** Any other command; the text is the command line without the slash. */
    public static final String COMMAND = "command";
    /** A player joined the server, once the Core sent what it knows about them. */
    public static final String JOIN = "join";
    /** A check of an anticheat flagged the player, at most once a minute per check; the detail is the check. */
    public static final String FLAG = "flag";
    /** Someone reported the player; the detail is the category. */
    public static final String REPORT = "report";
    /** The player killed another player; the detail is the victim's name. */
    public static final String KILL = "kill";
    /** The player died; the detail is the killer's name, or the cause such as {@code lava}. */
    public static final String DEATH = "death";
    /** The player's game mode changed; the detail is the new one, which the game mode condition sees too. */
    public static final String GAMEMODE = "gamemode";
    /** The player was teleported by a command, a plugin or a portal; the detail is how, such as {@code command}. */
    public static final String TELEPORT = "teleport";
    /** The player got a punishment; the detail is its kind, such as {@code mute}. */
    public static final String PUNISHED = "punished";
    /** A ban or mute of the player was taken back; the detail is its kind. */
    public static final String LIFTED = "lifted";

    public static final Set<String> TRIGGERS = Set.of(CHAT, PRIVATE, SIGN, BOOK, COMMAND, JOIN, FLAG, REPORT, KILL,
            DEATH, GAMEMODE, TELEPORT, PUNISHED, LIFTED);
    /** The triggers with a text, which the text conditions look at. */
    public static final Set<String> TEXT_TRIGGERS = Set.of(CHAT, PRIVATE, SIGN, BOOK, COMMAND);
    /** The triggers where the text can still be stopped. */
    public static final Set<String> STOPPABLE = Set.of(CHAT, PRIVATE, SIGN, BOOK, COMMAND);
    /**
     * The triggers about punishments. Their rules may not punish, kick or mute, or a rule could set itself off again
     * and again.
     */
    public static final Set<String> PUNISHMENT_TRIGGERS = Set.of(PUNISHED, LIFTED);

    /**
     * @param testMode the rule only records what it would have done
     * @param blocks what the rule does, from top to bottom
     */
    public record Rule(long id, String name, List<String> triggers, boolean testMode, List<Block> blocks) {

        public Rule {
            triggers = triggers == null ? List.of() : List.copyOf(triggers);
            blocks = blocks == null ? List.of() : List.copyOf(blocks);
        }
    }

    /** Either a condition with its two branches, or an action. */
    public record Block(@SerializedName("if") Condition condition, List<Block> then,
            @SerializedName("else") List<Block> otherwise, @SerializedName("do") Action action) {

        public Block {
            then = then == null ? List.of() : List.copyOf(then);
            otherwise = otherwise == null ? List.of() : List.copyOf(otherwise);
        }
    }

    /**
     * One condition. Which fields count depends on the type:
     * <ul>
     *   <li>{@code all}, {@code any}: the conditions {@code of}.</li>
     *   <li>{@code words}: a word or phrase of the word lists. {@code contains}: one of the {@code values}, found the
     *   same way. {@code pattern}: the regular expression {@code text} matches, ignoring case. {@code links}: a web
     *   address or domain.</li>
     *   <li>{@code caps}: at least {@code percent} % capitals in {@code count} letters or more. {@code repeat}: the
     *   same text {@code count} times within {@code seconds}. {@code flood}: more than {@code count} texts within
     *   {@code seconds}. {@code length}: at least {@code count} characters.</li>
     *   <li>{@code count}: this is the {@code count}-th time or more the rule got here for the player within
     *   {@code minutes}. A rule has one count, raised once per trigger, kept across the network. With
     *   {@code sameDetail}, only the times with this trigger's detail count, e.g. kills of the same victim.</li>
     *   <li>{@code time}: the server's clock is between {@code from} and {@code to} ({@code HH:mm}, may wrap
     *   midnight), on one of the {@code values} days ({@code MON}...{@code SUN}) if any are given.</li>
     *   <li>{@code playtime}: the player played {@code hours} or more in the network; with {@code below}, less.
     *   {@code first_seen}: they first joined {@code hours} or more ago; with {@code below}, less.
     *   {@code punishments}: {@code count} punishments or more within {@code days}. {@code reports}: {@code count}
     *   open cases or more about them. {@code banned_alt}: {@code count} or more accounts that are banned now
     *   played from the same internet connection. {@code permission}: they have the permission {@code text}.
     *   {@code staff}: they have a staff role in Argos.</li>
     *   <li>{@code server}, {@code world}, {@code gamemode}: one of the {@code values}.</li>
     *   <li>{@code detail}: the trigger's detail is one of the {@code values}: the check of a flag, the category of
     *   a report, the command's name, the victim of a kill, and so on.</li>
     * </ul>
     *
     * @param not the condition holds when the check does not
     */
    public record Condition(String type, boolean not, List<Condition> of, List<String> values, String text,
            Integer count, Integer seconds, Integer minutes, Integer percent, Integer hours, Integer days,
            boolean below, String from, String to, boolean sameDetail) {

        public Condition {
            of = of == null ? List.of() : List.copyOf(of);
            values = values == null ? List.of() : List.copyOf(values);
        }

        public int count(int fallback) {
            return count == null ? fallback : count;
        }
    }

    /**
     * One action:
     * <ul>
     *   <li>{@code warn}: the text goes through, the player is reminded of the rules ({@code text}, or a standard
     *   reminder). {@code censor}: listed words and matches are replaced by stars. {@code block}: nobody sees the
     *   text, the player is told why. {@code shadow}: only the player sees it, as if it was sent.</li>
     *   <li>{@code message}: tell the player {@code text}. {@code slow}: the player may only write every
     *   {@code seconds} for {@code minutes}.</li>
     *   <li>{@code notify}: staff online are told, with {@code text} if given. {@code open_case}: a case for the staff
     *   to look at. {@code punish}: the Core punishes for the catalogue reason {@code reasonId}, with a case that is
     *   closed at once.</li>
     *   <li>{@code command}: the server runs the console command {@code text}; {@code %player%}, {@code %uuid%},
     *   {@code %server%} and {@code %rule%} are filled in.</li>
     *   <li>{@code kick}: the Core kicks the player off the network; {@code text} is the reason they see, the rule's
     *   name if left out. {@code mute}: the Core mutes them for {@code minutes}, at most an hour, with that reason.
     *   Staff are never kicked or muted this way. {@code record}: the Agent saves a blackbox recording of the
     *   minute before, as a flag would.</li>
     *   <li>{@code reset_count}: the rule's count starts over. {@code stop}: no further rule runs for this
     *   trigger.</li>
     * </ul>
     */
    public record Action(String type, String text, Long reasonId, Integer seconds, Integer minutes) {
    }

    public static final String WARN = "warn";
    public static final String CENSOR = "censor";
    public static final String BLOCK = "block";
    public static final String SHADOW = "shadow";
    public static final String MESSAGE = "message";
    public static final String SLOW = "slow";
    public static final String NOTIFY = "notify";
    public static final String OPEN_CASE = "open_case";
    public static final String PUNISH = "punish";
    public static final String COMMAND_ACTION = "command";
    public static final String RESET_COUNT = "reset_count";
    public static final String STOP = "stop";
    public static final String KICK = "kick";
    public static final String MUTE = "mute";
    public static final String RECORD = "record";
    /** The longest mute a rule may give, as the quick mute of staff. */
    public static final int MAX_MUTE_MINUTES = 60;

    public static final Set<String> ACTIONS = Set.of(WARN, CENSOR, BLOCK, SHADOW, MESSAGE, SLOW, NOTIFY, OPEN_CASE,
            PUNISH, COMMAND_ACTION, RESET_COUNT, STOP, KICK, MUTE, RECORD);
    /** The actions that punish; not allowed on {@link #PUNISHMENT_TRIGGERS}. */
    public static final Set<String> PUNISHING = Set.of(PUNISH, KICK, MUTE);

    /** What happens to the text; when several rules decide, the strongest wins. 0 for actions that leave it alone. */
    public static int strength(String action) {
        return switch (action) {
            case WARN -> 1;
            case CENSOR -> 2;
            case BLOCK -> 3;
            case SHADOW -> 4;
            default -> 0;
        };
    }

    public static final Set<String> CONDITIONS = Set.of("all", "any", "words", "contains", "pattern", "links", "caps",
            "repeat", "flood", "length", "count", "time", "playtime", "first_seen", "punishments", "reports",
            "banned_alt", "staff", "permission", "server", "world", "gamemode", "detail");

    /** The conditions that look at a text; for a trigger without one they do not hold. */
    public static final Set<String> TEXT_CONDITIONS = Set.of("words", "contains", "pattern", "links", "caps",
            "repeat", "flood", "length");
}
