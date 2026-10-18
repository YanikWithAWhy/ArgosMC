package dev.argos.core.punishments;

import com.google.gson.JsonObject;
import dev.argos.core.CoreProperties;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.cases.CaseRepository;
import dev.argos.core.connections.RequestException;
import dev.argos.core.players.KnownPlayer;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.players.SessionRepository;
import dev.argos.core.punishments.PunishmentRepository.NewPunishment;
import dev.argos.core.punishments.PunishmentRepository.StoredPunishment;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.StaffRole;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.KickRequest;
import dev.argos.protocol.rpc.PunishRequest;
import dev.argos.protocol.rpc.PunishmentInfo;
import dev.argos.protocol.rpc.QuickMuteRequest;
import dev.argos.protocol.rpc.RevokeRequest;
import dev.argos.protocol.rpc.SecurityBanRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Issues and revokes punishments and enforces who may do what. Servers only pass requests on; every rule is
 * checked here.
 */
@Service
public class PunishmentService {

    /** How long staff may take back their own punishment, e.g. after picking the wrong reason. */
    static final Duration CORRECTION_WINDOW = Duration.ofMinutes(5);
    static final int MAX_QUICK_MUTE_MINUTES = 60;

    private final PunishmentRepository punishments;
    private final PunishmentCatalog catalog;
    private final PlayerDirectory players;
    private final StaffDirectory staff;
    private final SessionRepository sessions;
    private final CaseRepository cases;
    private final OnlinePlayers online;
    private final AuditLog audit;
    private final CoreProperties.DurationCombination combination;

    PunishmentService(PunishmentRepository punishments, PunishmentCatalog catalog, PlayerDirectory players,
            StaffDirectory staff, SessionRepository sessions, CaseRepository cases, OnlinePlayers online,
            AuditLog audit, CoreProperties properties) {
        this.punishments = punishments;
        this.catalog = catalog;
        this.players = players;
        this.staff = staff;
        this.sessions = sessions;
        this.cases = cases;
        this.online = online;
        this.audit = audit;
        this.combination = properties.punishments().combine();
    }

    /**
     * Punishes for one or more catalogue reasons. Every reason escalates on its own, by how often the player was
     * punished for it before. Reasons of the same kind become one punishment whose durations are combined; a
     * single permanent level makes it permanent.
     */
    @Transactional
    public List<PunishmentInfo> punish(PunishRequest request) {
        StaffRole actorRole = staff.require(request.actor(), StaffRole.MODERATOR);
        KnownPlayer target = players.require(request.target());
        protect(target, request.actor(), actorRole);
        String justification = requireText(request.justification(), "a justification");
        Map<CatalogReason.Kind, List<CatalogReason>> byKind = reasonsByKind(request.reasons());
        if (request.ipBan()) {
            requireRole(actorRole, StaffRole.SENIOR_MODERATOR, "IP bans");
            if (!byKind.containsKey(CatalogReason.Kind.BAN)) {
                throw new RequestException(ErrorCodes.INVALID_REQUEST, "An IP ban needs at least one ban reason");
            }
        }

        Instant now = Instant.now();
        Long caseId = cases.openCaseOf(target.id()).orElse(null);
        List<PunishmentInfo> issued = new ArrayList<>();
        for (Map.Entry<CatalogReason.Kind, List<CatalogReason>> entry : byKind.entrySet()) {
            CatalogReason.Kind kind = entry.getKey();
            List<CatalogReason> reasons = entry.getValue();
            List<Integer> levels = reasons.stream()
                    .map(reason -> punishments.previousOffences(target.id(), reason.id()))
                    .toList();
            Optional<Duration> duration = combine(reasons, levels);
            if (kind == CatalogReason.Kind.BAN && duration.isEmpty()) {
                requireRole(actorRole, StaffRole.SENIOR_MODERATOR, "Permanent bans");
            }
            PunishmentType type = switch (kind) {
                case BAN -> request.ipBan() ? PunishmentType.IP_BAN : PunishmentType.BAN;
                case MUTE -> PunishmentType.MUTE;
                case WARN -> PunishmentType.WARN;
            };
            Long ipHashId = type == PunishmentType.IP_BAN
                    ? sessions.latestIpHashId(target.id()).orElseThrow(() -> new RequestException(
                            ErrorCodes.INVALID_REQUEST, "No IP address is known for " + target.name()))
                    : null;
            Instant endsAt = kind == CatalogReason.Kind.WARN ? now : duration.map(now::plus).orElse(null);
            long id = punishments.insert(new NewPunishment(target.id(), type,
                    reasons.stream().map(CatalogReason::id).toList(), levels, justification, ipHashId,
                    request.actor(), actorRole, caseId, now, endsAt));
            issued.add(punishments.info(id));
        }
        record(request.actor(), "punish", target.id(), issued);
        return issued;
    }

    /** Locks the account until the case is decided. Never issued automatically. */
    @Transactional
    public PunishmentInfo securityBan(SecurityBanRequest request) {
        StaffRole actorRole = staff.require(request.actor(), StaffRole.SENIOR_MODERATOR);
        KnownPlayer target = players.require(request.target());
        protect(target, request.actor(), actorRole);
        String justification = requireText(request.justification(), "a justification");
        long caseId = cases.openOrCreate(target.id());
        long id = punishments.insert(new NewPunishment(target.id(), PunishmentType.SECURITY_BAN, List.of(), List.of(),
                justification, null, request.actor(), actorRole, caseId, Instant.now(), null));
        PunishmentInfo info = punishments.info(id);
        record(request.actor(), "security_ban", target.id(), List.of(info));
        return info;
    }

    @Transactional
    public PunishmentInfo kick(KickRequest request) {
        StaffRole actorRole = staff.require(request.actor(), StaffRole.MODERATOR);
        KnownPlayer target = players.require(request.target());
        protect(target, request.actor(), actorRole);
        String justification = requireText(request.justification(), "a justification");
        if (!online.isOnline(target.id())) {
            throw new RequestException(ErrorCodes.NOT_FOUND, target.name() + " is not online");
        }
        Instant now = Instant.now();
        long id = punishments.insert(new NewPunishment(target.id(), PunishmentType.KICK, List.of(), List.of(),
                justification, null, request.actor(), actorRole, cases.openCaseOf(target.id()).orElse(null), now, now));
        PunishmentInfo info = punishments.info(id);
        record(request.actor(), "kick", target.id(), List.of(info));
        return info;
    }

    /** Immediate mute of at most an hour, e.g. against a spam wave. */
    @Transactional
    public PunishmentInfo quickMute(QuickMuteRequest request) {
        StaffRole actorRole = staff.require(request.actor(), StaffRole.MODERATOR);
        if (request.minutes() < 1 || request.minutes() > MAX_QUICK_MUTE_MINUTES) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST,
                    "A quick mute lasts 1 to " + MAX_QUICK_MUTE_MINUTES + " minutes");
        }
        KnownPlayer target = players.require(request.target());
        protect(target, request.actor(), actorRole);
        String justification = requireText(request.justification(), "a justification");
        Instant now = Instant.now();
        long id = punishments.insert(new NewPunishment(target.id(), PunishmentType.MUTE, List.of(), List.of(),
                justification, null, request.actor(), actorRole, cases.openCaseOf(target.id()).orElse(null), now,
                now.plus(Duration.ofMinutes(request.minutes()))));
        PunishmentInfo info = punishments.info(id);
        record(request.actor(), "quick_mute", target.id(), List.of(info));
        return info;
    }

    /**
     * Revokes a punishment. Only someone at least one level above the issuer may do so: Senior-Moderators revoke
     * what Moderators issued, Admins what Senior-Moderators issued, and punishments by Admins or Senior-Admins
     * need another Admin or Senior-Admin. Within {@link #CORRECTION_WINDOW} staff may also revoke their own.
     */
    @Transactional
    public PunishmentInfo revoke(RevokeRequest request) {
        StaffRole actorRole = staff.require(request.actor(), StaffRole.MODERATOR);
        String reason = requireText(request.reason(), "a reason");
        StoredPunishment punishment = punishments.find(request.punishmentId()).orElseThrow(() -> new RequestException(
                ErrorCodes.NOT_FOUND, "There is no punishment #" + request.punishmentId()));
        if (punishment.revokedAt() != null) {
            throw new RequestException(ErrorCodes.ALREADY_REVOKED, "Punishment #" + punishment.id() + " is already revoked");
        }
        if (punishment.type() == PunishmentType.KICK) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "A kick cannot be revoked");
        }
        if (!mayRevoke(request.actor(), actorRole, punishment, Instant.now())) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, revokeDeniedMessage(punishment));
        }
        punishments.revoke(punishment.id(), request.actor(), reason);
        PunishmentInfo info = punishments.info(punishment.id());
        record(request.actor(), "revoke", punishment.target(), List.of(info));
        return info;
    }

    static boolean mayRevoke(UUID actor, StaffRole actorRole, StoredPunishment punishment, Instant now) {
        boolean own = actor.equals(punishment.issuedBy());
        if (own && !Duration.between(punishment.startsAt(), now).minus(CORRECTION_WINDOW).isPositive()) {
            return true;
        }
        if (punishment.type() == PunishmentType.SECURITY_BAN) {
            return actorRole.atLeast(StaffRole.SENIOR_MODERATOR);
        }
        StaffRole issuer = punishment.issuerRole();
        if (issuer == null || issuer.atLeast(StaffRole.ADMIN)) {
            return actorRole.atLeast(StaffRole.ADMIN) && !own;
        }
        if (issuer == StaffRole.SENIOR_MODERATOR) {
            return actorRole.atLeast(StaffRole.ADMIN);
        }
        return actorRole.atLeast(StaffRole.SENIOR_MODERATOR);
    }

    private static String revokeDeniedMessage(StoredPunishment punishment) {
        StaffRole issuer = punishment.issuerRole();
        if (punishment.type() == PunishmentType.SECURITY_BAN) {
            return "Security bans are lifted by Senior Moderators or higher";
        }
        if (issuer == null || issuer.atLeast(StaffRole.ADMIN)) {
            return "Punishments by Admins are revoked by another Admin or a Senior Admin";
        }
        return "Punishments by a " + issuer + " can only be revoked by a higher role";
    }

    private Optional<Duration> combine(List<CatalogReason> reasons, List<Integer> levels) {
        Duration total = Duration.ZERO;
        for (int i = 0; i < reasons.size(); i++) {
            Optional<Duration> duration = reasons.get(i).duration(levels.get(i));
            if (duration.isEmpty()) {
                return Optional.empty();
            }
            total = switch (combination) {
                case SUM -> total.plus(duration.get());
                case LONGEST -> duration.get().compareTo(total) > 0 ? duration.get() : total;
            };
        }
        return Optional.of(total);
    }

    private Map<CatalogReason.Kind, List<CatalogReason>> reasonsByKind(List<String> codes) {
        if (codes == null || codes.isEmpty()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Name at least one reason from the catalogue");
        }
        Map<CatalogReason.Kind, List<CatalogReason>> byKind = new LinkedHashMap<>();
        codes.stream().map(String::trim).distinct().forEach(code -> {
            CatalogReason reason = catalog.find(code).orElseThrow(() -> new RequestException(
                    ErrorCodes.UNKNOWN_REASON, "There is no reason '" + code + "' in the catalogue"));
            byKind.computeIfAbsent(reason.kind(), kind -> new ArrayList<>()).add(reason);
        });
        return byKind;
    }

    /** Staff can only be punished by a higher role, and nobody punishes themselves. */
    private void protect(KnownPlayer target, UUID actor, StaffRole actorRole) {
        if (target.id().equals(actor)) {
            throw new RequestException(ErrorCodes.TARGET_PROTECTED, "You cannot punish yourself");
        }
        staff.roleOf(target.id()).filter(role -> role.atLeast(actorRole)).ifPresent(role -> {
            throw new RequestException(ErrorCodes.TARGET_PROTECTED,
                    target.name() + " is " + role + " and can only be punished by a higher role");
        });
    }

    private static void requireRole(StaffRole actorRole, StaffRole needed, String what) {
        if (!actorRole.atLeast(needed)) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, what + " need the role " + needed + " or higher");
        }
    }

    private static String requireText(String text, String what) {
        if (text == null || text.isBlank()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Give " + what);
        }
        return text.trim();
    }

    private void record(UUID actor, String action, UUID target, List<PunishmentInfo> punishments) {
        JsonObject details = new JsonObject();
        details.addProperty("punishments", punishments.stream().map(p -> "#" + p.id() + " " + p.type()).toList().toString());
        audit.record(actor, action, target, details);
    }
}
