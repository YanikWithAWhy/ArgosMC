package dev.argos.core.console.api;

import dev.argos.core.appeals.AppealService;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.staff.Permission;
import dev.argos.core.support.Sql;
import dev.argos.protocol.rpc.ErrorCodes;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Appeals: the public appeal page, where banned players appeal without a login, and the staff's list of appeals.
 * Everyone who sees cases sees appeals; answering them needs {@link Permission#APPEALS_DECIDE}.
 */
@RestController
@RequestMapping("/api")
class AppealController {

    static final int PAGE = 100;
    private static final Set<String> STATUSES = Set.of("OPEN", "ACCEPTED", "REJECTED");

    private final AppealService appeals;
    private final PunishmentQueries punishments;
    private final Access access;
    private final JdbcClient jdbc;

    AppealController(AppealService appeals, PunishmentQueries punishments, Access access, JdbcClient jdbc) {
        this.appeals = appeals;
        this.punishments = punishments;
        this.access = access;
        this.jdbc = jdbc;
    }

    record PageInfo(boolean enabled) {
    }

    record SubmitBody(String name, Long banId, String text) {
    }

    record LookupBody(String name, Long banId) {
    }

    /**
     * @param punishment the appealed punishment, as the Console lists punishments
     * @param source {@code WEB} for the appeal page, {@code INGAME} for /appeal
     */
    record Appeal(long id, Views.PlayerRef player, Views.PunishmentRow punishment, String source, String text,
            String status, String reply, String note, Views.PlayerRef decidedBy, Instant decidedAt,
            Instant createdAt) {
    }

    /**
     * @param enabled whether players can appeal; staff still see older appeals when it is off
     * @param mayDecide whether the viewer may answer appeals
     */
    record Appeals(List<Appeal> appeals, long open, boolean enabled, boolean mayDecide) {
    }

    /** @param note for staff only */
    record DecideBody(Boolean accept, String reply, String note) {
    }

    // The public appeal page; see ConsoleRequestFilter for these paths.

    @GetMapping("/appeal")
    PageInfo page() {
        return new PageInfo(appeals.enabled());
    }

    /** The punishment for a name and ID, with its appeal if there is one. */
    @PostMapping("/appeal/lookup")
    AppealService.Lookup lookup(@RequestBody LookupBody body, HttpServletRequest http) {
        if (body.banId() == null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Give the ID from the ban screen");
        }
        return appeals.lookup(body.name(), body.banId(), http.getRemoteAddr());
    }

    @PostMapping("/appeal/submit")
    AppealService.State submit(@RequestBody SubmitBody body, HttpServletRequest http) {
        if (body.banId() == null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Give the ID from the ban screen");
        }
        return appeals.submit(body.name(), body.banId(), body.text(), http.getRemoteAddr());
    }

    // For the staff.

    /** Newest first; {@code status} narrows to open, accepted or rejected ones. */
    @GetMapping("/appeals")
    Appeals list(ConsoleUser user, @RequestParam(required = false) String status) {
        access.require(user, Permission.CASES_VIEW);
        String wanted = status == null ? "OPEN" : status.toUpperCase(Locale.ROOT);
        List<Object> params = new ArrayList<>();
        String where = "TRUE";
        if (STATUSES.contains(wanted)) {
            where = "a.status = ?";
            params.add(wanted);
        }
        params.add(PAGE);
        record Row(long id, UUID player, String name, long punishmentId, String source, String text, String status,
                String reply, String note, UUID decidedBy, String decidedByName, Instant decidedAt, Instant createdAt) {
        }
        List<Row> rows = jdbc.sql("""
                SELECT a.id, a.player_uuid, pl.name, a.punishment_id, a.source, a.text, a.status, a.reply, a.note,
                       a.decided_by, d.name AS decided_by_name, a.decided_at, a.created_at
                FROM appeals a JOIN players pl ON pl.uuid = a.player_uuid
                LEFT JOIN players d ON d.uuid = a.decided_by
                WHERE """ + " " + where + " ORDER BY a.status = 'OPEN' DESC, a.created_at DESC LIMIT ?")
                .params(params)
                .query((rs, row) -> new Row(rs.getLong("id"), rs.getObject("player_uuid", UUID.class),
                        rs.getString("name"), rs.getLong("punishment_id"), rs.getString("source"), rs.getString("text"),
                        rs.getString("status"), rs.getString("reply"), rs.getString("note"),
                        rs.getObject("decided_by", UUID.class),
                        rs.getString("decided_by_name"), Sql.instant(rs, "decided_at"), Sql.instant(rs, "created_at")))
                .list();
        Map<Long, Views.PunishmentRow> rowsById = punishments.byIds(user, rows.stream().map(Row::punishmentId).toList());
        List<Appeal> list = rows.stream()
                .map(row -> new Appeal(row.id(), new Views.PlayerRef(row.player(), row.name()),
                        rowsById.get(row.punishmentId()), row.source(), row.text(), row.status(), row.reply(),
                        row.note(),
                        row.decidedBy() == null ? null : new Views.PlayerRef(row.decidedBy(), row.decidedByName()),
                        row.decidedAt(), row.createdAt()))
                .toList();
        long open = jdbc.sql("SELECT count(*) FROM appeals WHERE status = 'OPEN'").query(Long.class).single();
        return new Appeals(list, open, appeals.enabled(), user.role().has(Permission.APPEALS_DECIDE));
    }

    record Count(long open, boolean enabled) {
    }

    /** For the navigation: how many appeals wait for an answer. */
    @GetMapping("/appeals/count")
    Count count(ConsoleUser user) {
        access.require(user, Permission.CASES_VIEW);
        return new Count(jdbc.sql("SELECT count(*) FROM appeals WHERE status = 'OPEN'").query(Long.class).single(),
                appeals.enabled());
    }

    @PostMapping("/appeals/{id}/decide")
    void decide(ConsoleUser user, @PathVariable long id, @RequestBody DecideBody body) {
        access.require(user, Permission.APPEALS_DECIDE);
        if (body.accept() == null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Accept the appeal or turn it down");
        }
        appeals.decide(id, user.id(), user.name(), body.accept(), body.reply(), body.note());
    }
}
