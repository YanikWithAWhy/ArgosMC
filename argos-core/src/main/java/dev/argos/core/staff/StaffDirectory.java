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

    /** Gives a player a role right away. */
    public void assign(UUID playerId, Role role) {
        jdbc.sql("""
                INSERT INTO staff (uuid, role_id, status, approved_at) VALUES (?, ?, 'ACTIVE', now())
                ON CONFLICT (uuid) DO UPDATE SET role_id = EXCLUDED.role_id, status = 'ACTIVE', approved_at = now()
                """)
                .params(playerId, role.id())
                .update();
    }

    /** Takes the role away. The row stays, because punishments refer to the staff member who issued them. */
    public void revoke(UUID playerId) {
        jdbc.sql("UPDATE staff SET role_id = NULL, status = 'LOCKED' WHERE uuid = ?").param(playerId).update();
    }

    /** Whether anyone still has the owner role, so the last Manager cannot be removed by accident. */
    public int ownerCount() {
        return jdbc.sql("""
                SELECT count(*) FROM staff s JOIN staff_roles r ON r.id = s.role_id
                WHERE s.status = 'ACTIVE' AND r.owner
                """)
                .query(Integer.class)
                .single();
    }
}
