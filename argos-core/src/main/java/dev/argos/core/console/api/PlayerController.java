package dev.argos.core.console.api;

import dev.argos.core.audit.AuditLog;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.players.AltLinks;
import dev.argos.core.punishments.PunishmentPublisher;
import dev.argos.core.punishments.PunishmentService;
import dev.argos.core.punishments.PunishmentSource;
import dev.argos.core.staff.Permission;
import com.google.gson.JsonObject;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.PunishmentInfo;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Player search and the player file. Addresses are for Admins only, after a fresh code, and logged. */
@RestController
@RequestMapping("/api/players")
class PlayerController {

    private static final int SEARCH_LIMIT = 20;
    private static final int TIMELINE_LIMIT = 60;
    /** Within one session, most players fit on one page. */
    private static final int SESSION_TIMELINE_LIMIT = 200;
    private static final int SESSIONS_LIMIT = 20;
    /** The most a page may hold when asked for: the timeline strip loads a whole stretch at once. */
    private static final int TIMELINE_MAX_LIMIT = 2000;

    private final PlayerQueries queries;
    private final PlayerProfiles profiles;
    private final CaseQueries cases;
    private final PunishmentQueries punishments;
    private final PunishmentService punishmentService;
    private final PunishmentPublisher publisher;
    private final Notes notes;
    private final AuditLog audit;
    private final Access access;
    private final ActivityQueries activity;
    private final AltLinks altLinks;

    PlayerController(PlayerQueries queries, PlayerProfiles profiles, CaseQueries cases, PunishmentQueries punishments,
            PunishmentService punishmentService, PunishmentPublisher publisher, Notes notes, AuditLog audit,
            Access access, ActivityQueries activity, AltLinks altLinks) {
        this.altLinks = altLinks;
        this.activity = activity;
        this.queries = queries;
        this.profiles = profiles;
        this.cases = cases;
        this.punishments = punishments;
        this.punishmentService = punishmentService;
        this.publisher = publisher;
        this.notes = notes;
        this.audit = audit;
        this.access = access;
    }

    /** @param moment the moment the note marks, if it is a mark */
    record NoteRequest(String body, Instant moment) {
    }

    record SecurityBanBody(String justification) {
    }

    @GetMapping
    List<Views.PlayerRow> search(ConsoleUser user, @RequestParam(required = false) String q) {
        access.require(user, Permission.CASES_VIEW);
        return queries.search(q, SEARCH_LIMIT);
    }

    @GetMapping("/{id}")
    Views.PlayerProfile profile(ConsoleUser user, @PathVariable UUID id) {
        access.require(user, Permission.CASES_VIEW);
        return profiles.profile(user, id);
    }

    /**
     * @param before only entries older than this, for paging; now if left out
     * @param after only entries from then on, e.g. within one session
     * @param kinds comma-separated, see {@link Views.TimelineEntry#kind()}; all if left out
     * @param limit how many entries a page holds, up to 2000; 60, or 200 with {@code after}, if left out
     */
    @GetMapping("/{id}/timeline")
    Views.Timeline timeline(ConsoleUser user, @PathVariable UUID id, @RequestParam(required = false) Instant before,
            @RequestParam(required = false) Instant after, @RequestParam(required = false) String kinds,
            @RequestParam(required = false) Integer limit) {
        access.require(user, Permission.CASES_VIEW);
        Set<String> selected = kinds == null || kinds.isBlank() ? PlayerQueries.TIMELINE_KINDS
                : Arrays.stream(kinds.split(",")).map(kind -> kind.strip().toLowerCase(Locale.ROOT))
                        .filter(PlayerQueries.TIMELINE_KINDS::contains).collect(Collectors.toUnmodifiableSet());
        int size = limit != null ? Math.clamp(limit, 1, TIMELINE_MAX_LIMIT)
                : after == null ? TIMELINE_LIMIT : SESSION_TIMELINE_LIMIT;
        Views.Timeline timeline = queries.timeline(id, before == null ? Instant.now() : before, after, size, selected);
        // What Panoptes caught needs panoptes.view; whoever manages Panoptes reads it too. Without it, only the
        // title: that a rule did something, which one and what, never the text the player wrote.
        if (user.role().has(Permission.PANOPTES_VIEW) || user.role().has(Permission.PANOPTES_MANAGE)) {
            return timeline;
        }
        return new Views.Timeline(timeline.entries().stream().map(PlayerController::titleOnly).toList(),
                timeline.next());
    }

    private static Views.TimelineEntry titleOnly(Views.TimelineEntry entry) {
        if (!entry.kind().equals("filtered")) {
            return entry;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("server", entry.data().get("server"));
        return new Views.TimelineEntry(entry.kind(), entry.at(), entry.title(), null, data);
    }

    /** Visits to the network, newest first, with where the player went and how much happened in each. */
    @GetMapping("/{id}/sessions")
    Views.Sessions sessions(ConsoleUser user, @PathVariable UUID id, @RequestParam(required = false) Instant before) {
        access.require(user, Permission.CASES_VIEW);
        return activity.sessions(id, before == null ? Instant.now() : before, SESSIONS_LIMIT);
    }

    /**
     * What the staff did about this player: notes, cases, punishments, roles. Who looked at the file is only shown
     * to those who may read the audit log.
     */
    @GetMapping("/{id}/staff-activity")
    Views.AuditPage staffActivity(ConsoleUser user, @PathVariable UUID id, @RequestParam(required = false) Long before) {
        access.require(user, Permission.CASES_VIEW);
        return activity.staffActivity(id, user.role().has(Permission.AUDIT_VIEW), before);
    }

    @GetMapping("/{id}/breakdown")
    List<Views.Factor> breakdown(ConsoleUser user, @PathVariable UUID id) {
        access.require(user, Permission.SCORE_BREAKDOWN);
        List<Views.Factor> factors = profiles.breakdown(id);
        audit.record(user.id(), "view_score_breakdown", id, null);
        return factors;
    }

    @GetMapping("/{id}/punishments")
    List<Views.PunishmentRow> punishments(ConsoleUser user, @PathVariable UUID id) {
        access.require(user, Permission.CASES_VIEW);
        return punishments.ofPlayer(user, id);
    }

    @GetMapping("/{id}/cases")
    List<Views.CaseRow> cases(ConsoleUser user, @PathVariable UUID id) {
        access.require(user, Permission.CASES_VIEW);
        return cases.ofPlayer(id);
    }

    /** Country, provider and VPN of the hashed addresses. Never the addresses themselves; Argos has none. */
    @GetMapping("/{id}/addresses")
    List<Views.Address> addresses(ConsoleUser user, @PathVariable UUID id) {
        access.requireStepUp(user, Permission.PLAYERS_CONNECTIONS);
        queries.basics(id).orElseThrow(() -> new RequestException(ErrorCodes.UNKNOWN_PLAYER,
                "This player has never been on the network"));
        audit.record(user.id(), "view_addresses", id, null);
        return queries.addresses(id);
    }

    /**
     * Accounts that played from the same internet connection, banned ones first. No code needed, but every look is
     * in the audit log, as with connections.
     */
    @GetMapping("/{id}/links")
    List<Views.LinkedAccount> links(ConsoleUser user, @PathVariable UUID id) {
        access.require(user, Permission.PLAYERS_LINKS);
        queries.basics(id).orElseThrow(() -> new RequestException(ErrorCodes.UNKNOWN_PLAYER,
                "This player has never been on the network"));
        audit.record(user.id(), "view_links", id, null);
        return altLinks.linked(id).stream().map(Views.LinkedAccount::of).toList();
    }

    @PostMapping("/{id}/notes")
    Views.Note note(ConsoleUser user, @PathVariable UUID id, @RequestBody NoteRequest request) {
        access.require(user, Permission.NOTES_WRITE);
        queries.basics(id).orElseThrow(() -> new RequestException(ErrorCodes.UNKNOWN_PLAYER,
                "This player has never been on the network"));
        Views.Note note = notes.add(id, user.id(), user.name(), request.body(), null, request.moment());
        JsonObject details = new JsonObject();
        details.addProperty("note", note.id());
        audit.record(user.id(), "note_added", id, details);
        return note;
    }

    @PostMapping("/{id}/security-ban")
    Views.PlayerProfile securityBan(ConsoleUser user, @PathVariable UUID id, @RequestBody SecurityBanBody request) {
        access.require(user, Permission.PUNISH_SECURITY_BAN);
        PunishmentInfo info = punishmentService.securityBan(user.id(), id, request.justification(),
                PunishmentSource.CONSOLE);
        publisher.issued(user.name(), List.of(info));
        return profiles.profile(user, id);
    }
}
