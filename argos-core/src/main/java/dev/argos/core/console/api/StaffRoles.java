package dev.argos.core.console.api;

import com.google.gson.JsonObject;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.RoleRepository;
import dev.argos.core.staff.RoleSettings;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.RoleNodes;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Gives players a role, for the team page and the onboarding. Callers check the permission and the code. */
@Component
class StaffRoles {

    private final StaffDirectory staff;
    private final RoleRepository roles;
    private final RoleSettings roleSettings;
    private final PlayerDirectory players;
    private final AuditLog audit;

    StaffRoles(StaffDirectory staff, RoleRepository roles, RoleSettings roleSettings, PlayerDirectory players,
            AuditLog audit) {
        this.staff = staff;
        this.roles = roles;
        this.roleSettings = roleSettings;
        this.players = players;
        this.audit = audit;
    }

    void set(ConsoleUser user, UUID id, Long roleId) {
        if (roleId == null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Choose a role");
        }
        Role role = roles.find(roleId).orElseThrow(() -> new RequestException(ErrorCodes.INVALID_REQUEST,
                "This role does not exist any more"));
        if (roleSettings.nodes() && !role.owner()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Roles come from permission nodes: give "
                    + RoleNodes.PREFIX + roles.node(role.id()).orElse("?")
                    + " with your permission plugin, or switch the source of roles under Roles");
        }
        notSelf(user, id);
        players.find(id).orElseThrow(() -> new RequestException(ErrorCodes.UNKNOWN_PLAYER, "Unknown player"));
        JsonObject details = new JsonObject();
        staff.roleOf(id).ifPresent(previous -> details.addProperty("from", previous.name()));
        staff.assign(id, role);
        details.addProperty("role", role.name());
        audit.record(user.id(), "staff_role_set", id, details);
    }

    static void notSelf(ConsoleUser user, UUID id) {
        if (user.id().equals(id)) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Ask another Manager to change your own access");
        }
    }
}
