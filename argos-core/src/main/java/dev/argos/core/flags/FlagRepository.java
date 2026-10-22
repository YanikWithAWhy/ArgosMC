package dev.argos.core.flags;

import com.google.gson.JsonObject;
import dev.argos.core.support.Sql;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Anticheat flags, one row per cluster of flags the Agent folded together. */
@Repository
public class FlagRepository {

    private final JdbcClient jdbc;

    public FlagRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** A stored cluster. {@code ping} is {@code null} when the anticheat did not know it. */
    public record FlagCluster(UUID id, Instant occurredAt, String server, String source, String check, int severity,
            double confidence, int count, double violations, Integer ping, String verbose, boolean experimental) {
    }

    /** Clusters of one check, added up. */
    public record CheckSummary(String source, String check, int clusters, int flags, double maxViolations,
            Instant lastAt) {
    }

    /** The same event id is stored once, so a resent batch does no harm. */
    void insert(UUID id, Instant occurredAt, UUID player, long serverId, String source, String check, int severity,
            double confidence, int count, JsonObject context) {
        jdbc.sql("""
                INSERT INTO flags (id, occurred_at, player_uuid, server_id, source, check_name, severity, confidence,
                                   flag_count, context)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
                ON CONFLICT DO NOTHING
                """)
                .params(id, Sql.utc(occurredAt), player, serverId, source, check, severity, confidence, count,
                        context.toString())
                .update();
    }

    public List<FlagCluster> since(UUID player, Instant since) {
        return jdbc.sql(SELECT + " WHERE f.player_uuid = ? AND f.occurred_at > ? ORDER BY f.occurred_at DESC")
                .params(player, Sql.utc(since))
                .query(FlagRepository::map)
                .list();
    }

    /** Newest first, older than {@code before}. */
    public List<FlagCluster> page(UUID player, Instant before, int limit) {
        return jdbc.sql(SELECT + " WHERE f.player_uuid = ? AND f.occurred_at < ? ORDER BY f.occurred_at DESC LIMIT ?")
                .params(player, Sql.utc(before), limit)
                .query(FlagRepository::map)
                .list();
    }

    public List<CheckSummary> summary(UUID player, Instant since) {
        return summary(player, since, null);
    }

    /** @param until {@code null} for up to now */
    public List<CheckSummary> summary(UUID player, Instant since, Instant until) {
        return jdbc.sql("""
                SELECT source, check_name, count(*) AS clusters, sum(flag_count) AS flags,
                       max(COALESCE((context->>'violations')::double precision, 0)) AS max_violations,
                       max(occurred_at) AS last_at
                FROM flags WHERE player_uuid = ? AND occurred_at > ? AND occurred_at <= COALESCE(?, now())
                GROUP BY source, check_name
                ORDER BY sum(flag_count * severity * confidence) DESC
                """)
                .params(player, Sql.utc(since), Sql.utc(until))
                .query((rs, row) -> new CheckSummary(rs.getString("source"), rs.getString("check_name"),
                        rs.getInt("clusters"), rs.getInt("flags"), rs.getDouble("max_violations"),
                        Sql.instant(rs, "last_at")))
                .list();
    }

    public boolean flaggedSince(UUID player, Instant since) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM flags WHERE player_uuid = ? AND occurred_at > ?)")
                .params(player, Sql.utc(since))
                .query(Boolean.class)
                .single();
    }

    public int countSince(Instant since) {
        return jdbc.sql("SELECT COALESCE(sum(flag_count), 0) FROM flags WHERE occurred_at > ?")
                .param(Sql.utc(since))
                .query(Integer.class)
                .single();
    }

    private static final String SELECT = """
            SELECT f.id, f.occurred_at, s.name AS server, f.source, f.check_name, f.severity, f.confidence,
                   f.flag_count, (f.context->>'violations')::double precision AS violations,
                   (f.context->>'ping')::integer AS ping, f.context->>'verbose' AS verbose,
                   COALESCE((f.context->>'experimental')::boolean, false) AS experimental
            FROM flags f JOIN servers s ON s.id = f.server_id
            """;

    private static FlagCluster map(ResultSet rs, int row) throws SQLException {
        return new FlagCluster(rs.getObject("id", UUID.class), Sql.instant(rs, "occurred_at"), rs.getString("server"),
                rs.getString("source"), rs.getString("check_name"), rs.getInt("severity"), rs.getDouble("confidence"),
                rs.getInt("flag_count"), rs.getDouble("violations"), Sql.integer(rs, "ping"), rs.getString("verbose"),
                rs.getBoolean("experimental"));
    }
}
