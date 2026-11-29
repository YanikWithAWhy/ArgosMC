package dev.argos.core.console.api;

import dev.argos.core.connections.RequestException;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.RoleRepository;
import dev.argos.core.staff.RoleRules;
import dev.argos.core.staff.RoleService;
import dev.argos.core.staff.RoleSettings;
import dev.argos.core.staff.RoleSync;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.RoleNodes;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.List;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Roles and their permissions, only for Managers. Every change needs a code with the request itself. */
@RestController
@RequestMapping("/api/roles")
class RoleController {

    private final RoleRepository roles;
    private final RoleService service;
    private final RoleSync sync;
    private final RoleSettings settings;
    private final Access access;

    RoleController(RoleRepository roles, RoleService service, RoleSync sync, RoleSettings settings, Access access) {
        this.roles = roles;
        this.service = service;
        this.sync = sync;
        this.settings = settings;
        this.access = access;
    }

    /**
     * @param node the part after argos.role.; empty takes the name, absent keeps the current one
     * @param secondApproval whether the role's permanent bans need a second person; absent keeps it
     */
    record RoleRequest(String name, List<String> permissions, String node, Boolean secondApproval,
            RoleRules.Changes rules) {
    }

    record SourceRequest(RoleSettings.Source source) {
    }

    record GameCheckRequest(boolean enabled) {
    }

    @GetMapping
    Views.Roles list(ConsoleUser user) {
        access.require(user, Permission.STAFF_MANAGE);
        return roles();
    }

    record OrderRequest(List<Long> ids) {
    }

    @PostMapping
    @Transactional
    Views.Roles create(ConsoleUser user, @RequestBody RoleRequest request, HttpServletRequest http) {
        access.requireCode(user, Permission.STAFF_MANAGE, http);
        service.create(user.id(), request.name(), request.permissions(), request.node(), request.secondApproval(),
                request.rules());
        sync.publish(false);
        return roles();
    }

    @PutMapping("/{id}")
    @Transactional
    Views.Roles update(ConsoleUser user, @PathVariable long id, @RequestBody RoleRequest request,
            HttpServletRequest http) {
        access.requireCode(user, Permission.STAFF_MANAGE, http);
        service.update(user.id(), id, request.name(), request.permissions(), request.node(),
                request.secondApproval(), request.rules());
        sync.publish(false);
        return roles();
    }

    /** The roles below Manager, most senior first. */
    @PutMapping("/order")
    @Transactional
    Views.Roles order(ConsoleUser user, @RequestBody OrderRequest request, HttpServletRequest http) {
        access.requireCode(user, Permission.STAFF_MANAGE, http);
        service.reorder(user.id(), request.ids());
        sync.publish(false);
        return roles();
    }

    @DeleteMapping("/{id}")
    @Transactional
    Views.Roles delete(ConsoleUser user, @PathVariable long id, HttpServletRequest http) {
        access.requireCode(user, Permission.STAFF_MANAGE, http);
        service.delete(user.id(), id);
        sync.publish(false);
        return roles();
    }

    /** What switching the source of roles would do, for the warning before it. */
    @GetMapping("/source/preview")
    RoleSync.SwitchPreview preview(ConsoleUser user, @RequestParam RoleSettings.Source to) {
        access.require(user, Permission.STAFF_MANAGE);
        return sync.preview(to);
    }

    @PutMapping("/source")
    @Transactional
    Views.Roles source(ConsoleUser user, @RequestBody SourceRequest request, HttpServletRequest http) {
        access.requireCode(user, Permission.STAFF_MANAGE, http);
        if (request.source() == null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Choose the source of roles");
        }
        sync.switchSource(user.id(), request.source());
        return roles();
    }

    @PutMapping("/game-check")
    @Transactional
    Views.Roles gameCheck(ConsoleUser user, @RequestBody GameCheckRequest request, HttpServletRequest http) {
        access.requireCode(user, Permission.STAFF_MANAGE, http);
        sync.gameCheck(user.id(), request.enabled());
        return roles();
    }

    private Views.Roles roles() {
        List<Views.RoleView> list = roles.all().stream().map(this::view).toList();
        List<Views.PermissionView> permissions = Arrays.stream(Permission.values())
                .map(p -> new Views.PermissionView(p.key(), p.group(), p.description(), p.assignable()))
                .toList();
        return new Views.Roles(list, permissions, settings.source(), settings.gameCheck(), RoleNodes.PREFIX,
                RoleSync.PROBE);
    }

    private Views.RoleView view(Role role) {
        return new Views.RoleView(role.id(), role.name(), role.rank(), role.owner(),
                role.effectivePermissions().stream().map(Permission::key).sorted().toList(), roles.members(role.id()),
                roles.node(role.id()).orElse(null), role.secondApproval(), role.rules());
    }
}
