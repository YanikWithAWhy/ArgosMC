package dev.argos.core.cases;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.cases.CaseRepository.StoredCase;
import dev.argos.core.connections.RequestException;
import dev.argos.core.players.KnownPlayer;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.punishments.PunishmentPublisher;
import dev.argos.core.punishments.PunishmentRepository;
import dev.argos.core.punishments.PunishmentService;
import dev.argos.core.risk.RiskQueue;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.Role;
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
 * mind within five minutes: reopening takes the verdict's punishments back and restores the security ban.
 */
@Service
public class CaseService {

    public static final Duration CORRECTION_WINDOW = PunishmentService.CORRECTION_WINDOW;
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

    CaseService(CaseRepository cases, CaseEvents events, PunishmentService punishmentService,
            PunishmentRepository punishments, PunishmentPublisher publisher, PlayerDirectory players,
            StaffDirectory staff, AuditLog audit, RiskQueue risk) {
        this.cases = cases;
        this.events = events;
        this.punishmentService = punishmentService;
        this.punishments = punishments;
        this.publisher = publisher;
        this.players = players;
        this.staff = staff;
        this.audit = audit;
        this.risk = risk;
    }

    public record Verdict(long caseId, Resolution resolution, List<PunishmentInfo> issued, List<PunishmentInfo> lifted) {
    }

    public record Correction(long caseId, List<PunishmentInfo> revoked, List<PunishmentInfo> restored) {
    }

    /** Opens a case from the Console, or returns the player's open one. */
    @Transactional
    public long open(UUID actor, UUID target) {
        staff.require(actor, Permission.CASES_WORK);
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
     * Staff who work on cases take a case or give it back. Handing a case to someone else, or taking over someone
     * else's case, needs {@link Permission#CASES_ASSIGN}; cases only go to staff of the same or a lower rank who
     * may work on cases.
     *
     * @param assignee {@code null} to leave the case unassigned
     */
    @Transactional
    public void assign(long caseId, UUID actor, UUID assignee) {
        Role role = staff.require(actor, Permission.CASES_WORK);
        StoredCase stored = openCase(caseId);
        boolean self = assignee == null ? actor.equals(stored.assignee()) : actor.equals(assignee);
        boolean someoneElses = stored.assignee() != null && !stored.assignee().equals(actor);
        if ((!self || someoneElses) && !role.has(Permission.CASES_ASSIGN)) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, someoneElses
                    ? nameOf(stored.assignee()) + " has this case. Staff allowed to hand cases over can take it over"
                    : "Your role " + role.name() + " does not allow handing cases to others");
        }
        if (assignee != null && !assignee.equals(actor)) {
            Role theirs = staff.roleOf(assignee).filter(other -> other.has(Permission.CASES_WORK))
                    .orElseThrow(() -> new RequestException(ErrorCodes.INVALID_REQUEST,
                            "Cases go to staff who may work on cases"));
            if (theirs.outranks(role)) {
                throw new RequestException(ErrorCodes.NO_PERMISSION, "Cases go to staff of your rank or below");
            }
        }
        cases.assign(caseId, assignee);
        JsonObject details = new JsonObject();
        details.addProperty("assignee", assignee == null ? null : nameOf(assignee));
        events.add(caseId, actor, CaseEvents.ASSIGNED, details);
        record(actor, "case_assigned", stored.target(), caseId, details);
    }

    /** Resumes a waiting case. */
    @Transactional
    public void resume(long caseId, UUID actor) {
        staff.require(actor, Permission.CASES_WORK);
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
        staff.require(actor, Permission.CASES_WORK);
        StoredCase stored = openCase(caseId);
        if (waitingFor == null || waitingFor.isBlank()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Say what the case waits for");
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
        Role role = staff.require(actor, Permission.CASES_WORK);
        StoredCase stored = cases.lock(caseId).orElseThrow(() -> notFound(caseId));
        if (!stored.open()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Case #" + caseId + " is closed already");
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
        events.add(caseId, actor, CaseEvents.VERDICT, details);
        details.addProperty("case", caseId);
        audit.record(actor, "case_verdict", target.id(), details);

        String actorName = nameOf(actor);
        if (!issued.isEmpty()) {
            publisher.issued(actorName, issued);
        }
        lifted.forEach(punishment -> publisher.revoked(actorName, punishment));
        risk.mark(target.id());
        return new Verdict(caseId, resolution, issued, lifted);
    }

    /**
     * Reopens a case its decider closed less than five minutes ago, to change the verdict: the verdict's
     * punishments are revoked and a security ban it ended is back in force.
     */
    @Transactional
    public Correction reopen(long caseId, UUID actor) {
        staff.require(actor, Permission.CASES_WORK);
        StoredCase stored = cases.lock(caseId).orElseThrow(() -> notFound(caseId));
        if (stored.open()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Case #" + caseId + " is open");
        }
        if (!actor.equals(stored.decidedBy())) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, "Only whoever decided a case may reopen it");
        }
        if (stored.decidedAt() == null || Instant.now().isAfter(stored.decidedAt().plus(CORRECTION_WINDOW))) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, "A verdict can only be changed within "
                    + CORRECTION_WINDOW.toMinutes() + " minutes; revoke its punishments instead");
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

        JsonObject details = new JsonObject();
        details.addProperty("previous", stored.resolution().name());
        details.add("revoked", ids(revoked));
        details.add("restored", ids(restored));
        events.add(caseId, actor, CaseEvents.REOPENED, details);
        details.addProperty("case", caseId);
        audit.record(actor, "case_reopened", stored.target(), details);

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

    private String nameOf(UUID player) {
        return players.find(player).map(KnownPlayer::name).orElse("?");
    }

    private static JsonArray ids(List<PunishmentInfo> punishments) {
        JsonArray array = new JsonArray();
        punishments.forEach(punishment -> array.add(punishment.id()));
        return array;
    }
}
