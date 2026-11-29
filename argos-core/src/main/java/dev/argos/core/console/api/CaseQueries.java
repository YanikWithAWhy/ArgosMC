package dev.argos.core.console.api;

import com.google.gson.Gson;
import dev.argos.core.cases.CaseOrigin;
import dev.argos.core.cases.CaseStatus;
import dev.argos.core.cases.Priority;
import dev.argos.core.cases.Resolution;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.support.Sql;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Read-only queries for the case pages. */
@Repository
class CaseQueries {

    static final int PAGE_SIZE = 25;
    private static final Gson GSON = new Gson();

    private static final String ROW = """
            SELECT c.id, c.target_uuid, p.name AS target_name, c.status, c.origin, c.score, c.risk, c.urgency,
                   c.assignee_uuid, a.name AS assignee_name, c.opened_at, c.decided_at, c.resolution, c.waiting_for,
                   c.waiting_until,
                   (SELECT count(*) FROM reports r WHERE r.case_id = c.id) AS reports,
                   (SELECT COALESCE(sum(f.flag_count), 0) FROM flags f
                    WHERE f.player_uuid = c.target_uuid AND f.occurred_at >= c.opened_at - interval '14 days'
                      AND f.occurred_at <= COALESCE(c.decided_at, now())) AS flags,
                   EXISTS (SELECT 1 FROM punishments sb
                           WHERE sb.target_uuid = c.target_uuid AND sb.type = 'SECURITY_BAN'
                             AND sb.revoked_at IS NULL AND sb.ends_at IS NULL) AS security_ban,
                   EXISTS (SELECT 1 FROM verdict_approvals va WHERE va.case_id = c.id) AS awaiting_approval,
                   EXISTS (SELECT 1 FROM wave_verdicts wv WHERE wv.case_id = c.id) AS awaiting_wave
            FROM cases c
            JOIN players p ON p.uuid = c.target_uuid
            LEFT JOIN players a ON a.uuid = c.assignee_uuid
            """;

    private final JdbcClient jdbc;
    private final OnlinePlayers online;

    CaseQueries(JdbcClient jdbc, OnlinePlayers online) {
        this.jdbc = jdbc;
        this.online = online;
    }

    enum View {
        OPEN,
        MINE,
        UNASSIGNED,
        CLOSED,
        ALL
    }

    Views.Page<Views.CaseRow> list(View view, UUID me, String query, Priority priority, int page) {
        List<String> where = new ArrayList<>();
        List<Object> params = new ArrayList<>();
        switch (view) {
            case OPEN -> where.add("c.status <> 'CLOSED'");
            case MINE -> {
                where.add("c.status <> 'CLOSED' AND c.assignee_uuid = ?");
                params.add(me);
            }
            case UNASSIGNED -> where.add("c.status <> 'CLOSED' AND c.assignee_uuid IS NULL");
            case CLOSED -> where.add("c.status = 'CLOSED'");
            case ALL -> {
                // Everything.
            }
        }
        if (query != null && !query.isBlank()) {
            String text = query.strip().replaceFirst("^#", "");
            if (text.chars().allMatch(Character::isDigit) && text.length() < 18) {
                where.add("(c.id = ? OR p.name ILIKE ? ESCAPE '\\')");
                params.add(Long.parseLong(text));
            } else {
                where.add("p.name ILIKE ? ESCAPE '\\'");
            }
            params.add(Sql.likePattern(text));
        }
        if (priority != null) {
            int[] range = switch (priority) {
                case P1 -> new int[] {80, Short.MAX_VALUE};
                case P2 -> new int[] {50, 79};
                case P3 -> new int[] {20, 49};
                case P4 -> new int[] {Short.MIN_VALUE, 19};
            };
            where.add("c.score BETWEEN ? AND ?");
            params.add(range[0]);
            params.add(range[1]);
        }
        String condition = where.isEmpty() ? "" : " WHERE " + String.join(" AND ", where);
        String order = view == View.CLOSED ? " ORDER BY c.decided_at DESC NULLS LAST, c.id DESC"
                : " ORDER BY (c.status = 'CLOSED'), c.score DESC, c.opened_at, c.id";
        int total = jdbc.sql("SELECT count(*) FROM cases c JOIN players p ON p.uuid = c.target_uuid" + condition)
                .params(params)
                .query(Integer.class)
                .single();
        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(PAGE_SIZE);
        pageParams.add(Math.max(0, page) * PAGE_SIZE);
        List<Views.CaseRow> rows = jdbc.sql(ROW + condition + order + " LIMIT ? OFFSET ?")
                .params(pageParams)
                .query(this::mapRow)
                .list();
        return new Views.Page<>(rows, total, Math.max(0, page), PAGE_SIZE);
    }

    Optional<Views.CaseRow> row(long id) {
        return jdbc.sql(ROW + " WHERE c.id = ?").param(id).query(this::mapRow).optional();
    }

    Optional<Views.CaseRow> openCaseOf(UUID player) {
        return jdbc.sql(ROW + " WHERE c.target_uuid = ? AND c.status <> 'CLOSED'").param(player).query(this::mapRow).optional();
    }

    /** For the search: case numbers and player names, open cases first. */
    List<Views.CaseRow> search(String query, int limit) {
        String text = query.strip().replaceFirst("^#", "");
        if (text.isEmpty()) {
            return List.of();
        }
        long id = text.chars().allMatch(Character::isDigit) && text.length() < 18 ? Long.parseLong(text) : -1;
        String prefix = Sql.prefixPattern(text);
        return jdbc.sql(ROW + """
                 WHERE c.id = ? OR p.name ILIKE ? ESCAPE '\\'
                 ORDER BY c.id = ? DESC, (c.status = 'CLOSED'), c.score DESC, c.opened_at DESC
                 LIMIT ?
                """)
                .params(id, prefix, id, limit)
                .query(this::mapRow)
                .list();
    }

    List<Views.CaseRow> top(int limit) {
        return jdbc.sql(ROW + " WHERE c.status <> 'CLOSED' ORDER BY c.score DESC, c.opened_at LIMIT ?")
                .param(limit)
                .query(this::mapRow)
                .list();
    }

    List<Views.CaseRow> ofPlayer(UUID player) {
        return jdbc.sql(ROW + " WHERE c.target_uuid = ? ORDER BY c.opened_at DESC LIMIT 50")
                .param(player)
                .query(this::mapRow)
                .list();
    }

    List<Views.Factor> factors(String breakdown) {
        if (breakdown == null || breakdown.isBlank()) {
            return List.of();
        }
        return Arrays.asList(GSON.fromJson(breakdown, Views.Factor[].class));
    }

    List<Views.Report> reports(long caseId) {
        return jdbc.sql(REPORT + " WHERE r.case_id = ? ORDER BY r.created_at").param(caseId).query(CaseQueries::report).list();
    }

    static final String REPORT = """
            SELECT r.id, r.reporter_uuid, rp.name AS reporter_name, r.target_uuid, tp.name AS target_name, r.category,
                   r.comment, s.name AS server, r.created_at, r.evidence, r.case_id
            FROM reports r
            JOIN players rp ON rp.uuid = r.reporter_uuid
            JOIN players tp ON tp.uuid = r.target_uuid
            LEFT JOIN servers s ON s.id = r.server_id
            """;

    static Views.Report report(ResultSet rs, int row) throws SQLException {
        return new Views.Report(rs.getLong("id"),
                new Views.PlayerRef(rs.getObject("reporter_uuid", UUID.class), rs.getString("reporter_name")),
                rs.getString("category"), rs.getString("comment"), rs.getString("server"),
                Sql.instant(rs, "created_at"), rs.getString("evidence"), rs.getObject("case_id", Long.class),
                new Views.PlayerRef(rs.getObject("target_uuid", UUID.class), rs.getString("target_name")));
    }

    List<Views.Note> notes(UUID player) {
        return jdbc.sql("""
                SELECT n.id, n.author_uuid, a.name AS author_name, n.body, n.case_id, n.moment, n.created_at
                FROM notes n JOIN players a ON a.uuid = n.author_uuid
                WHERE n.player_uuid = ? ORDER BY n.created_at DESC LIMIT 100
                """)
                .param(player)
                .query((rs, row) -> new Views.Note(rs.getLong("id"),
                        new Views.PlayerRef(rs.getObject("author_uuid", UUID.class), rs.getString("author_name")),
                        rs.getString("body"), rs.getObject("case_id", Long.class), Sql.instant(rs, "moment"),
                        Sql.instant(rs, "created_at")))
                .list();
    }

    private Views.CaseRow mapRow(ResultSet rs, int row) throws SQLException {
        UUID target = rs.getObject("target_uuid", UUID.class);
        UUID assignee = rs.getObject("assignee_uuid", UUID.class);
        String resolution = rs.getString("resolution");
        int score = rs.getInt("score");
        return new Views.CaseRow(
                rs.getLong("id"),
                new Views.PlayerRef(target, rs.getString("target_name")),
                CaseStatus.valueOf(rs.getString("status")),
                CaseOrigin.valueOf(rs.getString("origin")),
                Priority.of(score),
                score,
                rs.getInt("risk"),
                rs.getInt("urgency"),
                assignee == null ? null : new Views.PlayerRef(assignee, rs.getString("assignee_name")),
                rs.getInt("reports"),
                rs.getInt("flags"),
                rs.getBoolean("security_ban"),
                online.isOnline(target),
                Sql.instant(rs, "opened_at"),
                Sql.instant(rs, "decided_at"),
                resolution == null ? null : Resolution.valueOf(resolution.toUpperCase(Locale.ROOT)),
                rs.getString("waiting_for"),
                Sql.instant(rs, "waiting_until"),
                rs.getBoolean("awaiting_approval"),
                rs.getBoolean("awaiting_wave"));
    }
}
