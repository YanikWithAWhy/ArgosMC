package dev.argos.agent;

import com.google.gson.JsonObject;
import dev.argos.common.Events;
import dev.argos.protocol.EventTypes;
import java.util.Locale;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

/** Enforces mutes and records chat and commands as evidence. */
public final class ChatListener implements Listener {

    private final ArgosAgentPlugin plugin;

    ChatListener(ArgosAgentPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void blockMutedChat(AsyncPlayerChatEvent event) {
        if (isMuted(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void recordChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        plugin.chatHistory().add(player.getUniqueId(), event.getMessage());
        JsonObject data = new JsonObject();
        data.addProperty("message", event.getMessage());
        plugin.client().send(Events.player(EventTypes.CHAT, player.getUniqueId(), player.getName(), data));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void blockMutedCommands(PlayerCommandPreprocessEvent event) {
        if (plugin.config().mutedCommands().contains(label(event.getMessage())) && isMuted(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void recordCommand(PlayerCommandPreprocessEvent event) {
        String label = label(event.getMessage());
        // Console commands carry setup links and login confirmations, which do not belong in the evidence.
        if (label.equals(ConsoleCommand.NAME) || plugin.config().hiddenCommands().contains(label)) {
            return;
        }
        Player player = event.getPlayer();
        JsonObject data = new JsonObject();
        data.addProperty("command", event.getMessage());
        plugin.client().send(Events.player(EventTypes.COMMAND, player.getUniqueId(), player.getName(), data));
    }

    /** Tells the player why when muted. */
    private boolean isMuted(Player player) {
        return plugin.punishments().mute(player.getUniqueId(), System.currentTimeMillis())
                .map(mute -> {
                    player.sendMessage(plugin.messages().get("mute.blocked", plugin.messages().reasons(mute),
                            plugin.messages().expiry(mute)));
                    return true;
                })
                .orElse(false);
    }

    /** {@code /minecraft:msg Steve hi} → {@code msg} */
    static String label(String commandLine) {
        String label = commandLine.startsWith("/") ? commandLine.substring(1) : commandLine;
        int space = label.indexOf(' ');
        if (space >= 0) {
            label = label.substring(0, space);
        }
        int colon = label.indexOf(':');
        if (colon >= 0) {
            label = label.substring(colon + 1);
        }
        return label.toLowerCase(Locale.ROOT);
    }
}
