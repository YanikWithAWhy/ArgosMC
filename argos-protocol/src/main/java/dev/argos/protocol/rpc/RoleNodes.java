package dev.argos.protocol.rpc;

import java.util.List;
import java.util.UUID;

/**
 * Which permission nodes stand for which staff role, for the servers that check logins (the proxy, or a standalone
 * Agent). They check every player against the nodes and report the result as
 * {@link dev.argos.protocol.EventTypes#STAFF_NODES}.
 *
 * @param active whether roles come from nodes at all; when not, the servers check nothing
 * @param probe a node that belongs to no role: whoever has it has a wildcard such as {@code *}, and counts as having
 *     the node of every role
 * @param staff staff members whose roles come from nodes, so a server that can read permissions of offline
 *     players (LuckPerms) can check them when their permissions change
 * @param recheck check everyone now and report even unchanged results, e.g. right after switching to nodes
 */
public record RoleNodes(boolean active, String probe, List<RoleNode> roles, List<UUID> staff, boolean recheck) {

    public static final String PREFIX = "argos.role.";

    public RoleNodes {
        roles = roles == null ? List.of() : List.copyOf(roles);
        staff = staff == null ? List.of() : List.copyOf(staff);
    }

    /** @param node the whole node, e.g. {@code argos.role.moderator} */
    public record RoleNode(long id, String node, int rank) {
    }
}
