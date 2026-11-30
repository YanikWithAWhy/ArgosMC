package dev.argos.core.cases;

import dev.argos.core.support.Sql;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Justified verdicts waiting for the next ban wave, and which reasons make a verdict wait. */
@Repository
public class WaveVerdicts {

    /** @param failure why the last wave could not carry it out, or {@code null} */
    public record Queued(long caseId, UUID target, String targetName, UUID decidedBy, String decidedByName,
            Instant decidedAt, List<String> reasons, boolean ipBan, String justification, String failure,
            boolean tellReporters) {
    }

    private static final String SELECT = """
            SELECT w.case_id, c.target_uuid, t.name AS target_name, w.decided_by, d.name AS decided_by_name,
                   w.decided_at, w.reasons, w.ip_ban, w.justification, w.failure, w.tell_reporters
            FROM wave_verdicts w
            JOIN cases c ON c.id = w.case_id
            JOIN players t ON t.uuid = c.target_uuid
            JOIN players d ON d.uuid = w.decided_by
            """;

    private final JdbcClient jdbc;

    WaveVerdicts(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Whether a justified verdict with these reasons waits for the wave: one of them is marked for it. */
    public boolean waits(List<String> codes) {
        if (codes.isEmpty()) {
            return false;
        }
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM punishment_reasons
                               WHERE lower(code) = ANY (SELECT lower(c) FROM unnest(?::text[]) c) AND active AND ban_wave)
                """)
                .param(array(codes))
                .query(Boolean.class)
                .single();
    }

    public Optional<Queued> find(long caseId) {
        return jdbc.sql(SELECT + " WHERE w.case_id = ?").param(caseId).query(WaveVerdicts::map).optional();
    }

    /** Everything waiting, the oldest first: the order a wave carries them out in. */
    public List<Queued> all() {
        return jdbc.sql(SELECT + " ORDER BY w.decided_at, w.case_id").query(WaveVerdicts::map).list();
    }

    public int count() {
        return jdbc.sql("SELECT count(*) FROM wave_verdicts").query(Integer.class).single();
    }

    void insert(long caseId, UUID decidedBy, List<String> reasons, boolean ipBan, String justification,
            boolean tellReporters) {
        jdbc.sql("""
                INSERT INTO wave_verdicts (case_id, decided_by, reasons, ip_ban, justification, tell_reporters)
                VALUES (?, ?, ?::text[], ?, ?, ?)
                """)
                .params(caseId, decidedBy, array(reasons), ipBan, justification, tellReporters)
                .update();
    }

    /** @return whether a verdict was waiting */
    boolean delete(long caseId) {
        return jdbc.sql("DELETE FROM wave_verdicts WHERE case_id = ?").param(caseId).update() > 0;
    }

    void fail(long caseId, String failure) {
        jdbc.sql("UPDATE wave_verdicts SET failure = ? WHERE case_id = ?").params(failure, caseId).update();
    }

    private static Queued map(ResultSet rs, int row) throws SQLException {
        Array reasons = rs.getArray("reasons");
        return new Queued(rs.getLong("case_id"), rs.getObject("target_uuid", UUID.class), rs.getString("target_name"),
                rs.getObject("decided_by", UUID.class), rs.getString("decided_by_name"), Sql.instant(rs, "decided_at"),
                reasons == null ? List.of() : Arrays.asList((String[]) reasons.getArray()), rs.getBoolean("ip_ban"),
                rs.getString("justification"), rs.getString("failure"), rs.getBoolean("tell_reporters"));
    }

    private static String array(List<String> values) {
        return values.stream().map(value -> "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
                .collect(Collectors.joining(",", "{", "}"));
    }
}
