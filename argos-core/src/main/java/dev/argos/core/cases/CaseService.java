package dev.argos.core.cases;

import dev.argos.core.inbox.Inbox;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.cases.CaseRepository.StoredCase;
import dev.argos.core.connections.RequestException;
import dev.argos.core.notify.Notifications;
import dev.argos.core.players.KnownPlayer;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.players.PlayerNotices;
import dev.argos.core.punishments.CatalogReason;
import dev.argos.core.punishments.PunishmentCatalog;
import dev.argos.core.punishments.PunishmentPublisher;
import dev.argos.core.punishments.PunishmentRepository;
import dev.argos.core.punishments.PunishmentService;
import dev.argos.core.reports.ReportRepository;
import dev.argos.core.risk.RiskQueue;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.RankRule;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.RoleRules;
import dev.argos.core.staff.StaffAlerts;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.PunishmentInfo;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The case workflow: staff take a case, work on it, and close it with a verdict. A justified verdict issues the
 * punishments; any verdict ends a security ban, which a justified one replaces. Whoever decided may change their
 * mind within five minutes: reopening takes the verdict's punishments back and restores the security ban. When the
 * decider's role asks for it, a verdict that bans permanently waits until someone else approves it. While ban waves are
 * on, a verdict for a reason the catalogue marks for them waits for the next wave, unless its decider may and chooses
 * to punish at once. Once a justified verdict is carried out, the players who reported the case hear in game that
 * their report led to action, unless the decider chose otherwise.
 */
@Service
public class CaseService {

    /** The correction window of a role nobody changed; each role sets its own in {@link RoleRules}. */
    public static final Duration CORRECTION_WINDOW = PunishmentService.CORRECTION_WINDOW;

    /** Until when the actor may still change the verdict of this closed case, if at all. */
    public Optional<Instant> correctableUntil(Role role, UUID actor, StoredCase stored) {
        Instant now = Instant.now();
        return correctionDenied(role, actor, stored, now) == null
                ? Optional.of(stored.decidedAt().plus(role.rules().correctionWindow())) : Optional.empty();
    }

    /** Why the actor may not change this verdict now, or {@code null} if they may. */
    private String correctionDenied(Role role, UUID actor, StoredCase stored, Instant now) {
        if (stored.open() || stored.decidedAt() == null) {
            return "Case #" + stored.id() + " is open";
        }
        boolean own = actor.equals(stored.decidedBy());
        if (own && !role.has(Permission.CASES_DECIDE)) {
            return "Your role " + role.name() + " does not allow deciding cases";
        }
        if (!own) {
            if (!role.has(Permission.CASES_CORRECT_OTHERS)) {
                return "Only whoever decided a case may reopen it";
            }
            RankRule rule = role.rules().correctOthers();
            Optional<Role> decider = stored.decidedBy() == null ? Optional.empty() : staff.roleOf(stored.decidedBy());
            if (decider.isPresent() && !rule.allows(role, decider.get())) {
                return "Changing " + nameOf(stored.decidedBy()) + "'s verdict needs " + rule.phrase() + " than theirs";
            }
        }
        long minutes = role.rules().correctionMinutes();
        if (now.isAfter(stored.decidedAt().plus(role.rules().correctionWindow()))) {
            return minutes == 0 ? "Your role cannot change a verdict once it is given; revoke its punishments instead"
                    : "A verdict can only be changed within " + minutes + " minutes; revoke its punishments instead";
        }
        return null;
    }
    /** The longest a case may be parked; after that it is back in the queue to be looked at. */
    public static final Duration MAX_WAIT = Duration.ofDays(14);
    private static final int MAX_WAITING_FOR_LENGTH = 200;

    private final CaseRepository cases;
    private final CaseEvents events;
    private final PunishmentService punishmentService;
    private final PunishmentRepository punishments;
    private final PunishmentPublisher publisher;
    private final PlayerDirectory players;
    private final StaffDirectory staff;
    private final AuditLog audit;
    private final RiskQueue risk;
    private final VerdictApprovals approvals;
    private final StaffAlerts alerts;
    private final WaveVerdicts waves;
    private final BanWaveSettings waveSettings;
    private final ReportRepository reports;
    private final PlayerNotices notices;
    private final Inbox inbox;
    private final Notifications notifications;
    private final PunishmentCatalog catalog;

    CaseService(CaseRepository cases, CaseEvents events, PunishmentService punishmentService,
            PunishmentRepository punishments, PunishmentPublisher publisher, PlayerDirectory players,
            StaffDirectory staff, AuditLog audit, RiskQueue risk, VerdictApprovals approvals, StaffAlerts alerts,
            WaveVerdicts waves, BanWaveSettings waveSettings, ReportRepository reports, PlayerNotices notices,
            Inbox inbox, Notifications notifications, PunishmentCatalog catalog) {
        this.inbox = inbox;
        this.notifications = notifications;
        this.catalog = catalog;
        this.cases = cases;
        this.events = events;
        this.punishmentService = punishmentService;
        this.punishments = punishments;
        this.publisher = publisher;
        this.players = players;
        this.staff = staff;
        this.audit = audit;
        this.risk = risk;
        this.approvals = approvals;
        this.alerts = alerts;
        this.waves = waves;
        this.waveSettings = waveSettings;
        this.reports = reports;
        this.notices = notices;
    }

    /**
     * @param awaitingApproval the verdict waits for a second person and nothing was issued yet
     * @param awaitingWave the verdict waits for the next ban wave and nothing was issued yet
     */
    public record Verdict(long caseId, Resolution resolution, List<PunishmentInfo> issued, List<PunishmentInfo> lifted,
            boolean awaitingApproval, boolean awaitingWave) {
    }

    public record Correction(long caseId, List<PunishmentInfo> revoked, List<PunishmentInfo> restored) {
    }

    /** Opens a case from the Console, or returns the player's open one. */
    @Transactional
    public long open(UUID actor, UUID target) {
        staff.require(actor, Permission.CASES_TAKE);
        KnownPlayer player = players.find(target).orElseThrow(() -> new RequestException(ErrorCodes.UNKNOWN_PLAYER,
                "This player is unknown"));
        CaseRepository.Opening opening = cases.open(player.id(), CaseOrigin.STAFF, actor);
        if (opening.created()) {
            risk.mark(player.id());
            record(actor, "case_opened", player.id(), opening.id(), null);
        }
        return opening.id();
    }

    /**
     * Staff take a case or give it back ({@link Permission#CASES_TAKE}), hand it to someone else
     * ({@link Permission#CASES_ASSIGN}, to the ranks the role's {@link RoleRules#handTo()} allows) or take over a case
     * someone else has ({@link Permission#CASES_TAKE_OVER}, from the ranks {@link RoleRules#takeOverFrom()} allows).
     *
     * @param assignee {@code null} to leave the case unassigned
     */
    @Transactional
    public void assign(long caseId, UUID actor, UUID assignee) {
        Role role = staff.requireStaff(actor);
        StoredCase stored = openCase(caseId);
        checkAssign(role, actor, stored, assignee);
        boolean sameAssignee = assignee == null ? stored.assignee() == null : assignee.equals(stored.assignee());
        // Waiting for approval, the case changes hands among approvers; the verdict stays.
        if (!sameAssignee && stored.status() != CaseStatus.APPROVAL && approvals.delete(caseId)) {
            JsonObject withdrawn = new JsonObject();
            withdrawn.addProperty("why", "The case changed hands");
            events.add(caseId, actor, CaseEvents.APPROVAL_WITHDRAWN, withdrawn);
        }
        if (!sameAssignee && waves.delete(caseId)) {
            JsonObject withdrawn = new JsonObject();
            withdrawn.addProperty("why", "The case changed hands");
            events.add(caseId, actor, CaseEvents.WAVE_WITHDRAWN, withdrawn);
        }
        cases.assign(caseId, assignee);
        JsonObject details = new JsonObject();
        details.addProperty("assignee", assignee == null ? null : nameOf(assignee));
        events.add(caseId, actor, CaseEvents.ASSIGNED, details);
        record(actor, "case_assigned", stored.target(), caseId, details);
        String which = which(caseId, stored.target());
        if (assignee != null && !assignee.equals(actor)) {
            inbox.toPerson(assignee, actor, "assigned", caseId, nameOf(actor) + " gave you " + which);
        }
        UUID before = stored.assignee();
        if (before != null && !sameAssignee && !before.equals(actor)) {
            inbox.toPerson(before, actor, "taken_over", caseId, assignee != null && assignee.equals(actor)
                    ? nameOf(actor) + " took over your " + which
                    : nameOf(actor) + " gave your " + which + (assignee == null ? " back" : " to " + nameOf(assignee)));
        }
    }

    /** Whether the actor may make this assignment, by the same rules as {@link #assign}. */
    public boolean mayAssign(Role role, UUID actor, StoredCase stored, UUID assignee) {
        try {
            checkAssign(role, actor, stored, assignee);
            return true;
        } catch (RequestException e) {
            return false;
        }
    }

    private void checkAssign(Role role, UUID actor, StoredCase stored, UUID assignee) {
        if (stored.status() == CaseStatus.APPROVAL && assignee != null) {
            approvals.find(stored.id()).map(pending -> reviewDenied(assignee, pending)).ifPresent(denied -> {
                throw new RequestException(ErrorCodes.NO_PERMISSION, denied);
            });
        }
        UUID current = stored.assignee();
        if (current != null && !current.equals(actor)) {
            if (!role.has(Permission.CASES_TAKE_OVER)) {
                throw new RequestException(ErrorCodes.NO_PERMISSION, nameOf(current)
                        + " has this case. Staff allowed to take over cases can take it over");
            }
            RankRule rule = role.rules().takeOverFrom();
            staff.roleOf(current).filter(theirs -> !rule.allows(role, theirs)).ifPresent(theirs -> {
                throw new RequestException(ErrorCodes.NO_PERMISSION, "Taking over " + nameOf(current)
                        + "'s case needs " + rule.phrase() + " than theirs");
            });
        }
        if (assignee == null || assignee.equals(actor)) {
            if (!role.has(Permission.CASES_TAKE)) {
                throw new RequestException(ErrorCodes.NO_PERMISSION, "Your role " + role.name()
                        + " does not allow taking cases");
            }
            return;
        }
        if (!role.has(Permission.CASES_ASSIGN)) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, "Your role " + role.name()
                    + " does not allow handing cases to others");
        }
        Role theirs = staff.roleOf(assignee).filter(other -> other.has(Permission.CASES_TAKE))
                .orElseThrow(() -> new RequestException(ErrorCodes.INVALID_REQUEST,
                        "Cases go to staff who may take cases"));
        if (!role.rules().handTo().allows(role, theirs)) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, "Cases go to staff of your rank or below");
        }
    }

    /**
     * Why this person may not review a verdict waiting for approval, or {@code null} if they may: someone else than
     * the decider, who may ban permanently, of at least the decider's rank when they asked.
     */
    private String reviewDenied(UUID person, VerdictApprovals.Pending pending) {
        if (person.equals(pending.requestedBy())) {
            return "Someone else has to approve " + pending.requestedByName() + "'s verdict";
        }
        Optional<Role> role = staff.roleOf(person);
        if (role.isEmpty() || !role.get().has(Permission.PUNISH_PERMANENT)) {
            return "Only staff who may ban permanently review this verdict";
        }
        if (role.get().effectiveRank() < pending.minRank()) {
            return "Reviewing needs at least the rank of " + pending.requestedByName();
        }
        return null;
    }

    /** Resumes a waiting case. */
    @Transactional
    public void resume(long caseId, UUID actor) {
        staff.require(actor, Permission.CASES_HOLD);
        StoredCase stored = openCase(caseId);
        if (stored.status() == CaseStatus.WAITING) {
            cases.status(caseId, CaseStatus.IN_PROGRESS);
            JsonObject details = new JsonObject();
            details.addProperty("status", CaseStatus.IN_PROGRESS.name());
            events.add(caseId, actor, CaseEvents.STATUS, details);
            record(actor, "case_resumed", stored.target(), caseId, null);
        }
    }

    /**
     * Parks a case until something arrives, e.g. a recording or the player's statement. It needs to say what it
     * waits for and until when, at most two weeks; then it is back in progress by itself.
     */
    @Transactional
    public void putOnHold(long caseId, UUID actor, String waitingFor, Instant until) {
        staff.require(actor, Permission.CASES_HOLD);
        StoredCase stored = openCase(caseId);
        if (stored.status() == CaseStatus.APPROVAL) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "The case waits for the approval of its verdict");
        }
        if (waitingFor == null || waitingFor.isBlank()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Give a reason for the hold");
        }
        String text = waitingFor.strip();
        if (text.length() > MAX_WAITING_FOR_LENGTH) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Keep it under " + MAX_WAITING_FOR_LENGTH + " characters");
        }
        Instant now = Instant.now();
        if (until == null || !until.isAfter(now) || until.isAfter(now.plus(MAX_WAIT))) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Choose a time within the next "
                    + MAX_WAIT.toDays() + " days");
        }
        cases.waiting(caseId, text, until);
        JsonObject details = new JsonObject();
        details.addProperty("status", CaseStatus.WAITING.name());
        details.addProperty("waitingFor", text);
        details.addProperty("until", until.toString());
        events.add(caseId, actor, CaseEvents.STATUS, details);
        record(actor, "case_on_hold", stored.target(), caseId, details);
    }

    /** Waiting cases whose time is over go back in progress. */
    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    @Transactional
    public void resumeExpiredWaits() {
        for (long caseId : cases.resumeExpiredWaits()) {
            JsonObject details = new JsonObject();
            details.addProperty("status", CaseStatus.IN_PROGRESS.name());
            details.addProperty("expired", true);
            events.add(caseId, null, CaseEvents.STATUS, details);
        }
    }

    /**
     * Closes the case. A justified verdict needs reasons from the catalogue; it punishes like {@code /punish}
     * with the same escalation and role rules. Cases with a security ban are decided by Senior Moderators or
     * higher.
     */
    @Transactional
    public Verdict decide(long caseId, UUID actor, Resolution resolution, List<String> reasons, boolean ipBan,
            String justification) {
        return decide(caseId, actor, resolution, reasons, ipBan, justification, false);
    }

    /** A verdict whose reporters are told, as the verdict window does by default. */
    @Transactional
    public Verdict decide(long caseId, UUID actor, Resolution resolution, List<String> reasons, boolean ipBan,
            String justification, boolean atOnce) {
        return decide(caseId, actor, resolution, reasons, ipBan, justification, atOnce, true);
    }

    /**
     * @param atOnce punish now even if the reasons would wait for the ban wave; needs {@link Permission#WAVES_SKIP}
     * @param tellReporters once a justified verdict is carried out, tell the players who reported the case in game
     *     that their report led to action
     */
    @Transactional
    public Verdict decide(long caseId, UUID actor, Resolution resolution, List<String> reasons, boolean ipBan,
            String justification, boolean atOnce, boolean tellReporters) {
        Role role = staff.require(actor, Permission.CASES_DECIDE);
        if (atOnce && !role.has(Permission.WAVES_SKIP)) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, "Your role " + role.name()
                    + " does not allow this: " + Permission.WAVES_SKIP.description().toLowerCase(Locale.ROOT));
        }
        StoredCase stored = cases.lock(caseId).orElseThrow(() -> notFound(caseId));
        if (!stored.open()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Case #" + caseId + " is closed already");
        }
        // Before taking it: a case whose verdict waits for approval is nobody's, and nobody decides it anew.
        if (approvals.find(caseId).isPresent()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST,
                    "A verdict waits for a second approval; withdraw it to give another one");
        }
        if (waves.find(caseId).isPresent()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST,
                    "A verdict waits for the ban wave; withdraw it to give another one");
        }
        if (stored.assignee() == null && role.rules().decideUnassigned() && role.has(Permission.CASES_TAKE)) {
            assign(caseId, actor, actor);
            stored = cases.lock(caseId).orElseThrow(() -> notFound(caseId));
        }
        if (!actor.equals(stored.assignee())) {
            throw new RequestException(ErrorCodes.NO_PERMISSION,
                    "Take the case first: only whoever works on a case decides it");
        }
        if (resolution == null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Choose a verdict");
        }
        if (justification == null || justification.isBlank()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Write down why you decided this way");
        }
        List<Long> securityBans = punishments.activeSecurityBans(stored.target());
        if (!securityBans.isEmpty() && !role.has(Permission.CASES_SECURITY_BAN)) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, "Your role " + role.name()
                    + " does not allow deciding cases with a security ban");
        }
        List<String> codes = reasons == null ? List.of() : reasons;
        if (resolution != Resolution.JUSTIFIED && (!codes.isEmpty() || ipBan)) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Only a justified verdict punishes");
        }
        if (resolution == Resolution.JUSTIFIED && codes.isEmpty()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "A justified verdict names at least one reason");
        }

        KnownPlayer target = players.find(stored.target()).orElseThrow();
        String text = justification.strip();
        if (resolution == Resolution.JUSTIFIED && role.secondApproval()
                && punishmentService.bansPermanently(target.id(), codes)) {
            return requestApproval(caseId, actor, role, target, codes, ipBan, text, atOnce, tellReporters);
        }
        if (resolution == Resolution.JUSTIFIED && joinsWave(codes, securityBans, atOnce)) {
            return queueForWave(caseId, actor, role, target, codes, ipBan, text, tellReporters);
        }
        return carryOut(caseId, actor, role, target, resolution, codes, ipBan, text, securityBans, tellReporters);
    }

    /**
     * Whether a justified verdict waits for the next ban wave: waves are on, one of its reasons is marked for them,
     * nobody chose to punish at once, and the player is not locked by a security ban already, which would leave
     * nothing to keep quiet.
     */
    private boolean joinsWave(List<String> codes, List<Long> securityBans, boolean atOnce) {
        return !atOnce && securityBans.isEmpty() && waveSettings.current().enabled() && waves.waits(codes);
    }

    /** Keeps a verdict for the next ban wave, after the checks its punishments would face now. */
    private Verdict queueForWave(long caseId, UUID actor, Role role, KnownPlayer target, List<String> codes,
            boolean ipBan, String text, boolean tellReporters) {
        punishmentService.checkVerdict(actor, role, target, codes, ipBan);
        waves.insert(caseId, actor, codes, ipBan, text, tellReporters);
        JsonObject details = new JsonObject();
        JsonArray reasons = new JsonArray();
        codes.forEach(reasons::add);
        details.add("reasons", reasons);
        details.addProperty("ipBan", ipBan);
        waveSettings.next().ifPresent(next -> details.addProperty("nextWave", next.toString()));
        events.add(caseId, actor, CaseEvents.WAVE_QUEUED, details);
        record(actor, "verdict_queued_for_wave", target.id(), caseId, details);
        return new Verdict(caseId, Resolution.JUSTIFIED, List.of(), List.of(), false, true);
    }

    /**
     * Carries out a verdict that waits for the ban wave, as its decider gave it and under their role as it is now:
     * for the wave, or earlier for someone allowed to punish at once.
     *
     * @param trigger who carried it out early; {@code null} for the wave
     */
    @Transactional
    public Verdict carryOutQueued(long caseId, UUID trigger) {
        StoredCase stored = cases.lock(caseId).orElseThrow(() -> notFound(caseId));
        WaveVerdicts.Queued queued = waves.find(caseId).orElseThrow(() -> new RequestException(
                ErrorCodes.INVALID_REQUEST, "No verdict waits for the ban wave in case #" + caseId));
        if (!stored.open()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Case #" + caseId + " is closed already");
        }
        Role deciderRole = staff.roleOf(queued.decidedBy()).orElseThrow(() -> new RequestException(
                ErrorCodes.INVALID_REQUEST, queued.decidedByName() + " has no staff role any more; drop the verdict "
                        + "so the case can be decided again"));
        KnownPlayer target = players.find(stored.target()).orElseThrow();
        waves.delete(caseId);
        Verdict verdict = carryOut(caseId, queued.decidedBy(), deciderRole, target, Resolution.JUSTIFIED,
                queued.reasons(), queued.ipBan(), queued.justification(), punishments.activeSecurityBans(stored.target()),
                queued.tellReporters());
        JsonObject details = new JsonObject();
        details.addProperty("decidedBy", queued.decidedByName());
        details.addProperty("early", trigger != null);
        events.add(caseId, trigger, CaseEvents.WAVE_ISSUED, details);
        if (trigger == null) {
            inbox.toPerson(queued.decidedBy(), null, "wave", caseId,
                    "The ban wave carried out your verdict in " + which(caseId, stored.target()));
        }
        if (trigger != null) {
            record(trigger, "verdict_issued_before_wave", target.id(), caseId, details);
        }
        return verdict;
    }

    /** Punishes now instead of in the wave, for someone allowed to punish at once. */
    @Transactional
    public Verdict punishBeforeWave(long caseId, UUID actor) {
        staff.require(actor, Permission.WAVES_SKIP);
        return carryOutQueued(caseId, actor);
    }

    /** The decider takes back their verdict waiting for the wave; the case stays open with them. */
    @Transactional
    public void withdrawFromWave(long caseId, UUID actor) {
        staff.require(actor, Permission.CASES_DECIDE);
        StoredCase stored = openCase(caseId);
        WaveVerdicts.Queued queued = queued(caseId);
        if (!actor.equals(queued.decidedBy())) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, "Only " + queued.decidedByName()
                    + " can withdraw their verdict; someone who manages ban waves can drop it");
        }
        waves.delete(caseId);
        events.add(caseId, actor, CaseEvents.WAVE_WITHDRAWN, null);
        record(actor, "verdict_wave_withdrawn", stored.target(), caseId, null);
    }

    /** Drops a verdict waiting for the wave, e.g. one whose decider left; the case can be decided again. */
    @Transactional
    public void dropFromWave(long caseId, UUID actor) {
        staff.require(actor, Permission.WAVES_MANAGE);
        StoredCase stored = openCase(caseId);
        WaveVerdicts.Queued queued = queued(caseId);
        waves.delete(caseId);
        JsonObject details = new JsonObject();
        details.addProperty("decidedBy", queued.decidedByName());
        events.add(caseId, actor, CaseEvents.WAVE_DROPPED, details);
        record(actor, "verdict_wave_dropped", stored.target(), caseId, details);
    }

    private WaveVerdicts.Queued queued(long caseId) {
        return waves.find(caseId).orElseThrow(() -> new RequestException(ErrorCodes.INVALID_REQUEST,
                "No verdict waits for the ban wave in case #" + caseId));
    }

    /** Keeps a verdict that bans permanently until someone else approves it, and tells those who may. */
    private Verdict requestApproval(long caseId, UUID actor, Role role, KnownPlayer target, List<String> codes,
            boolean ipBan, String text, boolean atOnce, boolean tellReporters) {
        if (!role.has(Permission.PUNISH_PERMANENT)) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, "Your role " + role.name()
                    + " does not allow this: " + Permission.PUNISH_PERMANENT.description().toLowerCase(Locale.ROOT));
        }
        int rank = role.effectiveRank();
        int approverRank = role.rules().approvedBy() == RankRule.HIGHER && rank < Integer.MAX_VALUE ? rank + 1 : rank;
        approvals.insert(caseId, actor, approverRank, codes, ipBan, text, atOnce, tellReporters);
        // Nobody has the case now; someone who may approve takes it and reviews the verdict.
        cases.awaitApproval(caseId);
        JsonObject details = new JsonObject();
        JsonArray reasons = new JsonArray();
        codes.forEach(reasons::add);
        details.add("reasons", reasons);
        details.addProperty("ipBan", ipBan);
        events.add(caseId, actor, CaseEvents.APPROVAL_REQUESTED, details);
        record(actor, "verdict_approval_requested", target.id(), caseId, details);
        alerts.send(Permission.PUNISH_PERMANENT, "alert.approval", List.of(nameOf(actor), target.name(),
                String.valueOf(caseId)), null);
        inbox.toStaff(other -> other.has(Permission.PUNISH_PERMANENT) && other.has(Permission.CASES_TAKE)
                        && other.effectiveRank() >= approverRank, actor, "approval", caseId,
                nameOf(actor) + " wants to ban " + target.name() + " permanently: case #" + caseId + " waits for a review",
                Inbox.caseLink(caseId));
        notifications.approval(caseId, target.name(), codes.stream()
                .map(code -> catalog.find(code).map(CatalogReason::name).orElse(code)).toList(), nameOf(actor), text);
        return new Verdict(caseId, Resolution.JUSTIFIED, List.of(), List.of(), true, false);
    }

    /**
     * Carries out a verdict waiting for approval, as its decider gave it. The approver may ban permanently, has at
     * least the decider's rank and is someone else. If its reasons wait for the ban wave, the approved verdict waits
     * for it next, unless its decider chose to punish at once.
     */
    @Transactional
    public Verdict approve(long caseId, UUID approver) {
        Role approverRole = staff.require(approver, Permission.PUNISH_PERMANENT);
        StoredCase stored = cases.lock(caseId).orElseThrow(() -> notFound(caseId));
        VerdictApprovals.Pending pending = waiting(stored);
        if (approver.equals(pending.requestedBy())) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, "Someone else has to approve your own verdict");
        }
        if (!approver.equals(stored.assignee())) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, "Take the case first, then review the verdict");
        }
        if (approverRole.effectiveRank() < pending.minRank()) {
            throw new RequestException(ErrorCodes.NO_PERMISSION,
                    "Approving needs at least the rank of " + pending.requestedByName());
        }
        Role deciderRole = staff.roleOf(pending.requestedBy()).orElseThrow(() -> new RequestException(
                ErrorCodes.INVALID_REQUEST, pending.requestedByName() + " has no staff role any more; decline the "
                        + "verdict so the case can be decided again"));
        KnownPlayer target = players.find(stored.target()).orElseThrow();
        approvals.delete(caseId);
        List<Long> securityBans = punishments.activeSecurityBans(stored.target());
        JsonObject details = new JsonObject();
        details.addProperty("decidedBy", pending.requestedByName());
        events.add(caseId, approver, CaseEvents.APPROVED, details);
        record(approver, "verdict_approved", target.id(), caseId, details);
        inbox.toPerson(pending.requestedBy(), approver, "approved", caseId,
                nameOf(approver) + " approved your ban in " + which(caseId, target.id()));
        if (joinsWave(pending.reasons(), securityBans, pending.atOnce())) {
            // The verdict waits for the wave as its decider's, as one that needed no approval.
            cases.backTo(caseId, pending.requestedBy());
            return queueForWave(caseId, pending.requestedBy(), deciderRole, target, pending.reasons(), pending.ipBan(),
                    pending.justification(), pending.tellReporters());
        }
        return carryOut(caseId, pending.requestedBy(), deciderRole, target, Resolution.JUSTIFIED,
                pending.reasons(), pending.ipBan(), pending.justification(), securityBans, pending.tellReporters());
    }

    /** Turns a waiting verdict down; the case stays open with its decider, who can give another one. */
    @Transactional
    public void decline(long caseId, UUID approver, String reason) {
        Role approverRole = staff.require(approver, Permission.PUNISH_PERMANENT);
        StoredCase stored = cases.lock(caseId).orElseThrow(() -> notFound(caseId));
        VerdictApprovals.Pending pending = waiting(stored);
        if (approver.equals(pending.requestedBy())) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Withdraw your own verdict instead");
        }
        if (!approver.equals(stored.assignee())) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, "Take the case first, then review the verdict");
        }
        if (approverRole.effectiveRank() < pending.minRank()) {
            throw new RequestException(ErrorCodes.NO_PERMISSION,
                    "Declining needs at least the rank of " + pending.requestedByName());
        }
        if (reason == null || reason.isBlank()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Say why, so " + pending.requestedByName()
                    + " knows what to change");
        }
        approvals.delete(caseId);
        JsonObject details = new JsonObject();
        details.addProperty("reason", reason.strip());
        events.add(caseId, approver, CaseEvents.APPROVAL_DECLINED, details);
        record(approver, "verdict_approval_declined", stored.target(), caseId, details);
        inbox.toPerson(pending.requestedBy(), approver, "declined", caseId, nameOf(approver)
                + " declined your verdict in " + which(caseId, stored.target()) + ": " + reason.strip());
        backToDecider(caseId, pending, approver);
    }

    /** The case goes back to whoever gave the verdict, for a new one; to nobody if they cannot decide any more. */
    private void backToDecider(long caseId, VerdictApprovals.Pending pending, UUID actor) {
        UUID decider = staff.roleOf(pending.requestedBy()).filter(role -> role.has(Permission.CASES_DECIDE))
                .map(role -> pending.requestedBy()).orElse(null);
        cases.backTo(caseId, decider);
        JsonObject details = new JsonObject();
        details.addProperty("assignee", decider == null ? null : pending.requestedByName());
        events.add(caseId, actor, CaseEvents.ASSIGNED, details);
    }

    /** The decider takes their waiting verdict back. */
    @Transactional
    public void withdraw(long caseId, UUID actor) {
        staff.require(actor, Permission.CASES_DECIDE);
        StoredCase stored = cases.lock(caseId).orElseThrow(() -> notFound(caseId));
        VerdictApprovals.Pending pending = waiting(stored);
        if (!actor.equals(pending.requestedBy())) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, "Only " + pending.requestedByName()
                    + " can withdraw their verdict; decline it instead");
        }
        approvals.delete(caseId);
        events.add(caseId, actor, CaseEvents.APPROVAL_WITHDRAWN, null);
        record(actor, "verdict_approval_withdrawn", stored.target(), caseId, null);
        backToDecider(caseId, pending, actor);
    }

    private VerdictApprovals.Pending waiting(StoredCase stored) {
        if (!stored.open()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Case #" + stored.id() + " is closed already");
        }
        return approvals.find(stored.id()).orElseThrow(() -> new RequestException(ErrorCodes.INVALID_REQUEST,
                "No verdict waits for approval in case #" + stored.id()));
    }

    private Verdict carryOut(long caseId, UUID actor, Role role, KnownPlayer target, Resolution resolution,
            List<String> codes, boolean ipBan, String text, List<Long> securityBans, boolean tellReporters) {
        // Punish before deciding: the reason checks may still refuse, and then the case stays open.
        List<PunishmentInfo> issued = resolution == Resolution.JUSTIFIED
                ? punishmentService.punishForVerdict(actor, role, target, codes, ipBan, text, caseId)
                : List.of();
        String liftReason = resolution == Resolution.JUSTIFIED
                ? "Replaced by the verdict of case #" + caseId
                : "Case #" + caseId + " decided: " + resolution.name().toLowerCase(Locale.ROOT);
        List<PunishmentInfo> lifted = new ArrayList<>();
        for (long id : securityBans) {
            punishments.lift(id, actor, liftReason, caseId);
            lifted.add(punishments.info(id));
        }
        // Every punishment of the verdict starts at least this late, which reopening relies on.
        Instant decidedAt = issued.stream().map(p -> Instant.ofEpochMilli(p.startsAt())).min(Instant::compareTo)
                .orElseGet(Instant::now);
        cases.close(caseId, resolution, text, actor, decidedAt);

        JsonObject details = new JsonObject();
        details.addProperty("resolution", resolution.name());
        details.addProperty("justification", text);
        details.add("punishments", ids(issued));
        details.add("lifted", ids(lifted));
        int told = resolution == Resolution.JUSTIFIED && tellReporters ? tellReporters(caseId, target, actor) : 0;
        if (told > 0) {
            details.addProperty("reportersTold", told);
        }
        events.add(caseId, actor, CaseEvents.VERDICT, details);
        details.addProperty("case", caseId);
        audit.record(actor, "case_verdict", target.id(), details);
        inbox.aboutCase(caseId, actor, "verdict", nameOf(actor) + " closed " + which(caseId, target.id()) + " as "
                + resolution.name().toLowerCase(Locale.ROOT));

        String actorName = nameOf(actor);
        if (!issued.isEmpty()) {
            publisher.issued(actorName, issued);
        }
        lifted.forEach(punishment -> publisher.revoked(actorName, punishment));
        risk.mark(target.id());
        return new Verdict(caseId, resolution, issued, lifted, false, false);
    }

    /**
     * Tells everyone who reported the player in this case that it led to action: at once if they are online, else
     * when they next join. Not the decider, who knows already.
     *
     * @return how many were told
     */
    private int tellReporters(long caseId, KnownPlayer target, UUID actor) {
        List<UUID> reporters = reports.reportersOf(caseId).stream()
                .filter(reporter -> !reporter.equals(target.id()) && !reporter.equals(actor))
                .toList();
        reporters.forEach(reporter -> notices.queue(reporter, caseId, "notice.report-justified",
                List.of(target.name())));
        return reporters.size();
    }

    /**
     * Reopens a closed case to change the verdict: the verdict's punishments are revoked and a security ban it ended
     * is back in force. Whoever decided does this within their role's correction window; others need
     * {@link Permission#CASES_CORRECT_OTHERS} and the rank their role's {@link RoleRules#correctOthers()} asks for.
     */
    @Transactional
    public Correction reopen(long caseId, UUID actor) {
        Role role = staff.requireStaff(actor);
        StoredCase stored = cases.lock(caseId).orElseThrow(() -> notFound(caseId));
        if (stored.open()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Case #" + caseId + " is open");
        }
        String denied = correctionDenied(role, actor, stored, Instant.now());
        if (denied != null) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, denied);
        }
        // Something new may have opened another case in the meantime; it joins this one again.
        Optional<Long> newer = cases.openCaseOf(stored.target());
        if (newer.isPresent()) {
            cases.mergeInto(newer.get(), caseId);
            JsonObject details = new JsonObject();
            details.addProperty("from", newer.get());
            events.add(caseId, null, CaseEvents.MERGED, details);
        }

        String reason = "Verdict of case #" + caseId + " corrected";
        List<PunishmentInfo> revoked = new ArrayList<>();
        for (long id : punishments.issuedByVerdict(caseId, stored.decidedAt())) {
            punishments.revoke(id, actor, reason);
            revoked.add(punishments.info(id));
        }
        List<PunishmentInfo> restored = punishments.restoreLiftedBy(caseId).stream().map(punishments::info).toList();
        cases.reopen(caseId);
        // Reporters who have not heard yet do not hear about a verdict that is being changed.
        notices.withdraw(caseId);

        JsonObject details = new JsonObject();
        details.addProperty("previous", stored.resolution().name());
        details.add("revoked", ids(revoked));
        details.add("restored", ids(restored));
        events.add(caseId, actor, CaseEvents.REOPENED, details);
        details.addProperty("case", caseId);
        audit.record(actor, "case_reopened", stored.target(), details);
        inbox.aboutCase(caseId, actor, "reopened", nameOf(actor) + " reopened " + which(caseId, stored.target())
                + " to change the verdict");

        String actorName = nameOf(actor);
        revoked.forEach(punishment -> publisher.revoked(actorName, punishment));
        restored.forEach(publisher::restored);
        risk.mark(stored.target());
        return new Correction(caseId, revoked, restored);
    }

    private void record(UUID actor, String action, UUID target, long caseId, JsonObject extra) {
        JsonObject details = extra == null ? new JsonObject() : extra.deepCopy();
        details.addProperty("case", caseId);
        audit.record(actor, action, target, details);
    }

    private StoredCase openCase(long caseId) {
        StoredCase stored = cases.find(caseId).orElseThrow(() -> notFound(caseId));
        if (!stored.open()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Case #" + caseId + " is closed");
        }
        return stored;
    }

    private static RequestException notFound(long caseId) {
        return new RequestException(ErrorCodes.NOT_FOUND, "There is no case #" + caseId);
    }

    /** "case #12 (BlazeRunner_07)", for the bell. */
    private String which(long caseId, UUID target) {
        return "case #" + caseId + " (" + nameOf(target) + ")";
    }

    private String nameOf(UUID player) {
        return players.find(player).map(KnownPlayer::name).orElse("?");
    }

    private static JsonArray ids(List<PunishmentInfo> punishments) {
        JsonArray array = new JsonArray();
        punishments.forEach(punishment -> array.add(punishment.id()));
        return array;
    }
}
