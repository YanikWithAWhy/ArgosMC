package dev.argos.agent.anticheat;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The violation level of each check for one player. It rises with every violation and sinks again over time, so
 * a rare false alarm fades while a cheater's level climbs. Thread-safe: packet threads and the main thread both
 * report.
 */
final class Violations {

    private static final double MILLIS_PER_MINUTE = 60_000;

    private record Level(double value, long at) {
    }

    private final Map<Check, Level> levels = new EnumMap<>(Check.class);

    /**
     * Adds a violation and returns the actions whose thresholds it crossed.
     *
     * @return the new level and the actions to take; no actions for a silent check
     */
    synchronized Result add(Check check, CheckSettings settings, double amount, long now) {
        double before = current(check, settings, now);
        double after = before + Math.max(0, amount);
        levels.put(check, new Level(after, now));
        List<CheckSettings.Action> crossed = settings.silent() ? List.of()
                : List.copyOf(settings.actions().subMap(before, false, after, true).values());
        return new Result(after, crossed);
    }

    synchronized double level(Check check, CheckSettings settings, long now) {
        return current(check, settings, now);
    }

    private double current(Check check, CheckSettings settings, long now) {
        Level level = levels.get(check);
        if (level == null) {
            return 0;
        }
        double minutes = Math.max(0, now - level.at()) / MILLIS_PER_MINUTE;
        return Math.max(0, level.value() - settings.decay() * minutes);
    }

    record Result(double level, List<CheckSettings.Action> actions) {
    }
}
