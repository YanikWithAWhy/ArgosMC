package dev.argos.core.console.api;

import dev.argos.core.console.auth.ConsoleAccounts;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.support.Sql;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.RoleRepository;
import dev.argos.core.staff.RoleSync;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Staff, audit log and dashboard numbers. */
@Repository
class AdminQueries {

    static final int AUDIT_PAGE = 100;

    private final JdbcClient jdbc;
    private final OnlinePlayers online;
    private final RoleSync roleSync;

    AdminQueries(JdbcClient jdbc, OnlinePlayers online, RoleSync roleSync) {
        this.jdbc = jdbc;
        this.online = online;
        this.roleSync = roleSync;
    }

    /**
     * Everyone with a role, a Console account or a role from nodes waiting for a Manager; what waits for a Manager
     * first, then by rank.
     */
    List<Views.StaffRow> staff() {
        Instant now = Instant.now();
        return jdbc.sql("""
                SELECT p.uuid, p.name, r.id AS role_id, r.name AS role_name, r.rank, r.owner, s.confirmed_at,
                       a.status AS account_status, a.status_reason, a.created_at, a.approved_at, a.last_login_at,
                       q.role_id AS request_role_id, qr.name AS request_role, q.status AS request_status,
                       q.server AS request_server, q.requested_at
                FROM (SELECT uuid FROM staff UNION SELECT staff_uuid FROM console_accounts
                      UNION SELECT player_uuid FROM staff_role_requests) ids
                JOIN players p ON p.uuid = ids.uuid
                LEFT JOIN staff s ON s.uuid = p.uuid
                LEFT JOIN staff_roles r ON r.id = s.role_id AND s.status = 'ACTIVE'
                LEFT JOIN console_accounts a ON a.staff_uuid = p.uuid
                LEFT JOIN staff_role_requests q ON q.player_uuid = p.uuid
                LEFT JOIN staff_roles qr ON qr.id = q.role_id
                WHERE r.id IS NOT NULL OR a.staff_uuid IS NOT NULL OR q.player_uuid IS NOT NULL
                ORDER BY q.status = 'PENDING' DESC NULLS LAST, a.status = 'PENDING' DESC NULLS LAST,
                         r.owner DESC NULLS LAST, r.rank DESC NULLS LAST, lower(p.name)
                """)
                .query((rs, row) -> {
                    UUID id = rs.getObject("uuid", UUID.class);
                    String status = rs.getString("account_status");
                    Views.Account account = status == null ? null : new Views.Account(
                            ConsoleAccounts.Status.valueOf(status), rs.getString("status_reason"),
                            Sql.instant(rs, "created_at"), Sql.instant(rs, "approved_at"),
                            Sql.instant(rs, "last_login_at"));
                    Views.RoleRef role = rs.getObject("role_id") == null ? null : new Views.RoleRef(
                            rs.getLong("role_id"), rs.getString("role_name"), rs.getInt("rank"),
                            rs.getBoolean("owner"));
                    Views.RoleRequestView request = rs.getObject("request_role_id") == null ? null
                            : new Views.RoleRequestView(rs.getLong("request_role_id"), rs.getString("request_role"),
                                    rs.getString("request_status"), rs.getString("request_server"),
                                    Sql.instant(rs, "requested_at"));
                    boolean confirmed = role == null || roleSync.confirmed(role.owner(),
                            Sql.instant(rs, "confirmed_at"), now);
                    return new Views.StaffRow(id, rs.getString("name"), role, account, online.isOnline(id), request,
                            confirmed);
                })
                .list();
    }

    /** Active staff whose role passes the filter, most senior first, with how many open cases they have. */
    List<Views.Assignee> assignees(Predicate<Role> filter) {
        return jdbc.sql("""
                SELECT s.uuid, p.name, r.id, r.name AS role_name, r.rank, r.permissions, r.owner,
                       (SELECT count(*) FROM cases c WHERE c.assignee_uuid = s.uuid AND c.status <> 'CLOSED') AS open_cases
                FROM staff s
                JOIN players p ON p.uuid = s.uuid
                JOIN staff_roles r ON r.id = s.role_id
                WHERE s.status = 'ACTIVE'
                ORDER BY r.owner DESC, r.rank DESC, lower(p.name)
                """)
                .query((rs, row) -> {
                    Role role = new Role(rs.getLong("id"), rs.getString("role_name"), rs.getInt("rank"),
                            RoleRepository.permissionsOf(rs.getArray("permissions")), rs.getBoolean("owner"));
                    UUID id = rs.getObject("uuid", UUID.class);
                    return filter.test(role) ? new Views.Assignee(id, rs.getString("name"), role.name(),
                            online.isOnline(id), rs.getInt("open_cases")) : null;
                })
                .list()
                .stream()
                .filter(Objects::nonNull)
                .toList();
    }

    int pendingAccounts() {
        return jdbc.sql("SELECT count(*) FROM console_accounts WHERE status = 'PENDING'").query(Integer.class).single();
    }

    /** Newest first; {@code before} is the id of the last entry of the previous page. */
    Views.AuditPage audit(UUID actor, String action, UUID target, Long before) {
        List<String> where = new ArrayList<>();
        List<Object> params = new ArrayList<>();
        if (actor != null) {
            where.add("l.actor_uuid = ?");
            params.add(actor);
        }
        if (target != null) {
            where.add("l.target_uuid = ?");
            params.add(target);
        }
        if (action != null && !action.isBlank()) {
            where.add("l.action = ?");
            params.add(action.strip());
        }
        if (before != null) {
            where.add("l.id < ?");
            params.add(before);
        }
        params.add(AUDIT_PAGE);
        List<Views.AuditEntry> entries = jdbc.sql("""
                SELECT l.id, l.occurred_at, l.actor_uuid, a.name AS actor_name, l.action, l.target_uuid,
                       t.name AS target_name, l.details
                FROM audit_log l
                LEFT JOIN players a ON a.uuid = l.actor_uuid
                LEFT JOIN players t ON t.uuid = l.target_uuid
                """ + (where.isEmpty() ? "" : " WHERE " + String.join(" AND ", where)) + " ORDER BY l.id DESC LIMIT ?")
                .params(params)
                .query((rs, row) -> {
                    UUID actorId = rs.getObject("actor_uuid", UUID.class);
                    UUID targetId = rs.getObject("target_uuid", UUID.class);
                    return new Views.AuditEntry(rs.getLong("id"), Sql.instant(rs, "occurred_at"),
                            actorId == null ? null : new Views.PlayerRef(actorId, rs.getString("actor_name")),
                            rs.getString("action"),
                            targetId == null ? null : new Views.PlayerRef(targetId, rs.getString("target_name")),
                            rs.getString("details"));
                })
                .list();
        Long next = entries.size() == AUDIT_PAGE ? entries.getLast().id() : null;
        return new Views.AuditPage(entries, next);
    }

    List<String> auditActions() {
        return jdbc.sql("SELECT DISTINCT action FROM audit_log ORDER BY action").query(String.class).list();
    }

    record Counts(int openCases, int unassigned, int mine, int securityBans, int reportsToday) {
    }

    Counts counts(UUID me) {
        return jdbc.sql("""
                SELECT (SELECT count(*) FROM cases WHERE status <> 'CLOSED') AS open_cases,
                       (SELECT count(*) FROM cases WHERE status <> 'CLOSED' AND assignee_uuid IS NULL) AS unassigned,
                       (SELECT count(*) FROM cases WHERE status <> 'CLOSED' AND assignee_uuid = ?) AS mine,
                       (SELECT count(*) FROM punishments WHERE type = 'SECURITY_BAN' AND revoked_at IS NULL
                                                           AND ends_at IS NULL) AS security_bans,
                       (SELECT count(*) FROM reports WHERE created_at > now() - interval '24 hours') AS reports_today
                """)
                .param(me)
                .query((rs, row) -> new Counts(rs.getInt("open_cases"), rs.getInt("unassigned"), rs.getInt("mine"),
                        rs.getInt("security_bans"), rs.getInt("reports_today")))
                .single();
    }

    /** Open cases per score bucket. */
    List<Integer> openScores() {
        return jdbc.sql("SELECT score FROM cases WHERE status <> 'CLOSED'").query(Integer.class).list();
    }
}
