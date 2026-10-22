package dev.argos.agent;

import dev.argos.api.ArgosApi;
import java.util.UUID;
import org.bukkit.entity.Player;

/** The {@link ArgosApi} other plugins get from Bukkit's service manager. */
final class AgentApi implements ArgosApi {

    private final ArgosAgentPlugin plugin;
    private final FlagCollector flags;

    AgentApi(ArgosAgentPlugin plugin, FlagCollector flags) {
        this.plugin = plugin;
        this.flags = flags;
    }

    @Override
    public void flag(UUID playerId, String source, String check, double violations, String details) {
        // Flags for players who are not on this server are dropped.
        Player player = playerId == null ? null : plugin.getServer().getPlayer(playerId);
        if (player != null) {
            flags.record(playerId, player.getName(), source, check, violations, () -> details, player.getPing(), false,
                    System.currentTimeMillis());
        }
    }
}
