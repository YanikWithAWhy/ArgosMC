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
        Set<String> mutedCommands, String appeal, Recording recording) {

    /** Which game events are sent to the Core for the timeline. Chat and commands are always sent. */
    /**
     * @param blackbox keep the last minute of each player in memory and send it when they are flagged or reported
     * @param blackboxEntities keep the mobs, projectiles and vehicles near players too, for the replay
     */
    record Recording(boolean deaths, boolean gameModes, boolean teleports, boolean drops, boolean blackbox,
            boolean blackboxEntities) {
    }

    /** @throws IllegalArgumentException if the connection settings are missing or invalid */
    static AgentConfig from(FileConfiguration config) {
        return new AgentConfig(
                CoreConnectionConfig.of(config.getString("core.url"), config.getString("core.token"),
                        config.getBoolean("core.allow-insecure", false)),
                config.getBoolean("standalone", false),
                config.getBoolean("allow-when-core-unknown", true),
                config.getBoolean("punishments-in-game", false),
                config.getBoolean("console-access-check", true),
                Duration.ofSeconds(Math.max(0, config.getInt("reports.cooldown-seconds", 60))),
                lowerCase(config.getStringList("hidden-commands")),
                lowerCase(config.getStringList("muted-commands")),
                config.getString("appeal", ""),
                new Recording(config.getBoolean("record.deaths", true), config.getBoolean("record.game-modes", true),
                        config.getBoolean("record.teleports", true), config.getBoolean("record.item-drops", true),
                        config.getBoolean("record.blackbox", true), config.getBoolean("record.blackbox-entities", true)));
    }

    private static Set<String> lowerCase(List<String> values) {
        return values.stream().map(value -> value.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
    }
}
