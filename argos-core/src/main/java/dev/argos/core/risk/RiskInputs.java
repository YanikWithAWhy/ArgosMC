package dev.argos.core.risk;

import dev.argos.core.support.Sql;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The queries behind the risk score, apart from flags. */
@Repository
class RiskInputs {

    private final JdbcClient jdbc;

    RiskInputs(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Someone who reported the player in this case, with their track record: how many of their earlier reports
     * ended in a justified or an unjustified verdict.
     */
    record Reporter(UUID id, long playtimeSeconds, int justified, int unjustified) {
    }

    record PriorPunishments(int warnings, int mutes, int bans) {

        int total() {
            return warnings + mutes + bans;
        }
    }

    List<Reporter> reporters(long caseId) {
        return jdbc.sql("""
                SELECT r.reporter_uuid, p.playtime_seconds,
                       count(*) FILTER (WHERE c.resolution = 'JUSTIFIED') AS justified,
                       count(*) FILTER (WHERE c.resolution = 'UNJUSTIFIED') AS unjustified
                FROM (SELECT DISTINCT reporter_uuid FROM reports WHERE case_id = ?) r
                JOIN players p ON p.uuid = r.reporter_uuid
                LEFT JOIN reports earlier ON earlier.reporter_uuid = r.reporter_uuid AND earlier.case_id <> ?
                LEFT JOIN cases c ON c.id = earlier.case_id
                GROUP BY r.reporter_uuid, p.playtime_seconds
                """)
                .params(caseId, caseId)
                .query((rs, row) -> new Reporter(rs.getObject("reporter_uuid", UUID.class),
                        rs.getLong("playtime_seconds"), rs.getInt("justified"), rs.getInt("unjustified")))
                .list();
    }

    PriorPunishments priorPunishments(UUID player) {
        return jdbc.sql("""
                SELECT count(*) FILTER (WHERE type = 'WARN') AS warnings,
                       count(*) FILTER (WHERE type = 'MUTE') AS mutes,
                       count(*) FILTER (WHERE type IN ('BAN', 'IP_BAN')) AS bans
                FROM punishments
                WHERE target_uuid = ? AND revoked_at IS NULL
                """)
                .param(player)
                .query((rs, row) -> new PriorPunishments(rs.getInt("warnings"), rs.getInt("mutes"), rs.getInt("bans")))
                .single();
    }

    /** Linked with fair confidence to an account that is banned right now. Links come with alt detection. */
    boolean linkedToBannedAccount(UUID player) {
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM alt_links a
                    JOIN punishments p ON p.target_uuid = CASE WHEN a.account_a = ? THEN a.account_b ELSE a.account_a END
                    WHERE (a.account_a = ? OR a.account_b = ?) AND a.confidence >= 0.7
                      AND p.revoked_at IS NULL AND p.type IN ('BAN', 'IP_BAN')
                      AND (p.ends_at IS NULL OR p.ends_at > now()))
                """)
                .params(player, player, player)
                .query(Boolean.class)
                .single();
    }

    /** Whether the address of the latest session belongs to a VPN or hosting provider, if known. */
    boolean latestSessionUsesVpn(UUID player) {
        return jdbc.sql("""
                SELECT h.vpn FROM sessions s JOIN ip_hashes h ON h.id = s.ip_hash_id
                WHERE s.player_uuid = ? ORDER BY s.started_at DESC LIMIT 1
                """)
                .param(player)
                .query(Boolean.class)
                .optional()
                .map(Boolean.TRUE::equals)
                .orElse(false);
    }

    Optional<Instant> activeSecurityBanSince(UUID player) {
        return jdbc.sql("""
                SELECT min(starts_at) FROM punishments
                WHERE target_uuid = ? AND type = 'SECURITY_BAN' AND revoked_at IS NULL AND ends_at IS NULL
                """)
                .param(player)
                .query((rs, row) -> Sql.instant(rs, "min"))
                .optional();
    }

    /** When the player's last case was decided; flags from before that were judged already. */
    Optional<Instant> lastDecision(UUID player) {
        return jdbc.sql("SELECT max(decided_at) FROM cases WHERE target_uuid = ? AND status = 'CLOSED'")
                .param(player)
                .query((rs, row) -> Sql.instant(rs, "max"))
                .optional();
    }
}
