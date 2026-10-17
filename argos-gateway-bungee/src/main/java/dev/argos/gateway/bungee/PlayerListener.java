package dev.argos.gateway.bungee;

import dev.argos.common.CoreClient;
import dev.argos.gateway.GatewayEvents;
import net.md_5.bungee.api.config.ServerInfo;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.event.PlayerDisconnectEvent;
import net.md_5.bungee.api.event.PostLoginEvent;
import net.md_5.bungee.api.event.ServerSwitchEvent;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.event.EventHandler;

public final class PlayerListener implements Listener {

    private final CoreClient client;

    PlayerListener(CoreClient client) {
        this.client = client;
    }

    @EventHandler
    public void onPostLogin(PostLoginEvent event) {
        ProxiedPlayer player = event.getPlayer();
        client.send(GatewayEvents.login(player.getUniqueId(), player.getName()));
    }

    @EventHandler
    public void onDisconnect(PlayerDisconnectEvent event) {
        ProxiedPlayer player = event.getPlayer();
        client.send(GatewayEvents.disconnect(player.getUniqueId(), player.getName()));
    }

    @EventHandler
    public void onServerSwitch(ServerSwitchEvent event) {
        ProxiedPlayer player = event.getPlayer();
        ServerInfo from = event.getFrom();
        String to = player.getServer().getInfo().getName();
        client.send(GatewayEvents.serverSwitch(player.getUniqueId(), player.getName(),
                from == null ? null : from.getName(), to));
    }
}
