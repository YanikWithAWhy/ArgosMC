package dev.argos.core.staff;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.argos.core.connections.RequestException;
import dev.argos.protocol.rpc.ErrorCodes;
import java.time.Duration;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * How a role's permissions are weighed where ranks or timing matter. Whether a role may do something at all is its
 * permissions; these decide the cases in between. The defaults are the rules Argos always had, so a role nobody
 * changed works as before. The rules of the one who acts apply; only {@link #approvedBy} belongs to the role that
 * bans, next to {@link Role#secondApproval()}.
 *
 * @param correctionMinutes how long verdicts and punishments can be taken back by whoever gave them
 * @param correctOthers whose verdicts staff with {@link Permission#CASES_CORRECT_OTHERS} change, by the decider's rank
 * @param revoke whose punishments staff with {@link Permission#PUNISH_REVOKE} revoke, by the issuer's rank
 * @param revokeOwnAnytime whether staff allowed to revoke take back their own punishments after the correction window
 * @param handTo who cases are handed to: {@link RankRule#SAME_OR_HIGHER} keeps them at the same rank or below
 * @param takeOverFrom whose cases staff with {@link Permission#CASES_TAKE_OVER} take over, by the assignee's rank
 * @param punishStaff which staff the role punishes, by their rank; {@link RankRule#NONE} for no staff at all
 * @param approvedBy who approves a permanent ban by this role when it needs a second person
 * @param decideUnassigned whether the role decides a case nobody has, taking it on the way
 * @param answerOwnAppeals whether the role answers appeals against punishments it issued itself
 */
public record RoleRules(int correctionMinutes, RankRule correctOthers, RankRule revoke, boolean revokeOwnAnytime,
        RankRule handTo, RankRule takeOverFrom, RankRule punishStaff, RankRule approvedBy, boolean decideUnassigned,
        boolean answerOwnAppeals) {

    public static final int MAX_CORRECTION_MINUTES = 60;

    /** The rules Argos always had. */
    public static final RoleRules DEFAULTS = new RoleRules(5, RankRule.HIGHER, RankRule.HIGHER, false,
            RankRule.SAME_OR_HIGHER, RankRule.ANY, RankRule.HIGHER, RankRule.SAME_OR_HIGHER, false, true);

    private static final Set<RankRule> ALL = EnumSet.allOf(RankRule.class);
    private static final Set<RankRule> RANKED = EnumSet.of(RankRule.HIGHER, RankRule.SAME_OR_HIGHER);
    private static final Set<RankRule> AT_MOST_OWN = EnumSet.of(RankRule.SAME_OR_HIGHER, RankRule.ANY);
    /** Punishing staff may also be never. */
    private static final Set<RankRule> STAFF = EnumSet.of(RankRule.HIGHER, RankRule.SAME_OR_HIGHER, RankRule.NONE);

    public Duration correctionWindow() {
        return Duration.ofMinutes(correctionMinutes);
    }

    /**
     * Changes asked for in the Console; a {@code null} keeps the current value.
     */
    public record Changes(Integer correctionMinutes, String correctOthers, String revoke, Boolean revokeOwnAnytime,
            String handTo, String takeOverFrom, String punishStaff, String approvedBy, Boolean decideUnassigned,
            Boolean answerOwnAppeals) {
    }

    /** These rules with the changes, which must be values the rule offers. */
    public RoleRules with(Changes changes) {
        if (changes == null) {
            return this;
        }
        int minutes = changes.correctionMinutes() == null ? correctionMinutes : changes.correctionMinutes();
        if (minutes < 0 || minutes > MAX_CORRECTION_MINUTES) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Choose a correction window of 0 to "
                    + MAX_CORRECTION_MINUTES + " minutes");
        }
        return new RoleRules(minutes,
                choose("changing others' verdicts", changes.correctOthers(), correctOthers, ALL),
                choose("revoking punishments", changes.revoke(), revoke, RANKED),
                changes.revokeOwnAnytime() == null ? revokeOwnAnytime : changes.revokeOwnAnytime(),
                choose("handing cases on", changes.handTo(), handTo, AT_MOST_OWN),
                choose("taking cases over", changes.takeOverFrom(), takeOverFrom, ALL),
                choose("punishing staff", changes.punishStaff(), punishStaff, STAFF),
                choose("approving permanent bans", changes.approvedBy(), approvedBy, RANKED),
                changes.decideUnassigned() == null ? decideUnassigned : changes.decideUnassigned(),
                changes.answerOwnAppeals() == null ? answerOwnAppeals : changes.answerOwnAppeals());
    }

    private static RankRule choose(String what, String value, RankRule current, Set<RankRule> offered) {
        if (value == null) {
            return current;
        }
        RankRule rule;
        try {
            rule = RankRule.valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            rule = null;
        }
        if (rule == null || !offered.contains(rule)) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Choose one of the rules offered for " + what);
        }
        return rule;
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("correctionMinutes", correctionMinutes);
        json.addProperty("correctOthers", correctOthers.name());
        json.addProperty("revoke", revoke.name());
        json.addProperty("revokeOwnAnytime", revokeOwnAnytime);
        json.addProperty("handTo", handTo.name());
        json.addProperty("takeOverFrom", takeOverFrom.name());
        json.addProperty("punishStaff", punishStaff.name());
        json.addProperty("approvedBy", approvedBy.name());
        json.addProperty("decideUnassigned", decideUnassigned);
        json.addProperty("answerOwnAppeals", answerOwnAppeals);
        return json;
    }

    /** As stored; whatever is missing or no longer offered falls back to the default. */
    public static RoleRules fromJson(String text) {
        if (text == null || text.isBlank()) {
            return DEFAULTS;
        }
        JsonObject json;
        try {
            json = JsonParser.parseString(text).getAsJsonObject();
        } catch (RuntimeException e) {
            return DEFAULTS;
        }
        RoleRules d = DEFAULTS;
        int minutes = number(json, "correctionMinutes", d.correctionMinutes);
        return new RoleRules(minutes >= 0 && minutes <= MAX_CORRECTION_MINUTES ? minutes : d.correctionMinutes,
                rule(json, "correctOthers", d.correctOthers, ALL), rule(json, "revoke", d.revoke, RANKED),
                flag(json, "revokeOwnAnytime", d.revokeOwnAnytime), rule(json, "handTo", d.handTo, AT_MOST_OWN),
                rule(json, "takeOverFrom", d.takeOverFrom, ALL), rule(json, "punishStaff", d.punishStaff, STAFF),
                rule(json, "approvedBy", d.approvedBy, RANKED), flag(json, "decideUnassigned", d.decideUnassigned),
                flag(json, "answerOwnAppeals", d.answerOwnAppeals));
    }

    private static int number(JsonObject json, String key, int fallback) {
        JsonElement value = json.get(key);
        try {
            return value != null && value.isJsonPrimitive() ? value.getAsInt() : fallback;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static boolean flag(JsonObject json, String key, boolean fallback) {
        JsonElement value = json.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()
                ? value.getAsBoolean() : fallback;
    }

    private static RankRule rule(JsonObject json, String key, RankRule fallback, Set<RankRule> offered) {
        JsonElement value = json.get(key);
        if (value == null || !value.isJsonPrimitive()) {
            return fallback;
        }
        try {
            RankRule rule = RankRule.valueOf(value.getAsString());
            return offered.contains(rule) ? rule : fallback;
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }
}
