package dev.argos.core.punishments;

import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.StaffRole;
import dev.argos.protocol.rpc.HistoryEntry;
import dev.argos.protocol.rpc.PunishmentInfo;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class PunishmentRepository {

    private static final String REASON_NAMES = """
            ARRAY(SELECT r.name FROM unnest(p.reason_ids) WITH ORDINALITY AS u(reason_id, position)
                  JOIN punishment_reasons r ON r.id = u.reason_id ORDER BY u.position) AS reason_names
            """;

    private static final String INFO_QUERY = """
            SELECT p.id, p.target_uuid, pl.name AS player_name, p.type, p.justification, p.starts_at, p.ends_at,
                   p.case_id, ih.ip_hmac,
            """ + REASON_NAMES + """
            FROM punishments p
            JOIN players pl ON pl.uuid = p.target_uuid
            LEFT JOIN ip_hashes ih ON ih.id = p.ip_hash_id
            """;

    private final JdbcClient jdbc;

    public PunishmentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** A punishment about to be stored. {@code endsAt} is {@code null} for permanent ones. */
    public record NewPunishment(UUID target, PunishmentType type, List<Long> reasonIds, List<Integer> levels,
            String justification, Long ipHashId, UUID issuedBy, StaffRole issuerRole, Long caseId,
            Instant startsAt, Instant endsAt) {
    }

    /** What the rules for revoking need to know. */
    public record StoredPunishment(long id, UUID target, PunishmentType type, UUID issuedBy, StaffRole issuerRole,
            Instant startsAt, Instant revokedAt) {
    }

    public long insert(NewPunishment punishment) {
        return jdbc.sql("""
                INSERT INTO punishments (target_uuid, type, reason_ids, levels, justification, ip_hash_id, issued_by,
                                         issuer_role, source, case_id, starts_at, ends_at)
                VALUES (?, ?, ?::bigint[], ?::integer[], ?, ?, ?, ?, 'INGAME', ?, ?, ?)
                RETURNING id
                """)
                .params(punishment.target(), punishment.type().name(), sqlArray(punishment.reasonIds()),
                        sqlArray(punishment.levels()), punishment.justification(), punishment.ipHashId(),
                        punishment.issuedBy(), punishment.issuerRole() == null ? null : punishment.issuerRole().name(),
                        punishment.caseId(), utc(punishment.startsAt()), utc(punishment.endsAt()))
                .query(Long.class)
                .single();
    }

    public PunishmentInfo info(long id) {
        return jdbc.sql(INFO_QUERY + " WHERE p.id = ?").param(id).query(this::mapInfo).single();
    }

    /** Active bans of every kind and mutes: what servers have to enforce right now. */
    public List<PunishmentInfo> enforceable() {
        return jdbc.sql(INFO_QUERY + """
                 WHERE p.revoked_at IS NULL
                   AND p.type IN ('BAN', 'IP_BAN', 'SECURITY_BAN', 'MUTE')
                   AND (p.ends_at IS NULL OR p.ends_at > now())
                """)
                .query(this::mapInfo)
                .list();
    }

    /** How often the player was punished for this reason before; revoked punishments do not count. */
    public int previousOffences(UUID target, long reasonId) {
        return jdbc.sql("SELECT count(*) FROM punishments WHERE target_uuid = ? AND ? = ANY(reason_ids) AND revoked_at IS NULL")
                .params(target, reasonId)
                .query(Integer.class)
                .single();
    }

    public Optional<StoredPunishment> find(long id) {
        return jdbc.sql("SELECT id, target_uuid, type, issued_by, issuer_role, starts_at, revoked_at FROM punishments WHERE id = ?")
                .param(id)
                .query((rs, row) -> new StoredPunishment(
                        rs.getLong("id"),
                        rs.getObject("target_uuid", UUID.class),
                        PunishmentType.valueOf(rs.getString("type")),
                        rs.getObject("issued_by", UUID.class),
                        rs.getString("issuer_role") == null ? null : StaffRole.valueOf(rs.getString("issuer_role")),
                        instant(rs, "starts_at"),
                        instant(rs, "revoked_at")))
                .optional();
    }

    public void revoke(long id, UUID actor, String reason) {
        jdbc.sql("UPDATE punishments SET revoked_at = now(), revoked_by = ?, revoke_reason = ? WHERE id = ?")
                .params(actor, reason, id)
                .update();
    }

    /** The player's punishments, newest first, with what only staff may see. */
    public List<HistoryEntry> history(UUID target) {
        return jdbc.sql("""
                SELECT p.id, p.type, p.justification, p.starts_at, p.ends_at, p.revoked_at,
                       issuer.name AS issued_by, revoker.name AS revoked_by,
                """ + REASON_NAMES + """
                FROM punishments p
                LEFT JOIN players issuer ON issuer.uuid = p.issued_by
                LEFT JOIN players revoker ON revoker.uuid = p.revoked_by
                WHERE p.target_uuid = ?
                ORDER BY p.starts_at DESC
                LIMIT 50
                """)
                .param(target)
                .query((rs, row) -> new HistoryEntry(
                        rs.getLong("id"),
                        PunishmentType.valueOf(rs.getString("type")),
                        strings(rs.getArray("reason_names")),
                        rs.getString("justification"),
                        rs.getString("issued_by"),
                        rs.getObject("starts_at", OffsetDateTime.class).toInstant().toEpochMilli(),
                        epochMillis(rs, "ends_at"),
                        epochMillis(rs, "revoked_at"),
                        rs.getString("revoked_by")))
                .list();
    }

    private PunishmentInfo mapInfo(ResultSet rs, int row) throws SQLException {
        PunishmentType type = PunishmentType.valueOf(rs.getString("type"));
        List<String> reasons = strings(rs.getArray("reason_names"));
        if (reasons.isEmpty() && (type == PunishmentType.KICK || type == PunishmentType.MUTE)) {
            // Immediate measures have no catalogue reason; the player sees what the staff member wrote.
            reasons = List.of(rs.getString("justification"));
        }
        return new PunishmentInfo(
                rs.getLong("id"),
                rs.getObject("target_uuid", UUID.class),
                rs.getString("player_name"),
                type,
                reasons,
                rs.getObject("starts_at", OffsetDateTime.class).toInstant().toEpochMilli(),
                epochMillis(rs, "ends_at"),
                rs.getObject("case_id", Long.class),
                rs.getString("ip_hmac"));
    }

    private static List<String> strings(Array array) throws SQLException {
        return array == null ? List.of() : Arrays.asList((String[]) array.getArray());
    }

    private static Long epochMillis(ResultSet rs, String column) throws SQLException {
        Instant instant = instant(rs, column);
        return instant == null ? null : instant.toEpochMilli();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static String sqlArray(List<? extends Number> values) {
        return values.stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}"));
    }
}
