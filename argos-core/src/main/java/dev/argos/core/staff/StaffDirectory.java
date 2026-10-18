package dev.argos.core.staff;

import dev.argos.core.connections.RequestException;
import dev.argos.protocol.StaffRole;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.StaffMember;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Staff roles live in the Core only. Permission plugins on the servers cannot grant them, so a broken permission
 * setup never gives anyone staff powers in Argos.
 */
@Repository
public class StaffDirectory {

    private final JdbcClient jdbc;

    public StaffDirectory(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<StaffRole> roleOf(UUID playerId) {
        return jdbc.sql("SELECT role FROM staff WHERE uuid = ? AND status = 'ACTIVE' AND role IS NOT NULL")
                .param(playerId)
                .query(String.class)
                .optional()
                .map(StaffRole::valueOf);
    }

    /** The actor's role if it is at least {@code minimum}, otherwise the request fails. */
    public StaffRole require(UUID actor, StaffRole minimum) {
        if (actor == null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "No actor given");
        }
        StaffRole role = roleOf(actor).orElseThrow(() -> new RequestException(ErrorCodes.NO_PERMISSION,
                "You have no staff role in Argos"));
        if (!role.atLeast(minimum)) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, "This needs the role " + minimum + " or higher");
        }
        return role;
    }

    public List<StaffMember> active() {
        return jdbc.sql("""
                SELECT s.uuid, p.name, s.role FROM staff s JOIN players p ON p.uuid = s.uuid
                WHERE s.status = 'ACTIVE' AND s.role IS NOT NULL
                ORDER BY p.name
                """)
                .query((rs, row) -> new StaffMember(rs.getObject("uuid", UUID.class), rs.getString("name"),
                        StaffRole.valueOf(rs.getString("role"))))
                .list();
    }

    /** Gives a player a role right away. Until the Console exists, this is how staff gets set up. */
    public void assign(UUID playerId, StaffRole role) {
        jdbc.sql("""
                INSERT INTO staff (uuid, role, status, approved_at) VALUES (?, ?, 'ACTIVE', now())
                ON CONFLICT (uuid) DO UPDATE SET role = EXCLUDED.role, status = 'ACTIVE', approved_at = now()
                """)
                .params(playerId, role.name())
                .update();
    }

    /** Takes the role away. The row stays, because punishments refer to the staff member who issued them. */
    public void revoke(UUID playerId) {
        jdbc.sql("UPDATE staff SET role = NULL, status = 'LOCKED' WHERE uuid = ?").param(playerId).update();
    }
}
