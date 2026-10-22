package dev.argos.protocol.rpc;

import java.util.List;
import java.util.UUID;

/**
 * Someone with a staff role, as the servers need to know them.
 *
 * @param role the role's name, for display
 * @param permissions what the role allows, e.g. {@code alerts.reports}; see the Core's list of permissions
 */
public record StaffMember(UUID id, String name, String role, List<String> permissions) {

    public StaffMember {
        permissions = permissions == null ? List.of() : List.copyOf(permissions);
    }

    public boolean has(String permission) {
        return permission == null || permissions.contains(permission);
    }
}
