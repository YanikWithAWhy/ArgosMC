package dev.argos.core.flags;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Turns a flag event into a stored cluster. Severity grows with the number of flags; confidence says how much a
 * source is trusted, lowered for checks the anticheat itself marks as experimental. Flags of own checks in silent
 * mode are stored and shown, but count for nothing until the check leaves silent mode.
 */
@Component
public class FlagIngest {

    private static final int MAX_FLAGS_PER_CLUSTER = 10_000;
    private static final int MAX_TEXT_LENGTH = 256;

    private final FlagRepository flags;

    FlagIngest(FlagRepository flags) {
        this.flags = flags;
    }

    /** @return whether the event was a valid flag */
    public boolean record(UUID eventId, Instant time, UUID player, long serverId, JsonObject data) {
        if (data == null) {
            return false;
        }
        String source = text(data, "source");
        String check = text(data, "check");
        if (source == null || check == null) {
            return false;
        }
        source = source.toLowerCase(Locale.ROOT);
        int count = (int) Math.clamp(number(data, "count", 1), 1, MAX_FLAGS_PER_CLUSTER);
        boolean experimental = flag(data, "experimental");
        boolean silent = flag(data, "silent");

        JsonObject context = new JsonObject();
        context.addProperty("violations", number(data, "violations", 0));
        if (data.has("ping")) {
            context.addProperty("ping", (int) Math.max(0, number(data, "ping", 0)));
        }
        String verbose = text(data, "verbose");
        if (verbose != null) {
            context.addProperty("verbose", verbose);
        }
        if (experimental) {
            context.addProperty("experimental", true);
        }
        if (silent) {
            context.addProperty("silent", true);
        }
        flags.insert(eventId, time, player, serverId, source, check, severity(count), confidence(source, experimental),
                count, context);
        return true;
    }

    /** 1 for a single flag up to 5 for a hundred or more within the minute. */
    static int severity(int count) {
        if (count >= 100) {
            return 5;
        }
        if (count >= 30) {
            return 4;
        }
        if (count >= 10) {
            return 3;
        }
        return count >= 3 ? 2 : 1;
    }

    static double confidence(String source, boolean experimental) {
        double base = switch (source) {
            case "grim" -> 0.7;
            case "vulcan" -> 0.6;
            default -> 0.5;
        };
        return experimental ? base / 2 : base;
    }

    private static boolean flag(JsonObject data, String key) {
        JsonElement value = data.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsBoolean();
    }

    private static String text(JsonObject data, String key) {
        JsonElement value = data.get(key);
        if (value == null || !value.isJsonPrimitive()) {
            return null;
        }
        String text = value.getAsString().strip();
        if (text.isEmpty()) {
            return null;
        }
        return text.length() > MAX_TEXT_LENGTH ? text.substring(0, MAX_TEXT_LENGTH) : text;
    }

    private static double number(JsonObject data, String key, double fallback) {
        JsonElement value = data.get(key);
        try {
            double number = value != null && value.isJsonPrimitive() ? value.getAsDouble() : fallback;
            return Double.isFinite(number) ? number : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
