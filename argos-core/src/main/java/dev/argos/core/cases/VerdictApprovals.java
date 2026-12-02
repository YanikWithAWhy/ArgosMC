package dev.argos.core.cases;

import dev.argos.core.support.Sql;
import java.sql.Array;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Verdicts that would ban permanently and wait for a second person, because their decider's role asks for that. */
@Repository
public class VerdictApprovals {

    /**
     * @param minRank the decider's rank when they asked; approvers need at least this rank
     * @param atOnce once approved, the verdict skips the ban wave its reasons would wait for
     * @param tellReporters once carried out, the players who reported this hear that it led to action
     */
    public record Pending(long caseId, UUID requestedBy, String requestedByName, Instant requestedAt, int minRank,
            List<String> reasons, boolean ipBan, String justification, boolean atOnce, boolean tellReporters) {
    }

    private final JdbcClient jdbc;

    VerdictApprovals(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Pending> find(long caseId) {
        return jdbc.sql("""
                SELECT v.case_id, v.requested_by, p.name, v.requested_at, v.min_rank, v.reasons, v.ip_ban, v.justification,
                       v.at_once, v.tell_reporters
                FROM verdict_approvals v JOIN players p ON p.uuid = v.requested_by
                WHERE v.case_id = ?
                """)
                .param(caseId)
                .query((rs, row) -> new Pending(rs.getLong("case_id"), rs.getObject("requested_by", UUID.class),
                        rs.getString("name"), Sql.instant(rs, "requested_at"), rs.getInt("min_rank"),
                        strings(rs.getArray("reasons")), rs.getBoolean("ip_ban"), rs.getString("justification"),
                        rs.getBoolean("at_once"), rs.getBoolean("tell_reporters")))
                .optional();
    }

    void insert(long caseId, UUID requestedBy, int minRank, List<String> reasons, boolean ipBan, String justification,
            boolean atOnce, boolean tellReporters) {
        jdbc.sql("""
                INSERT INTO verdict_approvals (case_id, requested_by, min_rank, reasons, ip_ban, justification, at_once,
                                               tell_reporters)
                VALUES (?, ?, ?, ?::text[], ?, ?, ?, ?)
                """)
                .params(caseId, requestedBy, minRank, array(reasons), ipBan, justification, atOnce, tellReporters)
                .update();
    }

    /** @return whether a verdict was waiting */
    boolean delete(long caseId) {
        return jdbc.sql("DELETE FROM verdict_approvals WHERE case_id = ?").param(caseId).update() > 0;
    }

    private static List<String> strings(Array array) throws SQLException {
        return array == null ? List.of() : Arrays.asList((String[]) array.getArray());
    }

    private static String array(List<String> values) {
        return values.stream().map(value -> "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
                .collect(Collectors.joining(",", "{", "}"));
    }
}
