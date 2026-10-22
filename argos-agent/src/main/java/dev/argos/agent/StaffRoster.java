package dev.argos.agent;

import dev.argos.common.CoreClient;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.StaffMember;
import dev.argos.protocol.rpc.StaffSnapshot;
import dev.argos.protocol.rpc.Topics;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachment;

/**
 * The staff as the Core knows them, with what their roles allow. Decides who sees which alerts and grants
 * {@code argos.staff}, which only makes the staff commands visible; the Core still checks every action itself.
 */
final class StaffRoster {

    static final String PERMISSION = "argos.staff";

    private final ArgosAgentPlugin plugin;
    private final Map<UUID, PermissionAttachment> attachments = new HashMap<>();
    private volatile Map<UUID, StaffMember> members = Map.of();

    StaffRoster(ArgosAgentPlugin plugin) {
        this.plugin = plugin;
    }

    void bind(CoreClient client) {
        client.onPush(Topics.STAFF_SNAPSHOT, json -> {
            members = Payloads.fromJson(json, StaffSnapshot.class).staff().stream()
                    .collect(Collectors.toUnmodifiableMap(StaffMember::id, member -> member));
            plugin.sync(() -> plugin.getServer().getOnlinePlayers().forEach(this::refresh));
        });
    }

    Optional<StaffMember> memberOf(UUID playerId) {
        return Optional.ofNullable(members.get(playerId));
    }

    /** @param permission {@code null} for any staff member */
    boolean has(UUID playerId, String permission) {
        return memberOf(playerId).map(member -> member.has(permission)).orElse(false);
    }

    /** Main thread only. */
    void refresh(Player player) {
        boolean staff = members.containsKey(player.getUniqueId());
        PermissionAttachment attachment = attachments.get(player.getUniqueId());
        if (staff && attachment == null) {
            attachments.put(player.getUniqueId(), player.addAttachment(plugin, PERMISSION, true));
            player.updateCommands();
        } else if (!staff && attachment != null) {
            player.removeAttachment(attachments.remove(player.getUniqueId()));
            player.updateCommands();
        }
    }

    /** Main thread only. */
    void forget(Player player) {
        attachments.remove(player.getUniqueId());
    }
}
