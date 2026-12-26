package dev.argos.agent;

import dev.argos.common.RoleNodeChecker;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;

/**
 * Role nodes on a standalone server. Bukkit gives operators every permission nobody declared, so the role nodes and
 * the probe are declared as off by default: being op makes nobody staff.
 */
final class BukkitRoleNodes implements RoleNodeChecker.Permissions {

    private final ArgosAgentPlugin plugin;

    BukkitRoleNodes(ArgosAgentPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean has(UUID player, String node) {
        Player online = plugin.getServer().getPlayer(player);
        return online != null && online.hasPermission(node);
    }

    @Override
    public Map<UUID, String> online() {
        Map<UUID, String> online = new HashMap<>();
        plugin.getServer().getOnlinePlayers().forEach(player -> online.put(player.getUniqueId(), player.getName()));
        return online;
    }

    @Override
    public void declare(Collection<String> nodes) {
        plugin.sync(() -> {
            for (String node : nodes) {
                if (plugin.getServer().getPluginManager().getPermission(node) == null) {
                    plugin.getServer().getPluginManager().addPermission(new Permission(node,
                            "Argos staff role; see the Console under Administer, Roles", PermissionDefault.FALSE));
                }
            }
        });
    }
}
