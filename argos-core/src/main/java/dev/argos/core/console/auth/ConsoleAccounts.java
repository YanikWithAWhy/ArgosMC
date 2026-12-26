package dev.argos.core.console.auth;

import dev.argos.core.support.Sql;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.RoleRepository;
import dev.argos.core.staff.RoleRules;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Console accounts. Each belongs to a staff member and only works while they have a staff role. */
@Repository
public class ConsoleAccounts {

    public enum Status {
        /** Set up, waiting for a Manager. */
        PENDING,
        ACTIVE,
        LOCKED
    }

    /** @param role {@code null} once the staff role was taken away */
    public record Account(UUID id, String name, Role role, Status status, String statusReason,
            String passwordHash, String totpSecret, long totpLastStep, Instant createdAt, Instant approvedAt,
            Instant lastLoginAt) {
    }

    private static final String SELECT = """
            SELECT a.staff_uuid, p.name, s.status AS role_status, r.id AS role_id, r.name AS role_name, r.rank,
                   r.permissions, r.owner, r.second_approval, r.rules::text AS rules, a.status, a.status_reason,
                   a.password_hash, a.totp_secret, a.totp_last_step, a.created_at, a.approved_at, a.last_login_at
            FROM console_accounts a
            JOIN staff s ON s.uuid = a.staff_uuid
            LEFT JOIN staff_roles r ON r.id = s.role_id
            JOIN players p ON p.uuid = a.staff_uuid
            """;

    private final JdbcClient jdbc;

    public ConsoleAccounts(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Account> find(UUID id) {
        return jdbc.sql(SELECT + " WHERE a.staff_uuid = ?").param(id).query(this::map).optional();
    }

    /** By Minecraft name, case-insensitive. */
    public Optional<Account> findByName(String name) {
        return jdbc.sql(SELECT + " WHERE lower(p.name) = lower(?) ORDER BY p.last_seen DESC LIMIT 1")
                .param(name)
                .query(this::map)
                .optional();
    }

    public boolean exists(UUID id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM console_accounts WHERE staff_uuid = ?)")
                .param(id)
                .query(Boolean.class)
                .single();
    }

    /** Whether anyone has an account, in whatever state. */
    public boolean any() {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM console_accounts)").query(Boolean.class).single();
    }

    /** Whether someone with the owner role (Manager) can already approve others. */
    public boolean anyActiveOwner() {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM console_accounts a JOIN staff s ON s.uuid = a.staff_uuid
                               JOIN staff_roles r ON r.id = s.role_id
                               WHERE a.status = 'ACTIVE' AND s.status = 'ACTIVE' AND r.owner)
                """)
                .query(Boolean.class)
                .single();
    }

    void create(UUID id, String passwordHash, String encryptedSecret, long totpStep, Status status, UUID approvedBy) {
        jdbc.sql("""
                INSERT INTO console_accounts (staff_uuid, password_hash, totp_secret, totp_last_step, status,
                                              approved_by, approved_at)
                VALUES (?, ?, ?, ?, ?, ?, CASE WHEN ? = 'ACTIVE' THEN now() END)
                """)
                .params(id, passwordHash, encryptedSecret, totpStep, status.name(), approvedBy, status.name())
                .update();
    }

    void approve(UUID id, UUID approvedBy) {
        jdbc.sql("""
                UPDATE console_accounts SET status = 'ACTIVE', status_reason = NULL, approved_by = ?, approved_at = now()
                WHERE staff_uuid = ?
                """)
                .params(approvedBy, id)
                .update();
    }

    /** @return whether the account was not locked yet */
    boolean lock(UUID id, String reason) {
        return jdbc.sql("UPDATE console_accounts SET status = 'LOCKED', status_reason = ? WHERE staff_uuid = ? AND status <> 'LOCKED'")
                .params(reason, id)
                .update() > 0;
    }

    void delete(UUID id) {
        jdbc.sql("DELETE FROM staff_backup_codes WHERE staff_uuid = ?").param(id).update();
        jdbc.sql("DELETE FROM console_accounts WHERE staff_uuid = ?").param(id).update();
    }

    /**
     * Records the step of a TOTP code that was just used. Fails if this or a later code was used before, so a code
     * someone watched being typed cannot be used again.
     */
    boolean useTotpStep(UUID id, long step) {
        return jdbc.sql("UPDATE console_accounts SET totp_last_step = ? WHERE staff_uuid = ? AND totp_last_step < ?")
                .params(step, id, step)
                .update() > 0;
    }

    void setPassword(UUID id, String passwordHash) {
        jdbc.sql("UPDATE console_accounts SET password_hash = ?, password_changed_at = now() WHERE staff_uuid = ?")
                .params(passwordHash, id)
                .update();
    }

    void recordLogin(UUID id) {
        jdbc.sql("UPDATE console_accounts SET last_login_at = now() WHERE staff_uuid = ?").param(id).update();
    }

    private Account map(ResultSet rs, int row) throws SQLException {
        boolean hasRole = rs.getObject("role_id") != null && "ACTIVE".equals(rs.getString("role_status"));
        return new Account(
                rs.getObject("staff_uuid", UUID.class),
                rs.getString("name"),
                hasRole ? new Role(rs.getLong("role_id"), rs.getString("role_name"), rs.getInt("rank"),
                        RoleRepository.permissionsOf(rs.getArray("permissions")), rs.getBoolean("owner"),
                        rs.getBoolean("second_approval"), RoleRules.fromJson(rs.getString("rules"))) : null,
                Status.valueOf(rs.getString("status")),
                rs.getString("status_reason"),
                rs.getString("password_hash"),
                rs.getString("totp_secret"),
                rs.getLong("totp_last_step"),
                Sql.instant(rs, "created_at"),
                Sql.instant(rs, "approved_at"),
                Sql.instant(rs, "last_login_at"));
    }
}
