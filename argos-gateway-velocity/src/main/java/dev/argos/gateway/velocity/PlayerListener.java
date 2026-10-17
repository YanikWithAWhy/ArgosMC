package dev.argos.gateway.velocity;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PostLoginEvent;
import com.velocitypowered.api.event.player.ServerConnectedEvent;
import com.velocitypowered.api.proxy.Player;
import dev.argos.common.CoreClient;
import dev.argos.gateway.GatewayEvents;

public final class PlayerListener {

    private final CoreClient client;

    PlayerListener(CoreClient client) {
        this.client = client;
    }

    @Subscribe
    public void onPostLogin(PostLoginEvent event) {
        Player player = event.getPlayer();
        client.send(GatewayEvents.login(player.getUniqueId(), player.getUsername()));
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        if (event.getLoginStatus() != DisconnectEvent.LoginStatus.SUCCESSFUL_LOGIN) {
            return;
        }
        Player player = event.getPlayer();
        client.send(GatewayEvents.disconnect(player.getUniqueId(), player.getUsername()));
    }

    @Subscribe
    public void onServerConnected(ServerConnectedEvent event) {
        Player player = event.getPlayer();
        String from = event.getPreviousServer().map(server -> server.getServerInfo().getName()).orElse(null);
        String to = event.getServer().getServerInfo().getName();
        client.send(GatewayEvents.serverSwitch(player.getUniqueId(), player.getUsername(), from, to));
    }
}
