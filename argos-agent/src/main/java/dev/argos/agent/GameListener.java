package dev.argos.agent;

import com.google.gson.JsonObject;
import dev.argos.common.Events;
import dev.argos.protocol.EventTypes;
import java.util.Locale;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.ItemStack;

/**
 * Records what players do in the game beyond chat, so staff can follow a session: deaths and kills, game mode
 * changes, teleports and dropped items. Each can be turned off under {@code record} in the config.
 */
final class GameListener implements Listener {

    /** Teleports someone did on purpose, or that took a player to another world. */
    private static final Set<TeleportCause> RECORDED_TELEPORTS = Set.of(TeleportCause.COMMAND, TeleportCause.PLUGIN,
            TeleportCause.SPECTATE, TeleportCause.NETHER_PORTAL, TeleportCause.END_PORTAL, TeleportCause.END_GATEWAY);

    private final ArgosAgentPlugin plugin;
    private final DropCollector drops;

    GameListener(ArgosAgentPlugin plugin, DropCollector drops) {
        this.plugin = plugin;
        this.drops = drops;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        if (!plugin.config().recording().deaths()) {
            return;
        }
        Player player = event.getEntity();
        JsonObject data = new JsonObject();
        EntityDamageEvent damage = player.getLastDamageCause();
        if (damage != null) {
            data.addProperty("cause", name(damage.getCause()));
        }
        if (event.getDeathMessage() != null) {
            data.addProperty("message", event.getDeathMessage());
        }
        place(data, player.getLocation());
        Player killer = player.getKiller();
        if (killer != null) {
            data.addProperty("killer", killer.getUniqueId().toString());
            data.addProperty("killerName", killer.getName());
            ItemStack weapon = killer.getInventory().getItemInMainHand();
            data.addProperty("weapon", name(weapon.getType()));
        }
        plugin.client().send(Events.player(EventTypes.DEATH, player.getUniqueId(), player.getName(), data));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameMode(PlayerGameModeChangeEvent event) {
        if (!plugin.config().recording().gameModes()) {
            return;
        }
        Player player = event.getPlayer();
        JsonObject data = new JsonObject();
        data.addProperty("from", name(player.getGameMode()));
        data.addProperty("to", name(event.getNewGameMode()));
        plugin.client().send(Events.player(EventTypes.GAMEMODE, player.getUniqueId(), player.getName(), data));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (!plugin.config().recording().teleports() || !RECORDED_TELEPORTS.contains(event.getCause())
                || event.getTo() == null) {
            return;
        }
        Player player = event.getPlayer();
        JsonObject data = new JsonObject();
        data.addProperty("cause", name(event.getCause()));
        JsonObject from = new JsonObject();
        place(from, event.getFrom());
        data.add("from", from);
        JsonObject to = new JsonObject();
        place(to, event.getTo());
        data.add("to", to);
        plugin.client().send(Events.player(EventTypes.TELEPORT, player.getUniqueId(), player.getName(), data));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (!plugin.config().recording().drops()) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack item = event.getItemDrop().getItemStack();
        Location at = player.getLocation();
        drops.record(player.getUniqueId(), player.getName(), name(item.getType()), item.getAmount(),
                at.getWorld() == null ? null : at.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ(),
                System.currentTimeMillis());
    }

    private static void place(JsonObject data, Location location) {
        if (location.getWorld() != null) {
            data.addProperty("world", location.getWorld().getName());
        }
        data.addProperty("x", location.getBlockX());
        data.addProperty("y", location.getBlockY());
        data.addProperty("z", location.getBlockZ());
    }

    private static String name(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }
}
