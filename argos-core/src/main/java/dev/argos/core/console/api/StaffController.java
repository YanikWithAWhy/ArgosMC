package dev.argos.core.console.api;

import com.google.gson.JsonObject;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.auth.ConsoleAuth;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.players.KnownPlayer;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.RoleRepository;
import dev.argos.core.staff.RoleSettings;
import dev.argos.core.staff.RoleSync;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.RoleNodes;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Staff roles and Console access, only for Managers. Every change needs a code from the authenticator app with
 * the request itself. Nobody changes their own role or account here, so nobody locks themselves out by accident.
 */
@RestController
@RequestMapping("/api/staff")
class StaffController {

    private final AdminQueries queries;
    private final StaffDirectory staff;
    private final RoleRepository roles;
    private final PlayerDirectory players;
    private final ConsoleAuth auth;
    private final AuditLog audit;
    private final Access access;
    private final RoleSync roleSync;
    private final RoleSettings roleSettings;

    StaffController(AdminQueries queries, StaffDirectory staff, RoleRepository roles, PlayerDirectory players,
            ConsoleAuth auth, AuditLog audit, Access access, RoleSync roleSync, RoleSettings roleSettings) {
        this.roleSync = roleSync;
        this.roleSettings = roleSettings;
        this.queries = queries;
        this.staff = staff;
        this.roles = roles;
        this.players = players;
        this.auth = auth;
        this.audit = audit;
        this.access = access;
    }

    record AddRequest(String name, Long roleId) {
    }

    record RoleRequest(Long roleId) {
    }

    record LockRequest(String reason) {
    }

    @GetMapping
    List<Views.StaffRow> list(ConsoleUser user) {
        access.require(user, Permission.STAFF_MANAGE);
        return queries.staff();
    }

    @PostMapping
    @Transactional
    List<Views.StaffRow> add(ConsoleUser user, @RequestBody AddRequest request, HttpServletRequest http) {
        access.requireCode(user, Permission.STAFF_MANAGE, http);
        if (request.name() == null || request.name().isBlank()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Enter the player's Minecraft name");
        }
        KnownPlayer player = players.findByName(request.name().strip()).orElseThrow(() -> new RequestException(
                ErrorCodes.UNKNOWN_PLAYER, "Nobody called " + request.name().strip()
                        + " has played here yet; they need to join once first"));
        setRole(user, player.id(), request.roleId());
        return queries.staff();
    }

    @PutMapping("/{id}/role")
    @Transactional
    List<Views.StaffRow> role(ConsoleUser user, @PathVariable UUID id, @RequestBody RoleRequest request,
            HttpServletRequest http) {
        access.requireCode(user, Permission.STAFF_MANAGE, http);
        setRole(user, id, request.roleId());
        return queries.staff();
    }

    @DeleteMapping("/{id}/role")
    @Transactional
    List<Views.StaffRow> removeRole(ConsoleUser user, @PathVariable UUID id, HttpServletRequest http) {
        access.requireCode(user, Permission.STAFF_MANAGE, http);
        notSelf(user, id);
        JsonObject details = new JsonObject();
        details.addProperty("role", staff.roleOf(id).map(Role::name).orElse(null));
        staff.revoke(id);
        audit.record(user.id(), "staff_role_removed", id, details);
        return queries.staff();
    }

    /** Confirms the higher role someone got through permission nodes. */
    @PostMapping("/{id}/role-request/approve")
    @Transactional
    List<Views.StaffRow> approveRole(ConsoleUser user, @PathVariable UUID id, HttpServletRequest http) {
        access.requireCode(user, Permission.STAFF_MANAGE, http);
        notSelf(user, id);
        roleSync.approve(user.id(), id);
        return queries.staff();
    }

    @PostMapping("/{id}/role-request/decline")
    @Transactional
    List<Views.StaffRow> declineRole(ConsoleUser user, @PathVariable UUID id, HttpServletRequest http) {
        access.requireCode(user, Permission.STAFF_MANAGE, http);
        roleSync.decline(user.id(), id);
        return queries.staff();
    }

    @PostMapping("/{id}/approve")
    @Transactional
    List<Views.StaffRow> approve(ConsoleUser user, @PathVariable UUID id, HttpServletRequest http) {
        access.requireCode(user, Permission.STAFF_MANAGE, http);
        notSelf(user, id);
        auth.approve(user.id(), id);
        return queries.staff();
    }

    @PostMapping("/{id}/lock")
    @Transactional
    List<Views.StaffRow> lock(ConsoleUser user, @PathVariable UUID id, @RequestBody LockRequest request,
            HttpServletRequest http) {
        access.requireCode(user, Permission.STAFF_MANAGE, http);
        auth.lock(user.id(), id, request.reason());
        return queries.staff();
    }

    @PostMapping("/{id}/unlock")
    @Transactional
    List<Views.StaffRow> unlock(ConsoleUser user, @PathVariable UUID id, HttpServletRequest http) {
        access.requireCode(user, Permission.STAFF_MANAGE, http);
        auth.unlock(user.id(), id);
        return queries.staff();
    }

    @PostMapping("/{id}/reset")
    @Transactional
    List<Views.StaffRow> reset(ConsoleUser user, @PathVariable UUID id, HttpServletRequest http) {
        access.requireCode(user, Permission.STAFF_MANAGE, http);
        auth.reset(user.id(), id);
        return queries.staff();
    }

    private void setRole(ConsoleUser user, UUID id, Long roleId) {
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

    private static void notSelf(ConsoleUser user, UUID id) {
        if (user.id().equals(id)) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Ask another Manager to change your own access");
        }
    }
}
