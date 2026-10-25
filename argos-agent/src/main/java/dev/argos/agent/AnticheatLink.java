package dev.argos.agent;

import com.google.gson.JsonObject;
import dev.argos.agent.anticheat.AnticheatHost;
import dev.argos.agent.anticheat.Check;
import dev.argos.agent.anticheat.CheckSettings;
import dev.argos.common.Events;
import dev.argos.protocol.EventTypes;
import java.util.UUID;
import java.util.function.Supplier;
import org.bukkit.entity.Player;

/** Connects the own checks to the flag clusters, the Core and the players on this server. */
final class AnticheatLink implements AnticheatHost {

    static final String SOURCE = "argos";

    private final ArgosAgentPlugin plugin;

    AnticheatLink(ArgosAgentPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void flag(UUID playerId, String playerName, Check check, double level, Supplier<String> details,
            Integer ping, boolean silent) {
        plugin.flags().record(playerId, playerName, SOURCE, check.displayName(), level, details, ping, false, silent,
                System.currentTimeMillis());
    }

    @Override
    public void act(UUID playerId, Check check, double level, CheckSettings.Action action) {
        Player player = plugin.getServer().getPlayer(playerId);
        if (player == null) {
            return;
        }
        switch (action) {
            case SETBACK -> player.teleport(player.getLocation());
            case KICK -> player.kickPlayer(plugin.messages().get("anticheat.kick"));
            case SUGGEST_SECURITY_BAN -> {
                // The Core alerts the staff.
            }
        }
        JsonObject data = new JsonObject();
        data.addProperty("check", check.displayName());
        data.addProperty("level", Math.round(level * 10) / 10.0);
        data.addProperty("action", action.key());
        plugin.client().send(Events.player(EventTypes.ANTICHEAT_ACTION, playerId, player.getName(), data));
    }
}
