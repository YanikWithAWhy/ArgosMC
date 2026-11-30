package dev.argos.core.reports;

import com.google.gson.JsonObject;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReportRepository {

    private final JdbcClient jdbc;

    public ReportRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    long insert(UUID reporter, UUID target, long serverId, String category, String comment, JsonObject evidence,
            long caseId) {
        return jdbc.sql("""
                INSERT INTO reports (reporter_uuid, target_uuid, server_id, category, comment, evidence, case_id)
                VALUES (?, ?, ?, ?, ?, ?::jsonb, ?)
                RETURNING id
                """)
                .params(reporter, target, serverId, category, comment, evidence == null ? null : evidence.toString(),
                        caseId)
                .query(Long.class)
                .single();
    }

    /** Everyone who reported the player in this case, each once, in the order they first did. */
    public List<UUID> reportersOf(long caseId) {
        return jdbc.sql("""
                SELECT reporter_uuid FROM reports WHERE case_id = ?
                GROUP BY reporter_uuid ORDER BY min(created_at)
                """)
                .param(caseId)
                .query(UUID.class)
                .list();
    }

    boolean reportedRecently(UUID reporter, UUID target, Duration within) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM reports
                               WHERE reporter_uuid = ? AND target_uuid = ? AND created_at > now() - ?::interval)
                """)
                .params(reporter, target, within.toSeconds() + " seconds")
                .query(Boolean.class)
                .single();
    }

    public int countAgainst(UUID target) {
        return jdbc.sql("SELECT count(*) FROM reports WHERE target_uuid = ?").param(target).query(Integer.class).single();
    }
}
