package dev.argos.core.staff;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.connections.RequestException;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.RoleNodes;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Managers create roles, order them by rank and give them permissions. The owner role, Manager, is fixed:
 * it is always on top and has every permission. Changes reach the servers with the next staff sync.
 */
@Service
public class RoleService {

    public static final int MAX_NAME = 32;
    private static final Pattern NODE = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final int RANK_STEP = 10;

    private final RoleRepository roles;
    private final StaffDirectory staff;
    private final AuditLog audit;

    RoleService(RoleRepository roles, StaffDirectory staff, AuditLog audit) {
        this.roles = roles;
        this.staff = staff;
        this.audit = audit;
    }

    /** New roles start below all others, so they never outrank anyone until moved up. */
    @Transactional
    public Role create(UUID actor, String name, Collection<String> permissionKeys, String node, Boolean secondApproval) {
        return create(actor, name, permissionKeys, node, secondApproval, null);
    }

    /** @param rules how the role's permissions are weighed; {@code null} for the rules Argos always had */
    @Transactional
    public Role create(UUID actor, String name, Collection<String> permissionKeys, String node, Boolean secondApproval,
            RoleRules.Changes rules) {
        staff.require(actor, Permission.STAFF_MANAGE);
        String cleanName = name(name, null);
        Set<Permission> permissions = permissions(permissionKeys);
        String cleanNode = node(node, cleanName, null);
        int rank = roles.all().stream().filter(role -> !role.owner()).mapToInt(Role::rank).min()
                .orElse(RANK_STEP * 2) - RANK_STEP;
        long id = roles.create(cleanName, rank, permissions, cleanNode);
        // On unless asked otherwise: a permanent ban is worth a second look.
        boolean approval = secondApproval == null || secondApproval;
        roles.secondApproval(id, approval);
        RoleRules chosen = RoleRules.DEFAULTS.with(rules);
        roles.rules(id, chosen);
        JsonObject details = details(cleanName);
        details.addProperty("node", RoleNodes.PREFIX + cleanNode);
        details.add("permissions", keys(permissions));
        details.addProperty("secondApproval", approval);
        details.add("rules", chosen.toJson());
        audit.record(actor, "role_created", null, details);
        return roles.find(id).orElseThrow();
    }

    @Transactional
    /**
     * @param node the part after {@code argos.role.}; {@code null} keeps the current one
     * @param secondApproval whether permanent bans by the role need a second person; {@code null} keeps it
     */
    public Role update(UUID actor, long id, String name, Collection<String> permissionKeys, String node,
            Boolean secondApproval) {
        return update(actor, id, name, permissionKeys, node, secondApproval, null);
    }

    /** @param rules changes to how the role's permissions are weighed; {@code null} keeps them */
    @Transactional
    public Role update(UUID actor, long id, String name, Collection<String> permissionKeys, String node,
            Boolean secondApproval, RoleRules.Changes rules) {
        staff.require(actor, Permission.STAFF_MANAGE);
        Role role = editable(id);
        String cleanName = name(name, id);
        Set<Permission> permissions = permissions(permissionKeys);
        String previousNode = roles.node(id).orElse(null);
        String cleanNode = node == null && previousNode != null ? previousNode : node(node, cleanName, id);
        roles.update(id, cleanName, permissions, cleanNode);
        if (secondApproval != null) {
            roles.secondApproval(id, secondApproval);
        }
        RoleRules changed = role.rules().with(rules);
        roles.rules(id, changed);
        JsonObject details = details(cleanName);
        if (secondApproval != null && secondApproval != role.secondApproval()) {
            details.addProperty("secondApproval", secondApproval);
        }
        if (!changed.equals(role.rules())) {
            details.add("rules", changed.toJson());
        }
        if (!cleanName.equals(role.name())) {
            details.addProperty("from", role.name());
        }
        if (!cleanNode.equals(previousNode)) {
            details.addProperty("node", RoleNodes.PREFIX + cleanNode);
        }
        Set<Permission> added = EnumSet.noneOf(Permission.class);
        added.addAll(permissions);
        added.removeAll(role.permissions());
        Set<Permission> removed = EnumSet.noneOf(Permission.class);
        removed.addAll(role.permissions());
        removed.removeAll(permissions);
        details.add("added", keys(added));
        details.add("removed", keys(removed));
        audit.record(actor, "role_updated", null, details);
        return roles.find(id).orElseThrow();
    }

    /**
     * Puts the roles below Manager in this order, most senior first. The ranks they have now are handed out again
     * from the top, so only the roles that moved change rank; Manager stays on top.
     */
    @Transactional
    public void reorder(UUID actor, List<Long> ids) {
        staff.require(actor, Permission.STAFF_MANAGE);
        List<Role> current = roles.all().stream().filter(role -> !role.owner()).toList();
        Map<Long, Role> byId = current.stream().collect(Collectors.toMap(Role::id, role -> role));
        if (ids == null || ids.size() != current.size() || !byId.keySet().equals(Set.copyOf(ids))) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Someone changed the roles in the meantime. Reload the page.");
        }
        boolean changed = false;
        for (int index = 0; index < ids.size(); index++) {
            Role role = byId.get(ids.get(index));
            int rank = current.get(index).rank();
            if (role.rank() != rank) {
                roles.rank(role.id(), rank);
                changed = true;
            }
        }
        if (changed) {
            JsonObject details = new JsonObject();
            JsonArray order = new JsonArray();
            ids.stream().map(byId::get).map(Role::name).forEach(order::add);
            details.add("order", order);
            audit.record(actor, "roles_reordered", null, details);
        }
    }

    /** Only roles nobody has any more can go. */
    @Transactional
    public void delete(UUID actor, long id) {
        staff.require(actor, Permission.STAFF_MANAGE);
        Role role = editable(id);
        int members = roles.members(id);
        if (members > 0) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, members == 1
                    ? "1 staff member still has the role " + role.name() + "; give them another role first"
                    : members + " staff members still have the role " + role.name() + "; give them another role first");
        }
        roles.detach(id);
        roles.delete(id);
        audit.record(actor, "role_deleted", null, details(role.name()));
    }

    private Role editable(long id) {
        Role role = roles.find(id).orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "There is no such role"));
        if (role.owner()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST,
                    role.name() + " always has every permission and stays on top");
        }
        return role;
    }

    private String name(String name, Long id) {
        String clean = name == null ? "" : name.strip().replaceAll("\\s+", " ");
        if (clean.isEmpty()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Give the role a name");
        }
        if (clean.length() > MAX_NAME) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Role names are limited to " + MAX_NAME + " characters");
        }
        Optional<Role> same = roles.findByName(clean);
        if (same.isPresent() && (id == null || same.get().id() != id)) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "There already is a role called " + same.get().name());
        }
        return clean;
    }

    /**
     * The part after {@code argos.role.}: a-z, 0-9, _ and -. Empty takes the role's name. The probe node is
     * reserved for recognising wildcards, and no two roles share a node.
     */
    private String node(String node, String name, Long id) {
        String clean = node == null ? "" : node.strip().toLowerCase(Locale.ROOT);
        if (clean.startsWith(RoleNodes.PREFIX)) {
            clean = clean.substring(RoleNodes.PREFIX.length());
        }
        if (clean.isEmpty()) {
            clean = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
        }
        if (!NODE.matcher(clean).matches()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "After " + RoleNodes.PREFIX
                    + " a node may only use a-z, 0-9, _ and -, up to 32 characters");
        }
        if (clean.equals(RoleSync.PROBE)) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, RoleNodes.PREFIX + RoleSync.PROBE
                    + " is reserved: Argos uses it to recognise wildcard permissions");
        }
        Optional<Role> same = roles.findByNode(clean);
        if (same.isPresent() && (id == null || same.get().id() != id)) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "The role " + same.get().name() + " already uses "
                    + RoleNodes.PREFIX + clean);
        }
        return clean;
    }

    private static Set<Permission> permissions(Collection<String> keys) {
        Set<Permission> permissions = EnumSet.noneOf(Permission.class);
        if (keys == null) {
            return permissions;
        }
        for (String key : keys) {
            Permission permission = Permission.byKey(key).orElseThrow(() -> new RequestException(
                    ErrorCodes.INVALID_REQUEST, "There is no permission " + key));
            if (!permission.assignable()) {
                throw new RequestException(ErrorCodes.INVALID_REQUEST,
                        "Only Managers can " + permission.description().toLowerCase(Locale.ROOT));
            }
            permissions.add(permission);
        }
        return permissions;
    }

    private static JsonObject details(String role) {
        JsonObject details = new JsonObject();
        details.addProperty("role", role);
        return details;
    }

    private static JsonArray keys(Set<Permission> permissions) {
        JsonArray array = new JsonArray();
        permissions.stream().map(Permission::key).sorted().forEach(array::add);
        return array;
    }
}
