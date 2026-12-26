package dev.argos.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.common.Events;
import dev.argos.common.LoginGuard;
import dev.argos.protocol.EventTypes;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public final class PlayerListener implements Listener {

    /** Clients register their plugin channels and send their brand shortly after joining. */
    private static final long CLIENT_INFO_DELAY_TICKS = 40;

    private final ArgosAgentPlugin plugin;

    PlayerListener(ArgosAgentPlugin plugin) {
        this.plugin = plugin;
    }

    /** Standalone only: turns banned players away before they join. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        LoginGuard guard = plugin.loginGuard();
        if (guard == null || event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        guard.check(event.getUniqueId(), event.getAddress(), plugin.getServer().getOnlineMode())
                .ifPresent(message -> event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, message));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        LoginGuard guard = plugin.loginGuard();
        if (guard != null) {
            InetAddress address = address(player);
            guard.loggedIn(player.getUniqueId(), address, plugin.getServer().getOnlineMode());
            plugin.client().send(Events.player(EventTypes.SESSION_START, player.getUniqueId(), player.getName(),
                    guard.sessionData(player.getUniqueId(), address, PaperExtras.protocolVersion(player),
                            PaperExtras.virtualHost(player))));
            plugin.roleNodes().joined(player.getUniqueId(), player.getName());
        }
        plugin.client().send(Events.player(EventTypes.PLAYER_JOIN, player.getUniqueId(), player.getName(), null));
        plugin.roster().refresh(player);
        // Behind a proxy, the proxy checks it; the Core takes it only from servers that check logins.
        if (plugin.config().standalone() && plugin.config().consoleAccessCheck()
                && plugin.roster().memberOf(player.getUniqueId()).isPresent()) {
            JsonObject access = new JsonObject();
            access.addProperty("granted", player.hasPermission(ConsoleCommand.PERMISSION));
            plugin.client().send(Events.player(EventTypes.CONSOLE_ACCESS, player.getUniqueId(), player.getName(),
                    access));
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                plugin.client().send(Events.player(EventTypes.CLIENT_INFO, player.getUniqueId(), player.getName(),
                        clientInfo(player)));
            }
        }, CLIENT_INFO_DELAY_TICKS);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        plugin.client().send(Events.player(EventTypes.PLAYER_QUIT, player.getUniqueId(), player.getName(), null));
        LoginGuard guard = plugin.loginGuard();
        if (guard != null) {
            guard.loggedOut(player.getUniqueId());
            plugin.client().send(Events.player(EventTypes.SESSION_END, player.getUniqueId(), player.getName(), null));
            plugin.roleNodes().left(player.getUniqueId());
        }
        plugin.chatHistory().forget(player.getUniqueId());
        plugin.panoptes().forget(player.getUniqueId());
        plugin.flags().flush(player.getUniqueId());
        plugin.drops().flush(player.getUniqueId());
        plugin.consoleCommand().forget(player.getUniqueId());
        plugin.roster().forget(player);
    }

    private static JsonObject clientInfo(Player player) {
        JsonObject info = new JsonObject();
        String brand = PaperExtras.clientBrand(player);
        if (brand != null) {
            info.addProperty("brand", brand);
        }
        info.addProperty("locale", player.getLocale());
        info.addProperty("viewDistance", player.getClientViewDistance());
        info.addProperty("mainHand", player.getMainHand().name());
        JsonArray channels = new JsonArray();
        player.getListeningPluginChannels().stream().sorted().forEach(channels::add);
        info.add("channels", channels);
        return info;
    }

    private static InetAddress address(Player player) {
        InetSocketAddress address = player.getAddress();
        return address == null ? null : address.getAddress();
    }
}
