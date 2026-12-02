package dev.argos.core.cases;

import com.google.gson.JsonObject;
import dev.argos.core.support.Sql;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The history of a case, shown in the Console. */
@Repository
public class CaseEvents {

    public static final String OPENED = "opened";
    public static final String ASSIGNED = "assigned";
    public static final String STATUS = "status";
    public static final String VERDICT = "verdict";
    public static final String REOPENED = "reopened";
    public static final String MERGED = "merged";
    /** A verdict that bans permanently waits for a second person. */
    public static final String APPROVAL_REQUESTED = "approval_requested";
    public static final String APPROVED = "approved";
    public static final String APPROVAL_DECLINED = "approval_declined";
    public static final String APPROVAL_WITHDRAWN = "approval_withdrawn";
    /** A verdict waits for the next ban wave. */
    public static final String WAVE_QUEUED = "wave_queued";
    /** A waiting verdict was carried out, by the wave or earlier by someone allowed to punish at once. */
    public static final String WAVE_ISSUED = "wave_issued";
    /** Its decider took a waiting verdict back, or it went with the case changing hands. */
    public static final String WAVE_WITHDRAWN = "wave_withdrawn";
    /** Someone who manages ban waves dropped a waiting verdict; the case can be decided again. */
    public static final String WAVE_DROPPED = "wave_dropped";

    private final JdbcClient jdbc;

    public CaseEvents(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @param actorName {@code null} for something Argos did itself */
    public record CaseEvent(long id, Instant occurredAt, UUID actor, String actorName, String kind, String details) {
    }

    public void add(long caseId, UUID actor, String kind, JsonObject details) {
        jdbc.sql("INSERT INTO case_events (case_id, actor_uuid, kind, details) VALUES (?, ?, ?, ?::jsonb)")
                .params(caseId, actor, kind, details == null ? null : details.toString())
                .update();
    }

    public List<CaseEvent> of(long caseId) {
        return jdbc.sql("""
                SELECT e.id, e.occurred_at, e.actor_uuid, p.name AS actor_name, e.kind, e.details
                FROM case_events e LEFT JOIN players p ON p.uuid = e.actor_uuid
                WHERE e.case_id = ? ORDER BY e.occurred_at, e.id
                """)
                .param(caseId)
                .query((rs, row) -> new CaseEvent(rs.getLong("id"), Sql.instant(rs, "occurred_at"),
                        rs.getObject("actor_uuid", UUID.class), rs.getString("actor_name"), rs.getString("kind"),
                        rs.getString("details")))
                .list();
    }
}
