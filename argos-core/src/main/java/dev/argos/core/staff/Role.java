package dev.argos.core.staff;

import java.util.EnumSet;
import java.util.Set;

/**
 * A staff role: a name, a rank and what it allows. Ranks decide who may act on whom: staff are only punished by a
 * higher rank, punishments are revoked by a higher rank, cases go to the same or a lower rank. The owner role
 * (Manager) has every permission and ranks above all others.
 *
 * @param rank higher is more senior
 * @param secondApproval whether permanent bans by this role wait for a second person; never for the owner role
 */
public record Role(long id, String name, int rank, Set<Permission> permissions, boolean owner, boolean secondApproval) {

    public Role {
        permissions = permissions.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(permissions));
        secondApproval = secondApproval && !owner;
    }

    public Role(long id, String name, int rank, Set<Permission> permissions, boolean owner) {
        this(id, name, rank, permissions, owner, false);
    }

    public boolean has(Permission permission) {
        return owner || permissions.contains(permission);
    }

    /** The rank used in comparisons: the owner role is always on top. */
    public int effectiveRank() {
        return owner ? Integer.MAX_VALUE : rank;
    }

    public boolean outranks(Role other) {
        return effectiveRank() > other.effectiveRank();
    }

    /** Everything the role allows, the owner's included. */
    public Set<Permission> effectivePermissions() {
        return owner ? EnumSet.allOf(Permission.class) : permissions;
    }
}
