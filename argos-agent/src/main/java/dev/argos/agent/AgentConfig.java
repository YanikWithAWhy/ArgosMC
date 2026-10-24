package dev.argos.agent;

import dev.argos.common.CoreConnectionConfig;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.bukkit.configuration.file.FileConfiguration;

/** The Agent's {@code config.yml}. */
record AgentConfig(CoreConnectionConfig connection, boolean standalone, boolean allowWhenCoreUnknown,
        boolean inGamePunishments, boolean consoleAccessCheck, Duration reportCooldown, Set<String> hiddenCommands,
        Set<String> mutedCommands, String appeal) {

    /** @throws IllegalArgumentException if the connection settings are missing or invalid */
    static AgentConfig from(FileConfiguration config) {
        return new AgentConfig(
                CoreConnectionConfig.of(config.getString("core.url"), config.getString("core.token")),
                config.getBoolean("standalone", false),
                config.getBoolean("allow-when-core-unknown", true),
                config.getBoolean("punishments-in-game", false),
                config.getBoolean("console-access-check", true),
                Duration.ofSeconds(Math.max(0, config.getInt("reports.cooldown-seconds", 60))),
                lowerCase(config.getStringList("hidden-commands")),
                lowerCase(config.getStringList("muted-commands")),
                config.getString("appeal", ""));
    }

    private static Set<String> lowerCase(List<String> values) {
        return values.stream().map(value -> value.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
    }
}
