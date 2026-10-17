package dev.argos.agent;

import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.protocol.EventTypes;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public final class PlayerListener implements Listener {

    private final CoreClient client;

    PlayerListener(CoreClient client) {
        this.client = client;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        client.send(Events.player(EventTypes.PLAYER_JOIN, player.getUniqueId(), player.getName(), null));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        client.send(Events.player(EventTypes.PLAYER_QUIT, player.getUniqueId(), player.getName(), null));
    }
}
