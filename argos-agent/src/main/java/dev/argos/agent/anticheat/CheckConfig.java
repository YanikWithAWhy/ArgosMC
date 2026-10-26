package dev.argos.agent.anticheat;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.bukkit.configuration.ConfigurationSection;

/** The Agent's {@code checks.yml}: which own checks run and how. */
public final class CheckConfig {

    private final boolean enabled;
    private final Map<Check.Category, Set<String>> offWith;
    private final Map<Check, CheckSettings> checks;

    CheckConfig(boolean enabled, Map<Check.Category, Set<String>> offWith, Map<Check, CheckSettings> checks) {
        this.enabled = enabled;
        this.offWith = Map.copyOf(offWith);
        this.checks = new EnumMap<>(checks);
    }

    /** Every check on and silent, nothing switched off for other anticheats. */
    public static CheckConfig defaults() {
        Map<Check, CheckSettings> checks = new EnumMap<>(Check.class);
        for (Check check : Check.values()) {
            checks.put(check, CheckSettings.defaults(check));
        }
        return new CheckConfig(true, Map.of(), checks);
    }

    /** @param warn told about values that make no sense; they fall back to the default */
    public static CheckConfig from(ConfigurationSection config, Consumer<String> warn) {
        Map<Check.Category, Set<String>> offWith = new EnumMap<>(Check.Category.class);
        ConfigurationSection categories = config.getConfigurationSection("categories");
        for (Check.Category category : Check.Category.values()) {
            // A config from before a category existed gets the category's default.
            List<String> plugins = categories == null || !categories.isSet(category.key() + ".off-with")
                    ? category.defaultOffWith() : categories.getStringList(category.key() + ".off-with");
            offWith.put(category, plugins.stream().map(String::strip).filter(name -> !name.isEmpty())
                    .collect(Collectors.toUnmodifiableSet()));
        }
        Map<Check, CheckSettings> checks = new EnumMap<>(Check.class);
        ConfigurationSection section = config.getConfigurationSection("checks");
        for (Check check : Check.values()) {
            ConfigurationSection own = section == null ? null : section.getConfigurationSection(check.key());
            checks.put(check, own == null ? CheckSettings.defaults(check) : settings(check, own, warn));
        }
        return new CheckConfig(config.getBoolean("enabled", true), offWith, checks);
    }

    private static CheckSettings settings(Check check, ConfigurationSection own, Consumer<String> warn) {
        TreeMap<Double, CheckSettings.Action> actions = new TreeMap<>();
        ConfigurationSection actionSection = own.getConfigurationSection("actions");
        if (actionSection != null) {
            for (String threshold : actionSection.getKeys(false)) {
                CheckSettings.Action action = CheckSettings.Action.parse(actionSection.getString(threshold, ""));
                Double level = parseLevel(threshold);
                if (action == null || level == null) {
                    warn.accept("checks." + check.key() + ".actions." + threshold + " is not a level with one of "
                            + "setback, kick or suggest-security-ban; ignored");
                } else {
                    actions.put(level, action);
                }
            }
        }
        Map<String, Double> options = new HashMap<>();
        ConfigurationSection optionSection = own.getConfigurationSection("options");
        if (optionSection != null) {
            for (String key : optionSection.getKeys(false)) {
                if (optionSection.isInt(key) || optionSection.isDouble(key)) {
                    options.put(key.toLowerCase(Locale.ROOT), optionSection.getDouble(key));
                }
            }
        }
        double decay = own.getDouble("decay", check.defaultDecay());
        if (!(decay >= 0)) {
            warn.accept("checks." + check.key() + ".decay cannot be negative; using " + check.defaultDecay());
            decay = check.defaultDecay();
        }
        return new CheckSettings(own.getBoolean("enabled", true), own.getBoolean("silent", true), decay, actions,
                options);
    }

    private static Double parseLevel(String text) {
        try {
            double level = Double.parseDouble(text.strip());
            return level > 0 && Double.isFinite(level) ? level : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public boolean enabled() {
        return enabled;
    }

    public CheckSettings settings(Check check) {
        return checks.get(check);
    }

    /** The installed anticheats that switch off this category of own checks, from those named in the config. */
    public Set<String> offWith(Check.Category category) {
        return offWith.getOrDefault(category, Set.of());
    }

    /** A copy with the given checks switched off, e.g. those another anticheat covers. */
    public CheckConfig without(Set<Check.Category> categories) {
        Map<Check, CheckSettings> copy = new EnumMap<>(checks);
        copy.replaceAll((check, settings) -> categories.contains(check.category())
                ? new CheckSettings(false, settings.silent(), settings.decay(), settings.actions(), settings.options())
                : settings);
        return new CheckConfig(enabled, offWith, copy);
    }

    /** A copy with one check changed, for tests. */
    CheckConfig with(Check check, CheckSettings settings) {
        Map<Check, CheckSettings> copy = new EnumMap<>(checks);
        copy.put(check, settings);
        return new CheckConfig(enabled, offWith, copy);
    }

    public boolean active(Check check) {
        return enabled && checks.get(check).enabled();
    }
}
