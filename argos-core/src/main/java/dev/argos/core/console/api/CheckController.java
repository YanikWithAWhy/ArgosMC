package dev.argos.core.console.api;

import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.flags.FlagRepository;
import dev.argos.core.staff.Permission;
import dev.argos.core.support.Sql;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * How well each anticheat check does: how often it flagged lately, and how the cases of the players it flagged were
 * decided. A check's flags count for a case when they fall between a week before it opened and its verdict. A case
 * found unjustified after a check flagged the player counts as a false alarm of that check.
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

    private final JdbcClient jdbc;
    private final Access access;

    CheckController(JdbcClient jdbc, Access access) {
        this.jdbc = jdbc;
        this.access = access;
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
                ), judged AS (
                    SELECT f.source, f.check_name,
                           count(DISTINCT c.id) FILTER (WHERE c.resolution = 'JUSTIFIED') AS justified,
                           count(DISTINCT c.id) FILTER (WHERE c.resolution = 'UNJUSTIFIED') AS unjustified,
                           count(DISTINCT c.id) FILTER (WHERE c.resolution = 'UNCLEAR') AS unclear
                    FROM cases c
                    JOIN flags f ON f.player_uuid = c.target_uuid
                                AND f.occurred_at > c.opened_at - interval '7 days'
                                AND f.occurred_at <= c.decided_at
                    WHERE c.resolution IS NOT NULL AND c.decided_at > ?
                    GROUP BY f.source, f.check_name
                )
                SELECT COALESCE(r.source, j.source) AS source, COALESCE(r.check_name, j.check_name) AS check_name,
                       COALESCE(r.flags, 0) AS flags, COALESCE(r.players, 0) AS players,
                       COALESCE(r.silent, false) AS silent, r.last_at,
                       COALESCE(j.justified, 0) AS justified, COALESCE(j.unjustified, 0) AS unjustified,
                       COALESCE(j.unclear, 0) AS unclear
                FROM recent r FULL JOIN judged j ON j.source = r.source AND j.check_name = r.check_name
                ORDER BY 1, 2
                """.formatted(FlagRepository.SILENT))
                .params(Sql.utc(now.minus(RECENT)), Sql.utc(now.minus(JUDGED)))
                .query((rs, row) -> stats(rs.getString("source"), rs.getString("check_name"), rs.getBoolean("silent"),
                        rs.getLong("flags"), rs.getInt("players"), Sql.instant(rs, "last_at"), rs.getInt("justified"),
                        rs.getInt("unjustified"), rs.getInt("unclear")))
                .list();
    }

    static Views.CheckStats stats(String source, String check, boolean silent, long flags, int players,
            Instant lastAt, int justified, int unjustified, int unclear) {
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
                rate, verdict, MIN_DECIDED, MAX_FALSE_ALARM_RATE);
    }
}
