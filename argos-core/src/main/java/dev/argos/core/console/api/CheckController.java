package dev.argos.core.console.api;

import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.flags.FlagRepository;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.staff.Permission;
import dev.argos.core.support.Sql;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * How well each anticheat check does: how often it flagged lately, and how the cases of the players it flagged were
 * decided. A check's flags count for a case when they fall between a week before it opened and its verdict. A case
 * found unjustified after a check flagged the player counts as a false alarm of that check; a justified one counts
 * for the check only when it punished for a reason the catalogue marks as cheating, not for insults the player also
 * happened to write.
 *
 * <p>This is the gate for own checks: they start in silent mode and should only leave it once enough of their
 * cases are decided and few of them were false alarms.
 */
@RestController
@RequestMapping("/api/checks")
class CheckController {

    static final Duration RECENT = Duration.ofDays(30);
    static final Duration JUDGED = Duration.ofDays(180);
    /** Decided cases (justified or not) a check needs before its rate means something. */
    static final int MIN_DECIDED = 10;
    static final double MAX_FALSE_ALARM_RATE = 0.05;
    static final int UNREVIEWED_LIMIT = 50;

    private final JdbcClient jdbc;
    private final Access access;
    private final OnlinePlayers online;

    CheckController(JdbcClient jdbc, Access access, OnlinePlayers online) {
        this.jdbc = jdbc;
        this.access = access;
        this.online = online;
    }

    @GetMapping
    List<Views.CheckStats> list(ConsoleUser user) {
        access.require(user, Permission.CASES_VIEW);
        Instant now = Instant.now();
        return jdbc.sql("""
                WITH recent AS (
                    SELECT source, check_name, sum(flag_count) AS flags, count(DISTINCT player_uuid) AS players,
                           bool_and(%1$s) AS silent, max(occurred_at) AS last_at
                    FROM flags WHERE occurred_at > ?
                    GROUP BY source, check_name
                ), cheating AS (
                    SELECT COALESCE(array_agg(id), '{}') AS ids FROM punishment_reasons WHERE anticheat
                ), judged AS (
                    SELECT f.source, f.check_name,
                           count(DISTINCT c.id) FILTER (WHERE c.resolution = 'JUSTIFIED' AND v.cheating) AS justified,
                           count(DISTINCT c.id) FILTER (WHERE c.resolution = 'JUSTIFIED' AND NOT v.cheating)
                               AS other_reasons,
                           count(DISTINCT c.id) FILTER (WHERE c.resolution = 'UNJUSTIFIED') AS unjustified,
                           count(DISTINCT c.id) FILTER (WHERE c.resolution = 'UNCLEAR') AS unclear
                    FROM cases c
                    -- Whether the verdict punished for cheating; a reopened verdict's punishments started earlier.
                    CROSS JOIN LATERAL (
                        SELECT EXISTS (SELECT 1 FROM punishments p, cheating a
                                       WHERE p.case_id = c.id AND p.starts_at >= c.decided_at
                                         AND p.reason_ids && a.ids) AS cheating
                    ) v
                    JOIN flags f ON f.player_uuid = c.target_uuid
                                AND f.occurred_at > c.opened_at - interval '7 days'
                                AND f.occurred_at <= c.decided_at
                    WHERE c.resolution IS NOT NULL AND c.decided_at > ?
                    GROUP BY f.source, f.check_name
                ), unreviewed AS (
                    SELECT u.source, u.check_name, count(*) AS players FROM (%2$s) u GROUP BY u.source, u.check_name
                )
                SELECT COALESCE(r.source, j.source) AS source, COALESCE(r.check_name, j.check_name) AS check_name,
                       COALESCE(r.flags, 0) AS flags, COALESCE(r.players, 0) AS players,
                       COALESCE(r.silent, false) AS silent, r.last_at,
                       COALESCE(j.justified, 0) AS justified, COALESCE(j.unjustified, 0) AS unjustified,
                       COALESCE(j.unclear, 0) AS unclear, COALESCE(j.other_reasons, 0) AS other_reasons,
                       COALESCE(u.players, 0) AS unreviewed
                FROM recent r FULL JOIN judged j ON j.source = r.source AND j.check_name = r.check_name
                LEFT JOIN unreviewed u ON u.source = COALESCE(r.source, j.source)
                                      AND u.check_name = COALESCE(r.check_name, j.check_name)
                ORDER BY 1, 2
                """.formatted(FlagRepository.SILENT, UNREVIEWED))
                .params(Sql.utc(now.minus(RECENT)), Sql.utc(now.minus(JUDGED)), Sql.utc(now.minus(RECENT)))
                .query((rs, row) -> stats(rs.getString("source"), rs.getString("check_name"), rs.getBoolean("silent"),
                        rs.getLong("flags"), rs.getInt("players"), Sql.instant(rs, "last_at"), rs.getInt("justified"),
                        rs.getInt("unjustified"), rs.getInt("unclear"), rs.getInt("other_reasons"),
                        rs.getInt("unreviewed")))
                .list();
    }

    /**
     * Players a check flagged in the last 30 days whom no case judges: none open, and none decided after their
     * latest flag. A review case for them gives a check that seldom meets a case its verdicts.
     */
    @GetMapping("/{source}/{check}/unreviewed")
    List<Views.UnreviewedPlayer> unreviewed(ConsoleUser user, @PathVariable String source, @PathVariable String check) {
        access.require(user, Permission.CASES_VIEW);
        return jdbc.sql("SELECT u.*, p.name FROM (" + UNREVIEWED + """
                ) u JOIN players p ON p.uuid = u.player_uuid
                WHERE u.source = ? AND u.check_name = ?
                ORDER BY u.flags DESC, u.last_at DESC LIMIT ?
                """)
                .params(Sql.utc(Instant.now().minus(RECENT)), source, check, UNREVIEWED_LIMIT)
                .query((rs, row) -> {
                    UUID id = rs.getObject("player_uuid", UUID.class);
                    return new Views.UnreviewedPlayer(new Views.PlayerRef(id, rs.getString("name")), rs.getInt("flags"),
                            Sql.instant(rs, "first_at"), Sql.instant(rs, "last_at"), online.isOnline(id));
                })
                .list();
    }

    /** Players per check flagged since the parameter whose latest flag no case judges. */
    private static final String UNREVIEWED = """
            SELECT fl.source, fl.check_name, fl.player_uuid, fl.flags, fl.first_at, fl.last_at FROM (
                SELECT source, check_name, player_uuid, sum(flag_count) AS flags, min(occurred_at) AS first_at,
                       max(occurred_at) AS last_at
                FROM flags WHERE occurred_at > ?
                GROUP BY source, check_name, player_uuid
            ) fl
            WHERE NOT EXISTS (SELECT 1 FROM cases c WHERE c.target_uuid = fl.player_uuid
                                AND c.opened_at - interval '7 days' < fl.last_at
                                AND (c.decided_at IS NULL OR c.decided_at >= fl.last_at))
            """;

    static Views.CheckStats stats(String source, String check, boolean silent, long flags, int players,
            Instant lastAt, int justified, int unjustified, int unclear, int otherReasons, int unreviewed) {
        int decided = justified + unjustified;
        Double rate = decided == 0 ? null : (double) unjustified / decided;
        Views.CheckStats.Verdict verdict;
        if (decided < MIN_DECIDED) {
            verdict = Views.CheckStats.Verdict.COLLECTING;
        } else if (rate > MAX_FALSE_ALARM_RATE) {
            verdict = Views.CheckStats.Verdict.TOO_MANY_FALSE_ALARMS;
        } else {
            verdict = silent ? Views.CheckStats.Verdict.READY : Views.CheckStats.Verdict.GOOD;
        }
        return new Views.CheckStats(source, check, silent, flags, players, lastAt, justified, unjustified, unclear,
                otherReasons, unreviewed, rate, verdict, MIN_DECIDED, MAX_FALSE_ALARM_RATE);
    }
}
