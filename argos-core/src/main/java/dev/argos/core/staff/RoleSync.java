package dev.argos.core.staff;

import com.google.gson.JsonObject;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.connections.Connection;
import dev.argos.core.connections.ConnectionListener;
import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.core.connections.RequestException;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.support.AfterCommit;
import dev.argos.core.support.Sql;
import dev.argos.protocol.Push;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.RoleNodes;
import dev.argos.protocol.rpc.Topics;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Roles from permission nodes. The proxy (or a standalone Agent) checks every player for the nodes of the roles and
 * reports which they have; the highest of those roles counts. A lower role or none takes effect at once, a higher
 * one waits until a Manager confirms it. Whoever has a wildcard such as {@code *} has every role node, so for them
 * the highest role below Manager counts, unless {@code argos.role.*} is set to false for them.
 *
 * <p>Manager itself neither comes from a node nor goes with one: only another Manager takes it away, in the Console.
 * Until then the nodes of a Manager do not count and ask for no other role.
 *
 * <p>The Console only lets in staff whose role the proxy confirmed while they were online: at all, and with the
 * game check switched on, within the last 24 hours.
 */
@Service
public class RoleSync implements ConnectionListener {

    /** A node no role may use: whoever has it has a wildcard, and with it every role node. */
    public static final String PROBE = "wildcard-probe";
    public static final Duration CONFIRMATION_WINDOW = Duration.ofHours(24);

    /** A higher role waiting for a Manager, or one a Manager declined. */
    public record Request(UUID player, String name, long roleId, String role, String status, String server,
            Instant requestedAt) {
    }

    /** What switching the source would do, for the warning before it. */
    public record SwitchPreview(RoleSettings.Source to, int offlineStaff, int onlineStaff, int pendingRequests) {
    }

    private final JdbcClient jdbc;
    private final RoleRepository roles;
    private final StaffDirectory staff;
    private final RoleSettings settings;
    private final AuditLog audit;
    private final StaffAlerts alerts;
    private final ConnectionRegistry connections;
    private final OnlinePlayers online;
    private volatile RoleNodes lastPublished;

    RoleSync(JdbcClient jdbc, RoleRepository roles, StaffDirectory staff, RoleSettings settings, AuditLog audit,
            StaffAlerts alerts, ConnectionRegistry connections, OnlinePlayers online) {
        this.jdbc = jdbc;
        this.roles = roles;
        this.staff = staff;
        this.settings = settings;
        this.audit = audit;
        this.alerts = alerts;
        this.connections = connections;
        this.online = online;
    }

    // Reports from the proxy

    /**
     * What a login server found about a player's role nodes. Ignored unless roles come from nodes.
     *
     * @param roleIds the roles whose node the player has
     * @param wildcard the player has the probe node too, through a wildcard such as {@code *}: they count as having
     *     every role node
     * @param wasOnline checked while the player was on the network; only then does it confirm their role
     */
    @Transactional
    public void reported(UUID player, String name, Collection<Long> roleIds, boolean wildcard, boolean wasOnline,
            String server, Instant now) {
        if (!settings.nodes()) {
            return;
        }
        Optional<Role> current = staff.roleOf(player);
        if (current.isPresent() && current.get().owner()) {
            // Manager is given and taken in the Console only: nodes neither lower it nor ask for another role.
            dropRequest(player);
            confirm(player, wasOnline, now);
            return;
        }
        Set<Long> wanted = Set.copyOf(roleIds);
        Optional<Role> best = roles.all().stream()
                .filter(role -> !role.owner() && (wildcard || wanted.contains(role.id())))
                .max(Comparator.comparingInt(Role::rank));

        if (best.isEmpty()) {
            dropRequest(player);
            if (current.isPresent() && staff.revokeUnlessOwner(player)) {
                auditChange(player, current.get(), null, server);
            }
            return;
        }
        Role role = best.get();
        if (current.isEmpty() || role.outranks(current.get())) {
            request(player, name, role, server);
        } else {
            dropRequest(player);
            if (role.id() != current.get().id() && staff.assignUnlessOwner(player, role)) {
                auditChange(player, current.get(), role, server);
            }
        }
        if (current.isPresent()) {
            // The role they keep, or the lower one they now have, is confirmed.
            confirm(player, wasOnline, now);
        }
    }

    private void confirm(UUID player, boolean wasOnline, Instant now) {
        if (wasOnline) {
            jdbc.sql("UPDATE staff SET confirmed_at = ? WHERE uuid = ?").params(Sql.utc(now), player).update();
        }
    }

    private void request(UUID player, String name, Role role, String server) {
        Optional<Request> existing = request(player);
        if (existing.isPresent() && existing.get().roleId() == role.id()) {
            // Asked already, or declined: nothing new until the nodes change.
            return;
        }
        jdbc.sql("""
                INSERT INTO staff_role_requests (player_uuid, role_id, status, server, requested_at)
                VALUES (?, ?, 'PENDING', ?, now())
                ON CONFLICT (player_uuid) DO UPDATE SET role_id = EXCLUDED.role_id, status = 'PENDING',
                    server = EXCLUDED.server, requested_at = now(), decided_by = NULL, decided_at = NULL
                """)
                .params(player, role.id(), server)
                .update();
        JsonObject details = new JsonObject();
        details.addProperty("role", role.name());
        details.addProperty("server", server);
        audit.record(null, "staff_role_requested", player, details);
        alerts.send(Permission.STAFF_MANAGE, "alert.role-request", List.of(name, role.name()), null);
    }

    private void dropRequest(UUID player) {
        jdbc.sql("DELETE FROM staff_role_requests WHERE player_uuid = ?").param(player).update();
    }

    private void auditChange(UUID player, Role from, Role to, String server) {
        JsonObject details = new JsonObject();
        details.addProperty("source", "nodes");
        details.addProperty("server", server);
        if (from != null) {
            details.addProperty("from", from.name());
        }
        if (to == null) {
            details.addProperty("role", from == null ? null : from.name());
            audit.record(null, "staff_role_removed", player, details);
        } else {
            details.addProperty("role", to.name());
            audit.record(null, "staff_role_set", player, details);
        }
    }

    // Requests

    public List<Request> requests() {
        return jdbc.sql(REQUESTS + " ORDER BY q.status = 'PENDING' DESC, q.requested_at DESC")
                .query(RoleSync::mapRequest)
                .list();
    }

    public Optional<Request> request(UUID player) {
        return jdbc.sql(REQUESTS + " WHERE q.player_uuid = ?").param(player).query(RoleSync::mapRequest).optional();
    }

    /** A Manager confirms a higher role someone got through nodes. */
    @Transactional
    public void approve(UUID actor, UUID player) {
        staff.require(actor, Permission.STAFF_MANAGE);
        Request request = pending(player);
        Role role = roles.find(request.roleId()).orElseThrow(() -> new RequestException(ErrorCodes.INVALID_REQUEST,
                "This role does not exist any more"));
        Optional<Role> previous = staff.roleOf(player);
        if (!staff.assignUnlessOwner(player, role)) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST,
                    request.name() + " became Manager in the meantime, so there is nothing to confirm");
        }
        dropRequest(player);
        JsonObject details = new JsonObject();
        details.addProperty("source", "nodes");
        details.addProperty("role", role.name());
        previous.ifPresent(from -> details.addProperty("from", from.name()));
        audit.record(actor, "staff_role_set", player, details);
    }

    /** A Manager declines; the same role is not asked for again until the player's nodes change. */
    @Transactional
    public void decline(UUID actor, UUID player) {
        staff.require(actor, Permission.STAFF_MANAGE);
        Request request = pending(player);
        jdbc.sql("""
                UPDATE staff_role_requests SET status = 'DECLINED', decided_by = ?, decided_at = now()
                WHERE player_uuid = ?
                """)
                .params(actor, player)
                .update();
        JsonObject details = new JsonObject();
        details.addProperty("role", request.role());
        audit.record(actor, "staff_role_declined", player, details);
    }

    private Request pending(UUID player) {
        return request(player).filter(request -> request.status().equals("PENDING"))
                .orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "There is no such request any more"));
    }

    // The source of roles

    public SwitchPreview preview(RoleSettings.Source to) {
        List<UUID> members = nodeStaff();
        int onlineStaff = (int) members.stream().filter(online::isOnline).count();
        int pending = jdbc.sql("SELECT count(*) FROM staff_role_requests WHERE status = 'PENDING'")
                .query(Integer.class).single();
        return new SwitchPreview(to, members.size() - onlineStaff, onlineStaff, pending);
    }

    /**
     * Nodes to Console: everyone keeps the role they have, requests are dropped. Console to nodes: staff who are
     * offline lose Console access until they join once; everyone online is checked against the nodes right away.
     */
    @Transactional
    public void switchSource(UUID actor, RoleSettings.Source to) {
        staff.require(actor, Permission.STAFF_MANAGE);
        RoleSettings.Source from = settings.source();
        if (from == to) {
            return;
        }
        if (to == RoleSettings.Source.NODES) {
            for (UUID member : nodeStaff()) {
                if (!online.isOnline(member)) {
                    jdbc.sql("UPDATE staff SET confirmed_at = NULL WHERE uuid = ?").param(member).update();
                }
            }
        } else {
            jdbc.sql("DELETE FROM staff_role_requests").update();
        }
        settings.source(to, actor);
        JsonObject details = new JsonObject();
        details.addProperty("from", from.name());
        details.addProperty("to", to.name());
        audit.record(actor, "role_source_changed", null, details);
        AfterCommit.run(() -> publish(true));
    }

    @Transactional
    public void gameCheck(UUID actor, boolean enabled) {
        staff.require(actor, Permission.STAFF_MANAGE);
        if (settings.gameCheck() == enabled) {
            return;
        }
        settings.gameCheck(enabled, actor);
        JsonObject details = new JsonObject();
        details.addProperty("enabled", enabled);
        audit.record(actor, "console_game_check_changed", null, details);
    }

    /** Staff whose role nodes decide: everyone with a role except Managers. */
    private List<UUID> nodeStaff() {
        return jdbc.sql("""
                SELECT s.uuid FROM staff s JOIN staff_roles r ON r.id = s.role_id
                WHERE s.status = 'ACTIVE' AND NOT r.owner
                """)
                .query(UUID.class)
                .list();
    }

    // The Console gate

    /**
     * Whether the Console may let this staff member in: always with roles from the Console and for Managers,
     * otherwise once the proxy confirmed their role in game, recently if the game check is on.
     */
    public boolean confirmed(UUID player, Role role, Instant now) {
        if (role == null || role.owner() || !settings.nodes()) {
            return true;
        }
        Instant confirmedAt = jdbc.sql("SELECT confirmed_at FROM staff WHERE uuid = ?").param(player)
                .query((rs, row) -> Optional.ofNullable(Sql.instant(rs, "confirmed_at")))
                .optional()
                .flatMap(found -> found)
                .orElse(null);
        return confirmed(false, confirmedAt, now);
    }

    /** The same, for a role and confirmation already read. */
    public boolean confirmed(boolean owner, Instant confirmedAt, Instant now) {
        if (owner || !settings.nodes()) {
            return true;
        }
        return confirmedAt != null && (!settings.gameCheck() || confirmedAt.isAfter(now.minus(CONFIRMATION_WINDOW)));
    }

    // Telling the servers

    @Override
    public void onConnected(Connection connection) {
        if (connection.hello().handlesLogins()) {
            connection.send(new Push(Topics.ROLE_NODES, Payloads.toJson(snapshot(false))));
        }
    }

    /** Sends the nodes to the login servers; with {@code recheck}, they check everyone online right away. */
    public void publish(boolean recheck) {
        RoleNodes snapshot = snapshot(recheck);
        connections.push(connection -> connection.hello().handlesLogins(), Topics.ROLE_NODES, snapshot);
        lastPublished = snapshot(false);
    }

    /**
     * Has the login servers report everyone online again as soon as the current change is saved. On their own they
     * repeat an unchanged result only once an hour, and what they said about a Manager until now did not count.
     */
    public void recheck() {
        if (settings.nodes()) {
            AfterCommit.run(() -> publish(true));
        }
    }

    /** Roles and staff change in many places; whatever changed reaches the servers within a minute. */
    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    void publishChanges() {
        RoleNodes snapshot = snapshot(false);
        if (!snapshot.equals(lastPublished)) {
            connections.push(connection -> connection.hello().handlesLogins(), Topics.ROLE_NODES, snapshot);
            lastPublished = snapshot;
        }
    }

    RoleNodes snapshot(boolean recheck) {
        boolean active = settings.nodes();
        List<RoleNodes.RoleNode> nodes = roles.all().stream()
                .filter(role -> !role.owner())
                .flatMap(role -> roles.node(role.id()).map(node -> new RoleNodes.RoleNode(role.id(),
                        RoleNodes.PREFIX + node, role.rank())).stream())
                .toList();
        return new RoleNodes(active, RoleNodes.PREFIX + PROBE, nodes, active ? nodeStaff() : List.of(), recheck);
    }

    private static final String REQUESTS = """
            SELECT q.player_uuid, p.name, q.role_id, r.name AS role_name, q.status, q.server, q.requested_at
            FROM staff_role_requests q JOIN players p ON p.uuid = q.player_uuid JOIN staff_roles r ON r.id = q.role_id
            """;

    private static Request mapRequest(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new Request(rs.getObject("player_uuid", UUID.class), rs.getString("name"), rs.getLong("role_id"),
                rs.getString("role_name"), rs.getString("status"), rs.getString("server"),
                Sql.instant(rs, "requested_at"));
    }
}
