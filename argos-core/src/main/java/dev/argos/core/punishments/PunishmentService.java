package dev.argos.core.punishments;

import com.google.gson.JsonObject;
import dev.argos.core.CoreProperties;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.cases.CaseOrigin;
import dev.argos.core.cases.CaseRepository;
import dev.argos.core.connections.RequestException;
import dev.argos.core.notify.Notifications;
import dev.argos.core.players.KnownPlayer;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.players.SessionRepository;
import dev.argos.core.punishments.PunishmentRepository.NewPunishment;
import dev.argos.core.punishments.PunishmentRepository.StoredPunishment;
import dev.argos.core.risk.RiskQueue;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.RankRule;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.protocol.PunishmentType;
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
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Issues and revokes punishments and enforces who may do what. Servers and the Console only pass requests on;
 * every rule is checked here.
 */
@Service
public class PunishmentService {

    /** How long staff may take back their own punishment, e.g. after picking the wrong reason. */
    public static final Duration CORRECTION_WINDOW = Duration.ofMinutes(5);
    static final int MAX_QUICK_MUTE_MINUTES = 60;

    private final PunishmentRepository punishments;
    private final PunishmentCatalog catalog;
    private final PlayerDirectory players;
    private final StaffDirectory staff;
    private final SessionRepository sessions;
    private final CaseRepository cases;
    private final OnlinePlayers online;
    private final AuditLog audit;
    private final InGamePolicy inGame;
    private final RiskQueue risk;
    private final Notifications notifications;
    private final CoreProperties.DurationCombination combination;

    PunishmentService(PunishmentRepository punishments, PunishmentCatalog catalog, PlayerDirectory players,
            StaffDirectory staff, SessionRepository sessions, CaseRepository cases, OnlinePlayers online,
            AuditLog audit, InGamePolicy inGame, RiskQueue risk, Notifications notifications,
            CoreProperties properties) {
        this.punishments = punishments;
        this.catalog = catalog;
        this.players = players;
        this.staff = staff;
        this.sessions = sessions;
        this.cases = cases;
        this.online = online;
        this.audit = audit;
        this.inGame = inGame;
        this.risk = risk;
        this.notifications = notifications;
        this.combination = properties.punishments().combine();
    }

    /**
     * {@code /punish} in game. Only allowed while the emergency mode is on or where the proxy's config allows it;
     * otherwise punishments are the verdicts of cases in the Console.
     */
    @Transactional
    public List<PunishmentInfo> punish(PunishRequest request) {
        Role actorRole = staff.require(request.actor(), Permission.PUNISH_IN_GAME);
        PunishmentSource source = inGame.commandSource().orElseThrow(() -> new RequestException(ErrorCodes.CONSOLE_ONLY,
                "Punishments are issued in the Console. In game, use /securityban, /kick or /mute"));
        KnownPlayer target = players.require(request.target());
        List<PunishmentInfo> issued = issue(request.actor(), actorRole, target, request.reasons(), request.ipBan(),
                request.justification(), source, cases.openCaseOf(target.id()).orElse(null));
        record(request.actor(), "punish", target.id(), issued);
        return issued;
    }

    /**
     * Punishes as the verdict of a case. The caller has checked the case; the rules for reasons, roles and
     * protected targets apply here as for every punishment.
     */
    @Transactional
    public List<PunishmentInfo> punishForVerdict(UUID actor, Role actorRole, KnownPlayer target,
            List<String> reasons, boolean ipBan, String justification, long caseId) {
        return issue(actor, actorRole, target, reasons, ipBan, justification, PunishmentSource.CONSOLE, caseId);
    }

    /**
     * Every reason escalates on its own, by how often the player was punished for it before, and its level says
     * what follows: a warning, a mute or a ban. Levels of the same kind become one punishment whose durations are
     * combined; a single permanent level makes it permanent.
     */
    private List<PunishmentInfo> issue(UUID actor, Role actorRole, KnownPlayer target, List<String> codes,
            boolean ipBan, String justificationText, PunishmentSource source, Long caseId) {
        String justification = requireText(justificationText, "a justification");
        Map<CatalogReason.Kind, List<Offence>> byKind = checked(actor, actorRole, target, codes, ipBan, source);
        return store(target, byKind, ipBan, justification, actor, actorRole, source, caseId);
    }

    /**
     * Runs the checks a verdict's punishments would face now, without issuing anything: for a verdict that waits for
     * the ban wave, so a wrong one is refused while its decider is still there.
     */
    @Transactional(readOnly = true)
    public void checkVerdict(UUID actor, Role actorRole, KnownPlayer target, List<String> codes, boolean ipBan) {
        checked(actor, actorRole, target, codes, ipBan, PunishmentSource.CONSOLE);
        if (ipBan && sessions.latestIpHashId(target.id()).isEmpty()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "No IP address is known for " + target.name());
        }
    }

    private Map<CatalogReason.Kind, List<Offence>> checked(UUID actor, Role actorRole, KnownPlayer target,
            List<String> codes, boolean ipBan, PunishmentSource source) {
        protect(target, actor, actorRole);
        Map<CatalogReason.Kind, List<Offence>> byKind = offencesByKind(target, codes);
        if (ipBan) {
            requirePermission(actorRole, Permission.PUNISH_IP);
            if (!byKind.containsKey(CatalogReason.Kind.BAN)) {
                throw new RequestException(ErrorCodes.INVALID_REQUEST, "An IP ban needs at least one ban reason");
            }
        }

        for (Map.Entry<CatalogReason.Kind, List<Offence>> entry : byKind.entrySet()) {
            if (entry.getKey() == CatalogReason.Kind.BAN && combine(entry.getValue()).isEmpty()) {
                requirePermission(actorRole, Permission.PUNISH_PERMANENT);
                if (actorRole.secondApproval() && source != PunishmentSource.CONSOLE) {
                    // In game nobody can approve it; the Console's verdicts wait for approval in CaseService.
                    throw new RequestException(ErrorCodes.NO_PERMISSION, "Permanent bans by your role need a second "
                            + "approval; decide the case in the Console");
                }
            }
        }
        return byKind;
    }

    /**
     * Punishes as Panoptes, the automatic rules for what players write: for one catalogue reason, escalating like
     * any other punishment, with no issuer. Staff are never punished automatically; for them nothing happens.
     */
    @Transactional
    public List<PunishmentInfo> punishAutomatically(KnownPlayer target, String reasonCode, String justification,
            long caseId) {
        if (staff.roleOf(target.id()).isPresent()) {
            return List.of();
        }
        return store(target, offencesByKind(target, List.of(reasonCode)), false, justification, null, null,
                PunishmentSource.PANOPTES, caseId);
    }

    private List<PunishmentInfo> store(KnownPlayer target, Map<CatalogReason.Kind, List<Offence>> byKind, boolean ipBan,
            String justification, UUID actor, Role actorRole, PunishmentSource source, Long caseId) {
        Instant now = Instant.now();
        List<PunishmentInfo> issued = new ArrayList<>();
        for (Map.Entry<CatalogReason.Kind, List<Offence>> entry : byKind.entrySet()) {
            CatalogReason.Kind kind = entry.getKey();
            List<Offence> offences = entry.getValue();
            Optional<Duration> duration = combine(offences);
            PunishmentType type = switch (kind) {
                case BAN -> ipBan ? PunishmentType.IP_BAN : PunishmentType.BAN;
                case MUTE -> PunishmentType.MUTE;
                case WARN -> PunishmentType.WARN;
            };
            Long ipHashId = type == PunishmentType.IP_BAN
                    ? sessions.latestIpHashId(target.id()).orElseThrow(() -> new RequestException(
                            ErrorCodes.INVALID_REQUEST, "No IP address is known for " + target.name()))
                    : null;
            Instant endsAt = kind == CatalogReason.Kind.WARN ? now : duration.map(now::plus).orElse(null);
            long id = punishments.insert(new NewPunishment(target.id(), type,
                    offences.stream().map(offence -> offence.reason().id()).toList(),
                    offences.stream().map(Offence::number).toList(), justification, ipHashId, actor, actorRole, source,
                    caseId, now, endsAt));
            issued.add(punishments.info(id));
        }
        risk.mark(target.id());
        return issued;
    }

    /**
     * What punishing for these reasons would do right now, without doing it: one entry per resulting punishment.
     *
     * @param length empty for a permanent one
     */
    public record Preview(CatalogReason.Kind kind, Optional<Duration> length, List<String> reasons, List<Integer> offences) {
    }

    /** Whether punishing for these reasons would ban the player permanently, by how often they offended before. */
    @Transactional(readOnly = true)
    public boolean bansPermanently(UUID target, List<String> codes) {
        return preview(target, codes).stream()
                .anyMatch(item -> item.kind() == CatalogReason.Kind.BAN && item.length().isEmpty());
    }

    @Transactional(readOnly = true)
    public List<Preview> preview(UUID target, List<String> codes) {
        KnownPlayer player = players.find(target).orElseThrow(() -> new RequestException(ErrorCodes.UNKNOWN_PLAYER,
                "This player has never been on the network"));
        return offencesByKind(player, codes).entrySet().stream()
                .map(entry -> new Preview(entry.getKey(), combine(entry.getValue()),
                        entry.getValue().stream().map(offence -> offence.reason().name()).toList(),
                        entry.getValue().stream().map(offence -> offence.number() + 1).toList()))
                .toList();
    }

    /** Locks the account until the case is decided. Never issued automatically. */
    @Transactional
    public PunishmentInfo securityBan(SecurityBanRequest request) {
        return securityBan(request, PunishmentSource.INGAME);
    }

    /** From the Console, which knows the player's id rather than a typed name. */
    @Transactional
    public PunishmentInfo securityBan(UUID actor, UUID targetId, String justificationText, PunishmentSource source) {
        Role actorRole = staff.require(actor, Permission.PUNISH_SECURITY_BAN);
        KnownPlayer target = players.find(targetId).orElseThrow(() -> new RequestException(ErrorCodes.UNKNOWN_PLAYER,
                "This player has never been on the network"));
        return securityBan(actor, actorRole, target, justificationText, source);
    }

    private PunishmentInfo securityBan(SecurityBanRequest request, PunishmentSource source) {
        Role actorRole = staff.require(request.actor(), Permission.PUNISH_SECURITY_BAN);
        return securityBan(request.actor(), actorRole, players.require(request.target()), request.justification(),
                source);
    }

    private PunishmentInfo securityBan(UUID actor, Role actorRole, KnownPlayer target, String justificationText,
            PunishmentSource source) {
        protect(target, actor, actorRole);
        String justification = requireText(justificationText, "a justification");
        if (!punishments.activeSecurityBans(target.id()).isEmpty()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, target.name() + " is locked by a security ban already");
        }
        long caseId = cases.openOrCreate(target.id(), CaseOrigin.SECURITY_BAN);
        long id = punishments.insert(new NewPunishment(target.id(), PunishmentType.SECURITY_BAN, List.of(), List.of(),
                justification, null, actor, actorRole, source, caseId, Instant.now(), null));
        PunishmentInfo info = punishments.info(id);
        risk.mark(target.id());
        record(actor, "security_ban", target.id(), List.of(info));
        notifications.securityBan(caseId, target.name(), players.find(actor).map(KnownPlayer::name).orElse("?"),
                justification);
        return info;
    }

    @Transactional
    public PunishmentInfo kick(KickRequest request) {
        Role actorRole = staff.require(request.actor(), Permission.PUNISH_KICK);
        KnownPlayer target = players.require(request.target());
        protect(target, request.actor(), actorRole);
        String justification = requireText(request.justification(), "a justification");
        if (!online.isOnline(target.id())) {
            throw new RequestException(ErrorCodes.NOT_FOUND, target.name() + " is not online");
        }
        Instant now = Instant.now();
        long id = punishments.insert(new NewPunishment(target.id(), PunishmentType.KICK, List.of(), List.of(),
                justification, null, request.actor(), actorRole, PunishmentSource.INGAME,
                cases.openCaseOf(target.id()).orElse(null), now, now));
        PunishmentInfo info = punishments.info(id);
        record(request.actor(), "kick", target.id(), List.of(info));
        return info;
    }

    /**
     * A kick or a mute of at most an hour by Panoptes, with no issuer; the player sees the justification as the
     * reason. Staff are never kicked or muted this way, and only an online player is kicked.
     *
     * @param duration of a mute; {@code null} for a kick
     * @return what was issued, if anything
     */
    @Transactional
    public Optional<PunishmentInfo> immediateAutomatically(KnownPlayer target, PunishmentType type, Duration duration,
            String justification) {
        if (staff.roleOf(target.id()).isPresent() || type == PunishmentType.KICK && !online.isOnline(target.id())) {
            return Optional.empty();
        }
        Instant now = Instant.now();
        Instant ends = type == PunishmentType.KICK ? now : now.plus(duration);
        long id = punishments.insert(new NewPunishment(target.id(), type, List.of(), List.of(), justification, null,
                null, null, PunishmentSource.PANOPTES, cases.openCaseOf(target.id()).orElse(null), now, ends));
        return Optional.of(punishments.info(id));
    }

    /** Immediate mute of at most an hour, e.g. against a spam wave. */
    @Transactional
    public PunishmentInfo quickMute(QuickMuteRequest request) {
        Role actorRole = staff.require(request.actor(), Permission.PUNISH_MUTE);
        if (request.minutes() < 1 || request.minutes() > MAX_QUICK_MUTE_MINUTES) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST,
                    "A quick mute lasts 1 to " + MAX_QUICK_MUTE_MINUTES + " minutes");
        }
        KnownPlayer target = players.require(request.target());
        protect(target, request.actor(), actorRole);
        String justification = requireText(request.justification(), "a justification");
        Instant now = Instant.now();
        long id = punishments.insert(new NewPunishment(target.id(), PunishmentType.MUTE, List.of(), List.of(),
                justification, null, request.actor(), actorRole, PunishmentSource.INGAME,
                cases.openCaseOf(target.id()).orElse(null), now, now.plus(Duration.ofMinutes(request.minutes()))));
        PunishmentInfo info = punishments.info(id);
        record(request.actor(), "quick_mute", target.id(), List.of(info));
        return info;
    }

    /**
     * Revokes a punishment. Within {@link #CORRECTION_WINDOW} staff may take back their own; after that, revoking
     * needs a higher rank than the issuer's ({@link Permission#PUNISH_REVOKE}) or the right to revoke anyone's
     * ({@link Permission#PUNISH_REVOKE_ANY}), and never one's own. Security bans are lifted with
     * {@link Permission#PUNISH_SECURITY_BAN}.
     */
    @Transactional
    public PunishmentInfo revoke(RevokeRequest request) {
        Role actorRole = staff.requireStaff(request.actor());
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
        risk.mark(punishment.target());
        record(request.actor(), "revoke", punishment.target(), List.of(info));
        return info;
    }

    /**
     * Own punishments within the role's correction window; security bans with the permission to issue them; own ones
     * later where the role's rules allow it; others' with {@link Permission#PUNISH_REVOKE_ANY}, or with
     * {@link Permission#PUNISH_REVOKE} and the rank the role's {@link dev.argos.core.staff.RoleRules#revoke()} asks for.
     */
    public static boolean mayRevoke(UUID actor, Role actorRole, StoredPunishment punishment, Instant now) {
        boolean own = actor.equals(punishment.issuedBy());
        Duration window = actorRole.rules().correctionWindow();
        if (own && !Duration.between(punishment.startsAt(), now).minus(window).isPositive()) {
            return true;
        }
        if (punishment.type() == PunishmentType.SECURITY_BAN) {
            return actorRole.has(Permission.PUNISH_SECURITY_BAN);
        }
        boolean mayRevoke = actorRole.has(Permission.PUNISH_REVOKE) || actorRole.has(Permission.PUNISH_REVOKE_ANY);
        if (own) {
            return actorRole.rules().revokeOwnAnytime() && mayRevoke;
        }
        if (actorRole.has(Permission.PUNISH_REVOKE_ANY)) {
            return true;
        }
        return actorRole.has(Permission.PUNISH_REVOKE) && punishment.issuerRank() != null
                && actorRole.rules().revoke().allows(actorRole.effectiveRank(), punishment.issuerRank());
    }

    private static String revokeDeniedMessage(StoredPunishment punishment) {
        if (punishment.type() == PunishmentType.SECURITY_BAN) {
            return "Lifting security bans needs the permission to issue them";
        }
        return "Punishments are revoked by a higher rank than the issuer's, or by staff allowed to revoke any";
    }

    /** One reason as it applies to this player: their how-many-th offence, and the level that brings. */
    private record Offence(CatalogReason reason, int number, CatalogReason.Level level) {
    }

    private Optional<Duration> combine(List<Offence> offences) {
        Duration total = Duration.ZERO;
        for (Offence offence : offences) {
            Optional<Duration> duration = offence.level().length();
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

    private Map<CatalogReason.Kind, List<Offence>> offencesByKind(KnownPlayer target, List<String> codes) {
        if (codes == null || codes.isEmpty()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Name at least one reason from the catalogue");
        }
        Map<CatalogReason.Kind, List<Offence>> byKind = new LinkedHashMap<>();
        codes.stream().map(String::trim).distinct().forEach(code -> {
            CatalogReason reason = catalog.find(code).orElseThrow(() -> new RequestException(
                    ErrorCodes.UNKNOWN_REASON, "There is no reason '" + code + "' in the catalogue"));
            int number = punishments.previousOffences(target.id(), reason.id());
            CatalogReason.Level level = reason.level(number);
            byKind.computeIfAbsent(level.kind(), kind -> new ArrayList<>()).add(new Offence(reason, number, level));
        });
        return byKind;
    }

    /** Staff are punished by the ranks the punishing role's rules allow, and nobody punishes themselves. */
    private void protect(KnownPlayer target, UUID actor, Role actorRole) {
        if (target.id().equals(actor)) {
            throw new RequestException(ErrorCodes.TARGET_PROTECTED, "You cannot punish yourself");
        }
        var rule = actorRole.rules().punishStaff();
        staff.roleOf(target.id()).filter(role -> !rule.allows(actorRole, role)).ifPresent(role -> {
            throw new RequestException(ErrorCodes.TARGET_PROTECTED, rule == RankRule.NONE
                    ? target.name() + " is " + role.name() + ", and your role " + actorRole.name() + " punishes no staff"
                    : target.name() + " is " + role.name() + " and can only be punished by " + rule.phrase());
        });
    }

    private static void requirePermission(Role actorRole, Permission permission) {
        if (!actorRole.has(permission)) {
            throw new RequestException(ErrorCodes.NO_PERMISSION, "Your role " + actorRole.name()
                    + " does not allow this: " + permission.description().toLowerCase(Locale.ROOT));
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
