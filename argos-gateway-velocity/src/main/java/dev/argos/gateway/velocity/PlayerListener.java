package dev.argos.gateway.velocity;

import com.google.gson.JsonObject;
import com.velocitypowered.api.event.ResultedEvent;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.LoginEvent;
import com.velocitypowered.api.event.connection.PostLoginEvent;
import com.velocitypowered.api.event.player.PlayerClientBrandEvent;
import com.velocitypowered.api.event.player.PlayerSettingsChangedEvent;
import com.velocitypowered.api.event.player.ServerConnectedEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.player.PlayerSettings;
import dev.argos.gateway.GatewayRuntime;
import java.net.InetSocketAddress;

public final class PlayerListener {

    private final GatewayRuntime runtime;

    PlayerListener(GatewayRuntime runtime) {
        this.runtime = runtime;
    }

    @Subscribe
    public void onLogin(LoginEvent event) {
        if (!event.getResult().isAllowed()) {
            return;
        }
        Player player = event.getPlayer();
        runtime.checkLogin(player.getUniqueId(), player.getRemoteAddress().getAddress(), player.isOnlineMode())
                .ifPresent(message -> event.setResult(
                        ResultedEvent.ComponentResult.denied(ArgosVelocityPlugin.component(message))));
    }

    @Subscribe
    public void onPostLogin(PostLoginEvent event) {
        Player player = event.getPlayer();
        runtime.loggedIn(player.getUniqueId(), player.getUsername(), player.getRemoteAddress().getAddress(),
                player.isOnlineMode(), player.getProtocolVersion().getProtocol(),
                player.getVirtualHost().map(InetSocketAddress::getHostString).orElse(null));
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        if (event.getLoginStatus() != DisconnectEvent.LoginStatus.SUCCESSFUL_LOGIN) {
            return;
        }
        Player player = event.getPlayer();
        runtime.loggedOut(player.getUniqueId(), player.getUsername());
    }

    @Subscribe
    public void onServerConnected(ServerConnectedEvent event) {
        Player player = event.getPlayer();
        String from = event.getPreviousServer().map(server -> server.getServerInfo().getName()).orElse(null);
        runtime.switched(player.getUniqueId(), player.getUsername(), from, event.getServer().getServerInfo().getName());
    }

    @Subscribe
    public void onClientBrand(PlayerClientBrandEvent event) {
        JsonObject info = new JsonObject();
        info.addProperty("brand", event.getBrand());
        runtime.clientInfo(event.getPlayer().getUniqueId(), event.getPlayer().getUsername(), info);
    }

    @Subscribe
    public void onSettingsChanged(PlayerSettingsChangedEvent event) {
        PlayerSettings settings = event.getPlayerSettings();
        JsonObject info = new JsonObject();
        info.addProperty("locale", settings.getLocale().toLanguageTag());
        info.addProperty("viewDistance", settings.getViewDistance());
        info.addProperty("chatMode", settings.getChatMode().name());
        info.addProperty("mainHand", settings.getMainHand().name());
        runtime.clientInfo(event.getPlayer().getUniqueId(), event.getPlayer().getUsername(), info);
    }
}
