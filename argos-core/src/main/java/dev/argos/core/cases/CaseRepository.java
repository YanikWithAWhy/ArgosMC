package dev.argos.core.cases;

import dev.argos.core.support.Sql;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Cases bundle everything open against a player: reports, flags, a security ban. One open case per player. */
@Repository
public class CaseRepository {

    private static final String COLUMNS = """
            id, target_uuid, status, origin, assignee_uuid, risk, urgency, score_breakdown, resolution, justification,
            opened_at, decided_at, decided_by
            """;

    private final JdbcClient jdbc;

    public CaseRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record StoredCase(long id, UUID target, CaseStatus status, CaseOrigin origin, UUID assignee, int risk,
            int urgency, String breakdown, Resolution resolution, String justification, Instant openedAt,
            Instant decidedAt, UUID decidedBy) {

        public boolean open() {
            return status != CaseStatus.CLOSED;
        }
    }

    public record OpenCase(long id, UUID target, Instant openedAt) {
    }

    public Optional<Long> openCaseOf(UUID target) {
        return jdbc.sql("SELECT id FROM cases WHERE target_uuid = ? AND status <> 'CLOSED'")
                .param(target)
                .query(Long.class)
                .optional();
    }

    /** The player's open case; creates one if there is none. A player never has two open cases. */
    public long openOrCreate(UUID target) {
        return openOrCreate(target, CaseOrigin.REPORT);
    }

    /** @param origin recorded only if a new case is opened */
    public long openOrCreate(UUID target, CaseOrigin origin) {
        return open(target, origin, null).id();
    }

    /** @param created whether the case was opened just now rather than found */
    public record Opening(long id, boolean created) {
    }

    /**
     * The player's open case, opening one if there is none; a new case starts its history.
     *
     * @param actor who opened it, {@code null} for Argos itself or a player's report
     */
    public Opening open(UUID target, CaseOrigin origin, UUID actor) {
        Optional<Long> created = jdbc.sql("""
                INSERT INTO cases (target_uuid, origin) VALUES (?, ?)
                ON CONFLICT (target_uuid) WHERE status <> 'CLOSED' DO NOTHING
                RETURNING id
                """)
                .params(target, origin.name())
                .query(Long.class)
                .optional();
        if (created.isEmpty()) {
            return new Opening(openCaseOf(target).orElseThrow(), false);
        }
        jdbc.sql("INSERT INTO case_events (case_id, actor_uuid, kind, details) VALUES (?, ?, 'opened', ?::jsonb)")
                .params(created.get(), actor, "{\"origin\":\"" + origin.name() + "\"}")
                .update();
        return new Opening(created.get(), true);
    }

    public Optional<StoredCase> find(long id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM cases WHERE id = ?").param(id).query(this::map).optional();
    }

    /** Locks the row until the transaction ends, so two verdicts on one case cannot cross. */
    public Optional<StoredCase> lock(long id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM cases WHERE id = ? FOR UPDATE").param(id).query(this::map).optional();
    }

    public List<OpenCase> openCases() {
        return jdbc.sql("SELECT id, target_uuid, opened_at FROM cases WHERE status <> 'CLOSED'")
                .query((rs, row) -> new OpenCase(rs.getLong("id"), rs.getObject("target_uuid", UUID.class),
                        Sql.instant(rs, "opened_at")))
                .list();
    }

    /** @return whether the case was not announced as critical yet; it counts as announced from now on */
    public boolean markCritical(long id) {
        return jdbc.sql("""
                UPDATE cases SET critical_notified_at = now()
                WHERE id = ? AND critical_notified_at IS NULL AND status <> 'CLOSED'
                """)
                .param(id)
                .update() > 0;
    }

    public void score(long id, int risk, int urgency, String breakdown) {
        jdbc.sql("""
                UPDATE cases SET risk = ?, urgency = ?, score_breakdown = ?::jsonb, scored_at = now()
                WHERE id = ? AND status <> 'CLOSED'
                """)
                .params(risk, urgency, breakdown, id)
                .update();
    }

    /** Someone working on a new case puts it in progress. */
    void assign(long id, UUID assignee) {
        jdbc.sql("""
                UPDATE cases SET assignee_uuid = ?,
                    status = CASE WHEN status = 'NEW' AND ?::uuid IS NOT NULL THEN 'IN_PROGRESS' ELSE status END
                WHERE id = ?
                """)
                .params(assignee, assignee, id)
                .update();
    }

    void status(long id, CaseStatus status) {
        jdbc.sql("UPDATE cases SET status = ?, waiting_for = NULL, waiting_until = NULL WHERE id = ?")
                .params(status.name(), id)
                .update();
    }

    /** The verdict waits for approval: nobody has the case until an approver takes it. */
    void awaitApproval(long id) {
        jdbc.sql("""
                UPDATE cases SET status = 'APPROVAL', assignee_uuid = NULL, waiting_for = NULL, waiting_until = NULL
                WHERE id = ?
                """)
                .param(id)
                .update();
    }

    /** The case goes back to someone for a new verdict, or to nobody. */
    void backTo(long id, UUID assignee) {
        jdbc.sql("""
                UPDATE cases SET assignee_uuid = ?, status = CASE WHEN ?::uuid IS NULL THEN 'NEW' ELSE 'IN_PROGRESS' END,
                    waiting_for = NULL, waiting_until = NULL
                WHERE id = ?
                """)
                .params(assignee, assignee, id)
                .update();
    }

    void waiting(long id, String waitingFor, Instant until) {
        jdbc.sql("UPDATE cases SET status = 'WAITING', waiting_for = ?, waiting_until = ? WHERE id = ?")
                .params(waitingFor, Sql.utc(until), id)
                .update();
    }

    /** Puts cases whose waiting time is over back in progress. @return their ids */
    List<Long> resumeExpiredWaits() {
        return jdbc.sql("""
                UPDATE cases SET status = 'IN_PROGRESS', waiting_for = NULL, waiting_until = NULL
                WHERE status = 'WAITING' AND waiting_until <= now()
                RETURNING id
                """)
                .query(Long.class)
                .list();
    }

    void close(long id, Resolution resolution, String justification, UUID decidedBy, Instant decidedAt) {
        jdbc.sql("""
                UPDATE cases SET status = 'CLOSED', resolution = ?, justification = ?, decided_by = ?, decided_at = ?,
                    waiting_for = NULL, waiting_until = NULL
                WHERE id = ?
                """)
                .params(resolution.name(), justification, decidedBy, Sql.utc(decidedAt), id)
                .update();
    }

    void reopen(long id) {
        jdbc.sql("""
                UPDATE cases SET status = 'IN_PROGRESS', resolution = NULL, justification = NULL, decided_by = NULL,
                    decided_at = NULL
                WHERE id = ?
                """)
                .param(id)
                .update();
    }

    /** Moves everything of a case into another one and deletes it. */
    void mergeInto(long from, long into) {
        for (String table : List.of("reports", "punishments", "notes", "case_evidence")) {
            jdbc.sql("UPDATE " + table + " SET case_id = ? WHERE case_id = ?").params(into, from).update();
        }
        jdbc.sql("UPDATE case_events SET case_id = ? WHERE case_id = ?").params(into, from).update();
        jdbc.sql("UPDATE punishments SET lifted_by_case = ? WHERE lifted_by_case = ?").params(into, from).update();
        jdbc.sql("DELETE FROM cases WHERE id = ?").param(from).update();
    }

    private StoredCase map(ResultSet rs, int row) throws SQLException {
        String resolution = rs.getString("resolution");
        return new StoredCase(
                rs.getLong("id"),
                rs.getObject("target_uuid", UUID.class),
                CaseStatus.valueOf(rs.getString("status")),
                CaseOrigin.valueOf(rs.getString("origin")),
                rs.getObject("assignee_uuid", UUID.class),
                rs.getInt("risk"),
                rs.getInt("urgency"),
                rs.getString("score_breakdown"),
                resolution == null ? null : Resolution.valueOf(resolution),
                rs.getString("justification"),
                Sql.instant(rs, "opened_at"),
                Sql.instant(rs, "decided_at"),
                rs.getObject("decided_by", UUID.class));
    }
}
