package dev.argos.core.console.api;

import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.punishments.PunishmentRepository.StoredPunishment;
import dev.argos.core.punishments.PunishmentService;
import dev.argos.core.punishments.PunishmentSource;
import dev.argos.core.support.Sql;
import dev.argos.protocol.PunishmentType;
import java.sql.Array;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Punishments as the Console lists them, with whether the viewer may revoke each one. */
@Repository
class PunishmentQueries {

    static final int PAGE_SIZE = 50;

    private static final String SELECT = """
            SELECT p.id, p.target_uuid, t.name AS target_name, p.type, p.justification, p.issued_by,
                   i.name AS issuer_name, p.issuer_role, p.issuer_rank, p.source, p.case_id, p.starts_at, p.ends_at, p.revoked_at,
                   p.revoked_by, r.name AS revoker_name, p.revoke_reason,
                   ARRAY(SELECT pr.name FROM unnest(p.reason_ids) WITH ORDINALITY AS u(reason_id, position)
                         JOIN punishment_reasons pr ON pr.id = u.reason_id ORDER BY u.position) AS reason_names
            FROM punishments p
            JOIN players t ON t.uuid = p.target_uuid
            LEFT JOIN players i ON i.uuid = p.issued_by
            LEFT JOIN players r ON r.uuid = p.revoked_by
            """;

    private final JdbcClient jdbc;

    PunishmentQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    enum Filter {
        ACTIVE,
        ALL,
        REVOKED
    }

    Views.Page<Views.PunishmentRow> list(ConsoleUser viewer, Filter filter, PunishmentType type, String query,
            int page) {
        List<String> where = new ArrayList<>();
        List<Object> params = new ArrayList<>();
        String text = query == null ? "" : query.strip().replaceFirst("^#", "");
        boolean number = !text.isEmpty() && text.chars().allMatch(Character::isDigit) && text.length() < 18;
        switch (filter) {
            case ACTIVE -> where.add("p.revoked_at IS NULL AND p.type NOT IN ('KICK', 'WARN') "
                    + "AND (p.ends_at IS NULL OR p.ends_at > now())");
            case REVOKED -> where.add("p.revoked_at IS NOT NULL");
            case ALL -> {
                // Everything.
            }
        }
        if (type != null) {
            where.add("p.type = ?");
            params.add(type.name());
        }
        if (!text.isEmpty()) {
            where.add("t.name ILIKE ? ESCAPE '\\'");
            params.add(Sql.likePattern(text));
        }
        String condition = where.isEmpty() ? "" : String.join(" AND ", where);
        if (number && query.strip().startsWith("#")) {
            // "#12" is a ban ID and nothing else, whatever the filters say.
            condition = "p.id = ?";
            params.clear();
            params.add(Long.parseLong(text));
        } else if (number) {
            // A ban ID always finds its punishment, whatever the filters say; names with the digits match too.
            condition = "p.id = ?" + (condition.isEmpty() ? "" : " OR (" + condition + ")");
            params.addFirst(Long.parseLong(text));
        }
        condition = condition.isEmpty() ? "" : " WHERE " + condition;
        int total = jdbc.sql("SELECT count(*) FROM punishments p JOIN players t ON t.uuid = p.target_uuid" + condition)
                .params(params)
                .query(Integer.class)
                .single();
        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(PAGE_SIZE);
        pageParams.add(Math.max(0, page) * PAGE_SIZE);
        List<Views.PunishmentRow> rows = jdbc.sql(SELECT + condition + " ORDER BY p.starts_at DESC, p.id DESC LIMIT ? OFFSET ?")
                .params(pageParams)
                .query(mapper(viewer))
                .list();
        return new Views.Page<>(rows, total, Math.max(0, page), PAGE_SIZE);
    }

    List<Views.PunishmentRow> ofCase(ConsoleUser viewer, long caseId) {
        return jdbc.sql(SELECT + " WHERE p.case_id = ? ORDER BY p.starts_at").param(caseId).query(mapper(viewer)).list();
    }

    List<Views.PunishmentRow> ofPlayer(ConsoleUser viewer, UUID player) {
        return jdbc.sql(SELECT + " WHERE p.target_uuid = ? ORDER BY p.starts_at DESC LIMIT 200")
                .param(player)
                .query(mapper(viewer))
                .list();
    }

    /** The punishment with this ID, for the search; any number with or without # */
    List<Views.PunishmentRow> byId(ConsoleUser viewer, String query) {
        String text = query == null ? "" : query.strip().replaceFirst("^#", "");
        if (text.isEmpty() || !text.chars().allMatch(Character::isDigit) || text.length() >= 18) {
            return List.of();
        }
        return jdbc.sql(SELECT + " WHERE p.id = ?").param(Long.parseLong(text)).query(mapper(viewer)).list();
    }

    /** The punishments with these IDs, by ID. */
    java.util.Map<Long, Views.PunishmentRow> byIds(ConsoleUser viewer, List<Long> ids) {
        if (ids.isEmpty()) {
            return java.util.Map.of();
        }
        return jdbc.sql(SELECT + " WHERE p.id = ANY (?)").param(ids.toArray(Long[]::new)).query(mapper(viewer)).list()
                .stream().collect(java.util.stream.Collectors.toMap(Views.PunishmentRow::id, row -> row));
    }

    List<Views.PunishmentRow> activeOf(ConsoleUser viewer, UUID player) {
        return jdbc.sql(SELECT + """
                 WHERE p.target_uuid = ? AND p.revoked_at IS NULL AND p.type NOT IN ('KICK', 'WARN')
                   AND (p.ends_at IS NULL OR p.ends_at > now())
                 ORDER BY p.starts_at DESC
                """)
                .param(player)
                .query(mapper(viewer))
                .list();
    }

    private static RowMapper<Views.PunishmentRow> mapper(ConsoleUser viewer) {
        Instant now = Instant.now();
        return (rs, row) -> {
            PunishmentType type = PunishmentType.valueOf(rs.getString("type"));
            UUID issuer = rs.getObject("issued_by", UUID.class);
            UUID revoker = rs.getObject("revoked_by", UUID.class);
            String issuerRole = rs.getString("issuer_role");
            Instant startsAt = Sql.instant(rs, "starts_at");
            Instant endsAt = Sql.instant(rs, "ends_at");
            Instant revokedAt = Sql.instant(rs, "revoked_at");
            boolean active = revokedAt == null && type != PunishmentType.KICK && type != PunishmentType.WARN
                    && (endsAt == null || endsAt.isAfter(now));
            boolean mayRevoke = revokedAt == null && type != PunishmentType.KICK
                    && PunishmentService.mayRevoke(viewer.id(), viewer.role(),
                            new StoredPunishment(rs.getLong("id"), rs.getObject("target_uuid", UUID.class), type, issuer,
                                    rs.getObject("issuer_rank", Integer.class), startsAt, null), now);
            return new Views.PunishmentRow(
                    rs.getLong("id"),
                    new Views.PlayerRef(rs.getObject("target_uuid", UUID.class), rs.getString("target_name")),
                    type,
                    strings(rs.getArray("reason_names")),
                    rs.getString("justification"),
                    issuer == null ? null : new Views.PlayerRef(issuer, rs.getString("issuer_name")),
                    issuerRole,
                    PunishmentSource.valueOf(rs.getString("source")),
                    rs.getObject("case_id", Long.class),
                    startsAt,
                    endsAt,
                    revokedAt,
                    revoker == null ? null : new Views.PlayerRef(revoker, rs.getString("revoker_name")),
                    rs.getString("revoke_reason"),
                    active,
                    mayRevoke);
        };
    }

    private static List<String> strings(Array array) throws SQLException {
        return array == null ? List.of() : Arrays.asList((String[]) array.getArray());
    }
}
