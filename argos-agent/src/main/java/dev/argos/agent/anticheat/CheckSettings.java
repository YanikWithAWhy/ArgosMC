package dev.argos.agent.anticheat;

import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * How one check behaves, from {@code checks.yml}.
 *
 * @param silent flags only reach the Core as silent flags: stored and shown, but they count for nothing and set off no
 *     action. Every check starts like this until its false alarm rate is known.
 * @param decay violation level lost per minute
 * @param actions what happens when the violation level reaches a threshold; never while silent
 * @param options check-specific numbers, e.g. {@code max-cps}
 */
public record CheckSettings(boolean enabled, boolean silent, double decay, NavigableMap<Double, Action> actions,
        Map<String, Double> options) {

    public CheckSettings {
        actions = new TreeMap<>(actions);
        options = Map.copyOf(options);
    }

    public static CheckSettings defaults(Check check) {
        return new CheckSettings(true, true, check.defaultDecay(), new TreeMap<>(), Map.of());
    }

    public double option(String key, double fallback) {
        return options.getOrDefault(key, fallback);
    }

    /** What the Agent does when a check's violation level reaches a threshold. */
    public enum Action {
        /** Sends the player back to where the server last saw them. */
        SETBACK,
        KICK,
        /**
         * Asks the staff to look at the player and consider a security ban. Argos never issues one by itself.
         */
        SUGGEST_SECURITY_BAN;

        /** @return {@code null} for an unknown name */
        public static Action parse(String name) {
            try {
                return valueOf(name.strip().toUpperCase(Locale.ROOT).replace('-', '_'));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }

        public String key() {
            return name().toLowerCase(Locale.ROOT).replace('_', '-');
        }
    }
}
