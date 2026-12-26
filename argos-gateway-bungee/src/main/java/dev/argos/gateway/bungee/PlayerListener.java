package dev.argos.gateway.bungee;

import com.google.gson.JsonObject;
import dev.argos.gateway.GatewayRuntime;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.config.ServerInfo;
import net.md_5.bungee.api.connection.PendingConnection;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.event.LoginEvent;
import net.md_5.bungee.api.event.PlayerDisconnectEvent;
import net.md_5.bungee.api.event.PostLoginEvent;
import net.md_5.bungee.api.event.ServerSwitchEvent;
import net.md_5.bungee.api.event.SettingsChangedEvent;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.event.EventHandler;

public final class PlayerListener implements Listener {

    private final GatewayRuntime runtime;

    PlayerListener(GatewayRuntime runtime) {
        this.runtime = runtime;
    }

    @EventHandler
    public void onLogin(LoginEvent event) {
        if (event.isCancelled()) {
            return;
        }
        PendingConnection connection = event.getConnection();
        runtime.checkLogin(connection.getUniqueId(), address(connection.getSocketAddress()),
                connection.isOnlineMode()).ifPresent(message -> {
                    event.setReason(TextComponent.fromLegacy(message));
                    event.setCancelled(true);
                });
    }

    @EventHandler
    public void onPostLogin(PostLoginEvent event) {
        ProxiedPlayer player = event.getPlayer();
        PendingConnection connection = player.getPendingConnection();
        InetSocketAddress virtualHost = connection.getVirtualHost();
        runtime.loggedIn(player.getUniqueId(), player.getName(), address(player.getSocketAddress()),
                connection.isOnlineMode(), connection.getVersion(), virtualHost == null ? null : virtualHost.getHostString());
    }

    @EventHandler
    public void onDisconnect(PlayerDisconnectEvent event) {
        ProxiedPlayer player = event.getPlayer();
        runtime.loggedOut(player.getUniqueId(), player.getName());
    }

    @EventHandler
    public void onServerSwitch(ServerSwitchEvent event) {
        ProxiedPlayer player = event.getPlayer();
        ServerInfo from = event.getFrom();
        runtime.switched(player.getUniqueId(), player.getName(), from == null ? null : from.getName(),
                player.getServer().getInfo().getName());
        if (from == null && player.getClientBrand() != null) {
            // The brand arrives after login; by the first server switch it is usually known.
            JsonObject info = new JsonObject();
            info.addProperty("brand", player.getClientBrand());
            runtime.clientInfo(player.getUniqueId(), player.getName(), info);
        }
    }

    @EventHandler
    public void onSettingsChanged(SettingsChangedEvent event) {
        ProxiedPlayer player = event.getPlayer();
        JsonObject info = new JsonObject();
        if (player.getLocale() != null) {
            info.addProperty("locale", player.getLocale().toLanguageTag());
        }
        info.addProperty("viewDistance", player.getViewDistance());
        if (player.getChatMode() != null) {
            info.addProperty("chatMode", player.getChatMode().name());
        }
        if (player.getMainHand() != null) {
            info.addProperty("mainHand", player.getMainHand().name());
        }
        runtime.clientInfo(player.getUniqueId(), player.getName(), info);
    }

    private static InetAddress address(SocketAddress socketAddress) {
        return socketAddress instanceof InetSocketAddress inet ? inet.getAddress() : null;
    }
}
