package dev.argos.core.staff;

import dev.argos.core.connections.RequestException;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.StaffMember;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Who has which staff role. Roles live in the Core only: permission plugins on the servers cannot grant them, so a
 * broken permission setup never gives anyone staff powers in Argos.
 */
@Repository
public class StaffDirectory {

    private static final String ROLE_OF = """
            SELECT r.id, r.name, r.rank, r.permissions, r.owner, r.second_approval, r.rules::text AS rules
            FROM staff s JOIN staff_roles r ON r.id = s.role_id
            WHERE s.uuid = ? AND s.status = 'ACTIVE'
            """;
    private static final String ASSIGN = """
            INSERT INTO staff (uuid, role_id, status, approved_at) VALUES (?, ?, 'ACTIVE', now())
            ON CONFLICT (uuid) DO UPDATE SET role_id = EXCLUDED.role_id, status = 'ACTIVE', approved_at = now()
            """;
    private static final String REVOKE = "UPDATE staff SET role_id = NULL, status = 'LOCKED' WHERE uuid = ?";
    /**
     * Part of the statement, so it also holds for someone who becomes Manager in the very same moment. Compares the
     * role's id, because PostgreSQL checks that again after waiting for the other change; an EXISTS it would not.
     */
    private static final String UNLESS_OWNER = """
            (staff.status <> 'ACTIVE' OR staff.role_id IS DISTINCT FROM (SELECT id FROM staff_roles WHERE owner))
            """;

    private final JdbcClient jdbc;

    public StaffDirectory(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Role> roleOf(UUID playerId) {
        return jdbc.sql(ROLE_OF).param(playerId).query(RoleRepository::map).optional();
    }

    /** The actor's role if they have one, otherwise the request fails. */
    public Role requireStaff(UUID actor) {
        if (actor == null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "No actor given");
        }
        return roleOf(actor).orElseThrow(() -> new RequestException(ErrorCodes.NO_PERMISSION,
                "You have no staff role in Argos"));
    }

    /** The actor's role if it has the permission, otherwise the request fails. */
    public Role require(UUID actor, Permission permission) {
        Role role = requireStaff(actor);
        if (!role.has(permission)) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, "Your role " + role.name()
                    + " does not allow this: " + permission.description().toLowerCase(Locale.ROOT));
        }
        return role;
    }

    /** Everyone with a role, with what their role allows, for the servers. */
    public List<StaffMember> active() {
        return jdbc.sql("""
                SELECT s.uuid, p.name, r.id, r.name AS role_name, r.rank, r.permissions, r.owner
                FROM staff s JOIN players p ON p.uuid = s.uuid JOIN staff_roles r ON r.id = s.role_id
                WHERE s.status = 'ACTIVE'
                ORDER BY p.name
                """)
                .query((rs, row) -> {
                    Role role = new Role(rs.getLong("id"), rs.getString("role_name"), rs.getInt("rank"),
                            RoleRepository.permissionsOf(rs.getArray("permissions")), rs.getBoolean("owner"));
                    return new StaffMember(rs.getObject("uuid", UUID.class), rs.getString("name"), role.name(),
                            role.effectivePermissions().stream().map(Permission::key).sorted().toList());
                })
                .list();
    }

    /**
     * Gives a player a role right away, even a Manager a lower one. Only another Manager may do that, in the Console;
     * everything else uses {@link #assignUnlessOwner}.
     */
    public void assign(UUID playerId, Role role) {
        jdbc.sql(ASSIGN).params(playerId, role.id()).update();
        if (role.owner()) {
            // Nobody asks for another role while they are Manager.
            jdbc.sql("DELETE FROM staff_role_requests WHERE player_uuid = ?").param(playerId).update();
        }
    }

    /** Gives a player a role unless they are Manager. @return false for a Manager, who stays one */
    public boolean assignUnlessOwner(UUID playerId, Role role) {
        return jdbc.sql(ASSIGN + " WHERE " + UNLESS_OWNER).params(playerId, role.id()).update() > 0;
    }

    /**
     * Takes the role away, even from a Manager; see {@link #assign}. The row stays, because punishments refer to the
     * staff member who issued them.
     */
    public void revoke(UUID playerId) {
        jdbc.sql(REVOKE).param(playerId).update();
    }

    /** Takes the role away unless it is Manager. @return false for a Manager, who stays one */
    public boolean revokeUnlessOwner(UUID playerId) {
        return jdbc.sql(REVOKE + " AND " + UNLESS_OWNER).param(playerId).update() > 0;
    }
}
