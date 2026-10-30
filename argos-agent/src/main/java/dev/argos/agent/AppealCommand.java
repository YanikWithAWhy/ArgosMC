package dev.argos.agent;

import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.AppealRequest;
import dev.argos.protocol.rpc.AppealResult;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * {@code /appeal <text>}: a muted player appeals their mute; {@code /appeal} alone shows how the appeal stands.
 * Banned players appeal on the Core's appeal page instead, since they cannot join.
 */
final class AppealCommand implements CommandExecutor {

    private final ArgosAgentPlugin plugin;

    AppealCommand(ArgosAgentPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(plugin.messages().get("command.players-only"));
            return true;
        }
        String text = String.join(" ", args).strip();
        if (text.isEmpty() && plugin.punishments().mute(player.getUniqueId(), System.currentTimeMillis()).isEmpty()) {
            player.sendMessage(plugin.messages().get("appeal.usage"));
            return true;
        }
        plugin.client().request(Actions.APPEAL, new AppealRequest(player.getUniqueId(), player.getName(), text),
                AppealResult.class).whenComplete((result, error) -> plugin.sync(() -> {
                    if (error != null) {
                        player.sendMessage(plugin.messages().error(error));
                        return;
                    }
                    String id = String.valueOf(result.punishmentId());
                    player.sendMessage(switch (result.status()) {
                        case "ACCEPTED" -> plugin.messages().get("appeal.accepted", id, String.valueOf(result.reply()));
                        case "REJECTED" -> plugin.messages().get("appeal.rejected", id, String.valueOf(result.reply()));
                        default -> plugin.messages().get(result.created() ? "appeal.sent" : "appeal.open", id);
                    });
                }));
        return true;
    }
}
