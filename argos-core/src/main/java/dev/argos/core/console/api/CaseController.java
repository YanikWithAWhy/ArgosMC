package dev.argos.core.console.api;

import dev.argos.core.inbox.Inbox;
import dev.argos.core.cases.CaseEvents;
import dev.argos.core.cases.CaseRepository;
import dev.argos.core.cases.CaseRepository.StoredCase;
import dev.argos.core.cases.CaseService;
import dev.argos.core.cases.CaseStatus;
import dev.argos.core.cases.Priority;
import dev.argos.core.cases.Resolution;
import dev.argos.core.cases.BanWaveSettings;
import dev.argos.core.cases.VerdictApprovals;
import dev.argos.core.cases.WaveVerdicts;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.punishments.PunishmentService;
import dev.argos.core.risk.RiskEngine;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.Role;
import dev.argos.core.audit.AuditLog;
import com.google.gson.JsonObject;
import dev.argos.protocol.rpc.ErrorCodes;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The case queue and everything done to a case. */
@RestController
@RequestMapping("/api")
class CaseController {

    private final CaseQueries queries;
    private final PunishmentQueries punishmentQueries;
    private final PunishmentService punishments;
    private final PlayerQueries playerQueries;
    private final PlayerProfiles profiles;
    private final CaseRepository cases;
    private final CaseEvents events;
    private final CaseService service;
    private final PlayerDirectory players;
    private final Notes notes;
    private final RiskEngine risk;
    private final AdminQueries admin;
    private final AuditLog audit;
    private final VerdictApprovals approvals;
    private final WaveVerdicts waves;
    private final BanWaveSettings waveSettings;
    private final Access access;
    private final Inbox inbox;

    CaseController(CaseQueries queries, PunishmentQueries punishmentQueries, PunishmentService punishments,
            PlayerQueries playerQueries,
            PlayerProfiles profiles, CaseRepository cases, CaseEvents events, CaseService service,
            PlayerDirectory players, Notes notes, RiskEngine risk, AdminQueries admin, AuditLog audit,
            VerdictApprovals approvals, WaveVerdicts waves, BanWaveSettings waveSettings, Access access, Inbox inbox) {
        this.inbox = inbox;
        this.queries = queries;
        this.punishmentQueries = punishmentQueries;
        this.punishments = punishments;
        this.playerQueries = playerQueries;
        this.profiles = profiles;
        this.cases = cases;
        this.events = events;
        this.service = service;
        this.players = players;
        this.notes = notes;
        this.risk = risk;
        this.admin = admin;
        this.audit = audit;
        this.approvals = approvals;
        this.waves = waves;
        this.waveSettings = waveSettings;
        this.access = access;
    }

    record AssignRequest(UUID assignee) {
    }

    record WaitRequest(String waitingFor, Instant until) {
    }

    /**
     * @param atOnce punish now even if the reasons would wait for the ban wave
     * @param tellReporters tell the players who reported the case that it led to action; yes unless {@code false}
     */
    record VerdictRequest(Resolution resolution, List<String> reasons, Boolean ipBan, String justification,
            Boolean atOnce, Boolean tellReporters) {
    }

    /** @param moment the moment the note marks, if it is a mark */
    record NoteRequest(String body, Instant moment) {
    }

    record PreviewRequest(List<String> reasons) {
    }

    /** @param seconds {@code null} for a permanent punishment; 0 for a warning */
    record DeclineRequest(String reason) {
    }

    record Opened(long id) {
    }

    @GetMapping("/cases")
    Views.Page<Views.CaseRow> list(ConsoleUser user, @RequestParam(defaultValue = "open") String view,
            @RequestParam(required = false) String q, @RequestParam(required = false) Priority priority,
            @RequestParam(defaultValue = "0") int page) {
        access.require(user, Permission.CASES_VIEW);
        CaseQueries.View selected = CaseQueries.View.valueOf(view.toUpperCase(Locale.ROOT));
        return queries.list(selected, user.id(), q, priority, page);
    }

    @GetMapping("/cases/{id}")
    Views.CaseDetail detail(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.CASES_VIEW);
        StoredCase stored = cases.find(id).orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND,
                "There is no case #" + id));
        Views.CaseRow row = queries.row(id).orElseThrow();
        Instant correctableUntil = service.correctableUntil(user.role(), user.id(), stored).orElse(null);
        Views.PlayerRef decidedBy = stored.decidedBy() == null ? null : new Views.PlayerRef(stored.decidedBy(),
                players.find(stored.decidedBy()).map(p -> p.name()).orElse("?"));
        List<Views.CaseEvent> history = events.of(id).stream()
                .map(e -> new Views.CaseEvent(e.id(), e.occurredAt(),
                        e.actor() == null ? null : new Views.PlayerRef(e.actor(), e.actorName()), e.kind(), e.details()))
                .toList();
        List<Views.Note> caseNotes = queries.notes(stored.target()).stream()
                .filter(note -> note.caseId() != null && note.caseId() == id)
                .toList();
        Views.Approval approval = approval(user, stored);
        return new Views.CaseDetail(row, stored.justification(), decidedBy,
                correctableUntil, profiles.profile(user, stored.target()), queries.reports(id),
                playerQueries.flagSummary(stored.target(), stored.openedAt().minus(PlayerProfiles.FLAG_SUMMARY),
                        stored.decidedAt()),
                punishmentQueries.ofCase(user, id), history, caseNotes, approval,
                actions(user, stored, row, approval), wave(user, stored), waveSettings.next().orElse(null),
                inbox.follows(user.id(), id));
    }

    private Views.WaveVerdict wave(ConsoleUser user, StoredCase stored) {
        if (!stored.open()) {
            return null;
        }
        return waves.find(stored.id()).map(queued -> {
            Role role = user.role();
            List<Views.PreviewItem> items = punishments.preview(stored.target(), queued.reasons()).stream()
                    .map(p -> new Views.PreviewItem(p.kind().name(), p.length().map(Duration::toSeconds).orElse(null),
                            p.reasons(), p.offences()))
                    .toList();
            return new Views.WaveVerdict(new Views.PlayerRef(queued.decidedBy(), queued.decidedByName()),
                    queued.decidedAt(), items, queued.ipBan(), queued.justification(), queued.failure(),
                    user.id().equals(queued.decidedBy()), role.has(Permission.WAVES_SKIP),
                    role.has(Permission.WAVES_MANAGE));
        }).orElse(null);
    }

    /** What the user may do with the case now, by the same rules the actions themselves check. */
    private Views.CaseActions actions(ConsoleUser user, StoredCase stored, Views.CaseRow row,
            Views.Approval approval) {
        if (!stored.open()) {
            return Views.CaseActions.NONE;
        }
        Role role = user.role();
        UUID me = user.id();
        boolean mine = me.equals(stored.assignee());
        boolean nobodys = stored.assignee() == null;
        boolean mayTakeIt = service.mayAssign(role, me, stored, me);
        boolean reviewing = stored.status() == CaseStatus.APPROVAL;
        boolean mayDecide = !reviewing && !row.awaitingWave() && role.has(Permission.CASES_DECIDE)
                && (mine || nobodys && role.rules().decideUnassigned() && role.has(Permission.CASES_TAKE))
                && (!row.securityBan() || role.has(Permission.CASES_SECURITY_BAN));
        return new Views.CaseActions(nobodys && mayTakeIt, !nobodys && !mine && mayTakeIt,
                mine && service.mayAssign(role, me, stored, null),
                role.has(Permission.CASES_ASSIGN) && (nobodys || mine || mayTakeIt),
                role.has(Permission.CASES_HOLD) && !reviewing, mayDecide,
                reviewing && mine && approval != null && approval.mayApprove());
    }

    private Views.Approval approval(ConsoleUser user, StoredCase stored) {
        if (!stored.open()) {
            return null;
        }
        return approvals.find(stored.id()).map(pending -> {
            Role role = user.role();
            boolean mine = user.id().equals(pending.requestedBy());
            boolean mayApprove = !mine && role.has(Permission.PUNISH_PERMANENT)
                    && role.effectiveRank() >= pending.minRank();
            List<Views.PreviewItem> items = punishments.preview(stored.target(), pending.reasons()).stream()
                    .map(p -> new Views.PreviewItem(p.kind().name(), p.length().map(Duration::toSeconds).orElse(null),
                            p.reasons(), p.offences()))
                    .toList();
            return new Views.Approval(new Views.PlayerRef(pending.requestedBy(), pending.requestedByName()),
                    pending.requestedAt(), items, pending.ipBan(), pending.justification(), mayApprove, mine);
        }).orElse(null);
    }

    /** What the score is made of: worked out now while the case is open, as decided once it is closed. */
    @GetMapping("/cases/{id}/breakdown")
    List<Views.Factor> breakdown(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.SCORE_BREAKDOWN);
        StoredCase stored = cases.find(id).orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND,
                "There is no case #" + id));
        JsonObject details = new JsonObject();
        details.addProperty("case", id);
        audit.record(user.id(), "view_score_breakdown", stored.target(), details);
        return stored.open()
                ? PlayerProfiles.factors(risk.assess(stored.target(), stored.id(), stored.openedAt(), Instant.now()))
                : queries.factors(stored.breakdown());
    }

    /** Staff this user may hand the case to: those who take cases, of the ranks the user's role hands cases to. */
    @GetMapping("/cases/{id}/assignees")
    List<Views.Assignee> assignees(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.CASES_ASSIGN);
        cases.find(id).orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "There is no case #" + id));
        Role role = user.role();
        return admin.assignees(other -> other.has(Permission.CASES_TAKE) && role.rules().handTo().allows(role, other));
    }

    @PostMapping("/cases/{id}/assign")
    Views.CaseDetail assign(ConsoleUser user, @PathVariable long id, @RequestBody AssignRequest request) {
        access.require(user, Permission.CASES_VIEW);
        service.assign(id, user.id(), request.assignee());
        return detail(user, id);
    }

    @PostMapping("/cases/{id}/waiting")
    Views.CaseDetail waiting(ConsoleUser user, @PathVariable long id, @RequestBody WaitRequest request) {
        access.require(user, Permission.CASES_HOLD);
        service.putOnHold(id, user.id(), request.waitingFor(), request.until());
        return detail(user, id);
    }

    @PostMapping("/cases/{id}/resume")
    Views.CaseDetail resume(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.CASES_HOLD);
        service.resume(id, user.id());
        return detail(user, id);
    }

    @PostMapping("/cases/{id}/verdict")
    Views.CaseDetail verdict(ConsoleUser user, @PathVariable long id, @RequestBody VerdictRequest request) {
        access.require(user, Permission.CASES_DECIDE);
        service.decide(id, user.id(), request.resolution(), request.reasons(), Boolean.TRUE.equals(request.ipBan()),
                request.justification(), Boolean.TRUE.equals(request.atOnce()),
                !Boolean.FALSE.equals(request.tellReporters()));
        return detail(user, id);
    }

    /** Carries out a verdict waiting for the ban wave now, for staff allowed to punish at once. */
    @PostMapping("/cases/{id}/wave/now")
    Views.CaseDetail punishBeforeWave(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.WAVES_SKIP);
        service.punishBeforeWave(id, user.id());
        return detail(user, id);
    }

    /** Its decider takes back a verdict waiting for the ban wave. */
    @DeleteMapping("/cases/{id}/wave")
    Views.CaseDetail withdrawFromWave(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.CASES_DECIDE);
        service.withdrawFromWave(id, user.id());
        return detail(user, id);
    }

    /** Drops a verdict waiting for the ban wave, so the case can be decided again. */
    @PostMapping("/cases/{id}/wave/drop")
    Views.CaseDetail dropFromWave(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.WAVES_MANAGE);
        service.dropFromWave(id, user.id());
        return detail(user, id);
    }

    /** What a justified verdict with these reasons would issue for this player. */
    @PostMapping("/cases/{id}/verdict/preview")
    List<Views.PreviewItem> preview(ConsoleUser user, @PathVariable long id, @RequestBody PreviewRequest request) {
        access.require(user, Permission.CASES_DECIDE);
        StoredCase stored = cases.find(id).orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND,
                "There is no case #" + id));
        if (request.reasons() == null || request.reasons().isEmpty()) {
            return List.of();
        }
        return punishments.preview(stored.target(), request.reasons()).stream()
                .map(p -> new Views.PreviewItem(p.kind().name(), p.length().map(Duration::toSeconds).orElse(null),
                        p.reasons(), p.offences()))
                .toList();
    }

    /** Carries out a verdict that waits for a second approval; it bans permanently, so it needs a fresh code. */
    @PostMapping("/cases/{id}/approval")
    Views.CaseDetail approve(ConsoleUser user, @PathVariable long id) {
        access.requireStepUp(user, Permission.PUNISH_PERMANENT);
        service.approve(id, user.id());
        return detail(user, id);
    }

    @PostMapping("/cases/{id}/approval/decline")
    Views.CaseDetail decline(ConsoleUser user, @PathVariable long id, @RequestBody DeclineRequest request) {
        access.require(user, Permission.PUNISH_PERMANENT);
        service.decline(id, user.id(), request.reason());
        return detail(user, id);
    }

    @DeleteMapping("/cases/{id}/approval")
    Views.CaseDetail withdraw(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.CASES_DECIDE);
        service.withdraw(id, user.id());
        return detail(user, id);
    }

    @PostMapping("/cases/{id}/reopen")
    Views.CaseDetail reopen(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.CASES_VIEW);
        service.reopen(id, user.id());
        return detail(user, id);
    }

    /** Following a case brings news about it to the bell, without having it. */
    @PutMapping("/cases/{id}/follow")
    Views.CaseDetail follow(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.CASES_VIEW);
        cases.find(id).orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "There is no case #" + id));
        inbox.follow(user.id(), id, true);
        return detail(user, id);
    }

    @DeleteMapping("/cases/{id}/follow")
    Views.CaseDetail unfollow(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.CASES_VIEW);
        inbox.follow(user.id(), id, false);
        return detail(user, id);
    }

    @PostMapping("/cases/{id}/notes")
    Views.Note note(ConsoleUser user, @PathVariable long id, @RequestBody NoteRequest request) {
        access.require(user, Permission.NOTES_WRITE);
        StoredCase stored = cases.find(id).orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND,
                "There is no case #" + id));
        Views.Note note = notes.add(stored.target(), user.id(), user.name(), request.body(), id, request.moment());
        JsonObject details = new JsonObject();
        details.addProperty("case", id);
        details.addProperty("note", note.id());
        audit.record(user.id(), "note_added", stored.target(), details);
        inbox.aboutCase(id, user.id(), "note", user.name() + " wrote a note on case #" + id + " ("
                + players.find(stored.target()).map(p -> p.name()).orElse("?") + ")");
        return note;
    }

    @PostMapping("/players/{player}/cases")
    Opened open(ConsoleUser user, @PathVariable UUID player) {
        access.require(user, Permission.CASES_TAKE);
        return new Opened(service.open(user.id(), player));
    }
}
