package dev.argos.core.console.api;

import dev.argos.core.appeals.AppealService;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.auth.AppealVisits;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.console.web.AppealCookie;
import dev.argos.core.staff.Permission;
import dev.argos.core.support.Sql;
import dev.argos.protocol.rpc.ErrorCodes;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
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
 * Appeals: the public appeal page, where banned players appeal with the code from their ban screen, and the staff's
 * list of appeals.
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
    private final AppealVisits visits;
    private final AppealCookie cookie;

    AppealController(AppealService appeals, PunishmentQueries punishments, Access access, JdbcClient jdbc,
            AppealVisits visits, AppealCookie cookie) {
        this.visits = visits;
        this.cookie = cookie;
        this.appeals = appeals;
        this.punishments = punishments;
        this.access = access;
        this.jdbc = jdbc;
    }

    /** @param own the visitor's own punishments, or {@code null} until they entered the code from their ban screen */
    record PageInfo(boolean enabled, AppealService.Own own) {
    }

    record EnterBody(String code) {
    }

    record SubmitBody(Long punishmentId, String text) {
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
    PageInfo page(HttpServletRequest http) {
        return new PageInfo(appeals.enabled(),
                appeals.enabled() ? visitor(http).flatMap(appeals::own).orElse(null) : null);
    }

    /** Takes the code from the ban screen, which only the account's owner gets to see. */
    @PostMapping("/appeal/enter")
    PageInfo enter(@RequestBody EnterBody body, HttpServletRequest http, HttpServletResponse response) {
        UUID player = appeals.enter(body.code(), http.getRemoteAddr());
        cookie.set(response, visits.open(player), AppealVisits.LIFETIME);
        return new PageInfo(true, appeals.own(player).orElse(null));
    }

    @PostMapping("/appeal/submit")
    PageInfo submit(@RequestBody SubmitBody body, HttpServletRequest http) {
        UUID player = visitor(http).orElseThrow(() -> new RequestException(ErrorCodes.NO_PERMISSION,
                "Enter the code from your ban screen first"));
        if (body.punishmentId() == null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Say which punishment this is about");
        }
        appeals.submit(player, body.punishmentId(), body.text());
        return new PageInfo(true, appeals.own(player).orElse(null));
    }

    /** Forgets the player on this browser, e.g. on a shared computer. */
    @PostMapping("/appeal/leave")
    PageInfo leave(HttpServletResponse response) {
        cookie.clear(response);
        return new PageInfo(appeals.enabled(), null);
    }

    private Optional<UUID> visitor(HttpServletRequest http) {
        return cookie.read(http).flatMap(visits::find);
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
        long open = jdbc.sql("SELECT count(*) FROM appeals WHERE status = 'OPEN'").query(Long.class).single();
        return new Appeals(find(user, where, params), open, appeals.enabled(),
                user.role().has(Permission.APPEALS_DECIDE));
    }

    /** One appeal, for links to it. */
    @GetMapping("/appeals/{id}")
    Appeal one(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.CASES_VIEW);
        return find(user, "a.id = ?", List.of(id)).stream().findFirst()
                .orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "There is no appeal #" + id));
    }

    private List<Appeal> find(ConsoleUser user, String where, List<Object> params) {
        record Row(long id, UUID player, String name, long punishmentId, String source, String text, String status,
                String reply, String note, UUID decidedBy, String decidedByName, Instant decidedAt, Instant createdAt) {
        }
        List<Row> rows = jdbc.sql("""
                SELECT a.id, a.player_uuid, pl.name, a.punishment_id, a.source, a.text, a.status, a.reply, a.note,
                       a.decided_by, d.name AS decided_by_name, a.decided_at, a.created_at
                FROM appeals a JOIN players pl ON pl.uuid = a.player_uuid
                LEFT JOIN players d ON d.uuid = a.decided_by
                WHERE """ + " " + where + " ORDER BY a.status = 'OPEN' DESC, a.created_at DESC LIMIT " + PAGE)
                .params(params)
                .query((rs, row) -> new Row(rs.getLong("id"), rs.getObject("player_uuid", UUID.class),
                        rs.getString("name"), rs.getLong("punishment_id"), rs.getString("source"), rs.getString("text"),
                        rs.getString("status"), rs.getString("reply"), rs.getString("note"),
                        rs.getObject("decided_by", UUID.class),
                        rs.getString("decided_by_name"), Sql.instant(rs, "decided_at"), Sql.instant(rs, "created_at")))
                .list();
        Map<Long, Views.PunishmentRow> rowsById = punishments.byIds(user, rows.stream().map(Row::punishmentId).toList());
        return rows.stream()
                .map(row -> new Appeal(row.id(), new Views.PlayerRef(row.player(), row.name()),
                        rowsById.get(row.punishmentId()), row.source(), row.text(), row.status(), row.reply(),
                        row.note(),
                        row.decidedBy() == null ? null : new Views.PlayerRef(row.decidedBy(), row.decidedByName()),
                        row.decidedAt(), row.createdAt()))
                .toList();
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
