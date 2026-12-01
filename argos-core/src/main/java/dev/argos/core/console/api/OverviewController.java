package dev.argos.core.console.api;

import dev.argos.core.cases.Priority;
import dev.argos.core.connections.RequestException;
import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.emergency.EmergencyMode;
import dev.argos.core.flags.FlagRepository;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.servers.ServerRegistry;
import dev.argos.core.staff.Permission;
import dev.argos.protocol.rpc.ErrorCodes;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Dashboard, audit log and the emergency mode. */
@RestController
@RequestMapping("/api")
class OverviewController {

    private final AdminQueries queries;
    private final CaseQueries cases;
    private final PlayerQueries players;
    private final PunishmentQueries punishments;
    private final FlagRepository flags;
    private final OnlinePlayers online;
    private final ConnectionRegistry connections;
    private final ServerRegistry servers;
    private final EmergencyMode emergency;
    private final Access access;

    OverviewController(AdminQueries queries, CaseQueries cases, PlayerQueries players, PunishmentQueries punishments,
            FlagRepository flags, OnlinePlayers online, ConnectionRegistry connections, ServerRegistry servers,
            EmergencyMode emergency, Access access) {
        this.queries = queries;
        this.cases = cases;
        this.players = players;
        this.punishments = punishments;
        this.flags = flags;
        this.online = online;
        this.connections = connections;
        this.servers = servers;
        this.emergency = emergency;
        this.access = access;
    }

    record EmergencyState(Views.Emergency emergency, boolean inGamePunishmentsByConfig) {
    }

    record EnableRequest(String justification) {
    }

    record AuditActions(List<String> actions) {
    }

    @GetMapping("/dashboard")
    Views.Dashboard dashboard(ConsoleUser user) {
        access.require(user, null);
        AdminQueries.Counts counts = queries.counts(user.id());
        Map<Priority, Integer> byPriority = new EnumMap<>(Priority.class);
        for (Priority priority : Priority.values()) {
            byPriority.put(priority, 0);
        }
        queries.openScores().forEach(score -> byPriority.merge(Priority.of(score), 1, Integer::sum));
        return new Views.Dashboard(counts.openCases(), byPriority, counts.unassigned(), counts.mine(),
                counts.securityBans(), counts.reportsToday(),
                Readable.flags(user) ? flags.countSince(Instant.now().minus(Duration.ofHours(1))) : null,
                online.count(), connections.connectedServers().size(),
                (int) servers.all().stream().filter(s -> s.revokedAt() == null).count(), emergencyView(),
                user.role().has(Permission.STAFF_MANAGE) ? queries.pendingAccounts() : null,
                Readable.rows(user, cases.top(8)));
    }

    /** Cases by number or player, players by name, earlier name or UUID, and punishments by ban ID. */
    @GetMapping("/search")
    Views.SearchResult search(ConsoleUser user, @RequestParam String q) {
        access.require(user, Permission.CASES_VIEW);
        if (q.isBlank()) {
            return new Views.SearchResult(List.of(), List.of(), List.of());
        }
        return new Views.SearchResult(Readable.rows(user, cases.search(q, 5)), players.search(q, 6),
                punishments.byId(user, q));
    }

    /**
     * The audit log, newest first, narrowed by any of: who acted ({@code actor}, any number of them, and
     * {@code automatic} for Argos itself), whom it concerned ({@code target}, or parts of their names as
     * {@code player}), actions, cases, a time range ({@code from} inclusive, {@code to} exclusive, ISO-8601) and text
     * in the details. Within one kind any value matches; the kinds apply together.
     */
    @GetMapping("/audit")
    Views.AuditPage audit(ConsoleUser user, @RequestParam(required = false) List<UUID> actor,
            @RequestParam(required = false) Boolean automatic,
            @RequestParam(required = false) UUID target, @RequestParam(required = false) List<String> player,
            @RequestParam(required = false) String action, @RequestParam(required = false) List<String> actions,
            @RequestParam(name = "case", required = false) List<Long> caseId,
            @RequestParam(required = false) String from, @RequestParam(required = false) String to,
            @RequestParam(required = false) String q, @RequestParam(required = false) Long before) {
        access.require(user, Permission.AUDIT_VIEW);
        List<String> chosen = new ArrayList<>();
        if (actions != null) {
            chosen.addAll(actions);
        }
        if (action != null && !action.isBlank()) {
            chosen.add(action);
        }
        return queries.audit(new AdminQueries.AuditFilter(actor, Boolean.TRUE.equals(automatic), target, player,
                chosen, caseId, instant(from, "from"), instant(to, "to"), q), before);
    }

    @GetMapping("/audit/actors")
    List<Views.PlayerRef> auditActors(ConsoleUser user) {
        access.require(user, Permission.AUDIT_VIEW);
        return queries.auditActors();
    }

    private static Instant instant(String text, String name) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(text.strip());
        } catch (DateTimeParseException e) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "'" + text + "' is not a time for " + name
                    + ", like 2026-01-31T23:00:00Z");
        }
    }

    @GetMapping("/audit/actions")
    AuditActions auditActions(ConsoleUser user) {
        access.require(user, Permission.AUDIT_VIEW);
        return new AuditActions(queries.auditActions());
    }

    @GetMapping("/emergency")
    EmergencyState emergency(ConsoleUser user) {
        access.require(user, null);
        return new EmergencyState(emergencyView(), servers.loginServerAllowsInGamePunishments());
    }

    @PostMapping("/emergency")
    EmergencyState enable(ConsoleUser user, @RequestBody EnableRequest request) {
        access.requireStepUp(user, Permission.EMERGENCY_SWITCH);
        emergency.enable(user.id(), request.justification());
        return emergency(user);
    }

    @DeleteMapping("/emergency")
    EmergencyState disable(ConsoleUser user) {
        access.requireStepUp(user, Permission.EMERGENCY_SWITCH);
        emergency.disable(user.id());
        return emergency(user);
    }

    private Views.Emergency emergencyView() {
        return emergency.current()
                .map(state -> new Views.Emergency(state.since(), state.until(),
                        new Views.PlayerRef(state.enabledBy(), state.enabledByName()), state.justification()))
                .orElse(null);
    }
}
