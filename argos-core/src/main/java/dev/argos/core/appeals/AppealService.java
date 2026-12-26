package dev.argos.core.appeals;

import dev.argos.core.inbox.Inbox;
import com.google.gson.JsonObject;
import dev.argos.core.CoreProperties;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.connections.RequestException;
import dev.argos.core.notify.Notifications;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.punishments.PunishmentPublisher;
import dev.argos.core.punishments.PunishmentRepository;
import dev.argos.core.punishments.PunishmentService;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.StaffAlerts;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.core.support.Sql;
import dev.argos.core.support.ThrottleKeys;
import dev.argos.protocol.AppealCode;
import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.rpc.AppealCodeRequest;
import dev.argos.protocol.rpc.AppealCodeResult;
import dev.argos.protocol.rpc.AppealRequest;
import dev.argos.protocol.rpc.AppealResult;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.PunishmentInfo;
import dev.argos.protocol.rpc.RevokeRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Appeals against bans and mutes, when the Core has them switched on. A banned player appeals on the Core's appeal
 * page. To get in they join the network once more: only the account's owner gets past Mojang's login check to the ban
 * screen, and the code on it ({@link AppealCodes}) opens the page for exactly that account. A name and a ban ID would
 * prove nothing, since both can be guessed or read off a screenshot. A muted player can also use {@code /appeal} in
 * game. Each punishment can be appealed once. Accepting an appeal revokes the punishment, under the usual rules for
 * revoking.
 */
@Service
public class AppealService {

    static final int MIN_TEXT = 20;
    static final int MAX_TEXT = 2000;
    static final int MAX_REPLY = 1000;
    /** Codes tried on the public appeal page per address within the window; guessing one stays hopeless. */
    static final int MAX_CODES = 15;
    /** Punishments on the appeal page; nobody has more in force or appealed. */
    private static final int MAX_SHOWN = 50;
    static final Duration PUBLIC_WINDOW = Duration.ofMinutes(15);

    public enum Status {
        OPEN, ACCEPTED, REJECTED
    }

    /** What a player sees of their appeal: never who decided it, nor the staff's note. */
    public record State(Status status, String text, String reply, Instant createdAt, Instant decidedAt) {
    }

    /**
     * One of the player's own punishments on the appeal page.
     *
     * @param reasons the catalogue reasons of the punishment
     * @param endsAt {@code null} for a permanent one
     * @param active whether it is still in force
     * @param notAppealable why it cannot be appealed, or {@code null} if it can; only while there is no appeal yet
     * @param appeal the appeal, if there is one
     */
    public record OwnPunishment(long id, String type, List<String> reasons, Instant startsAt, Instant endsAt,
            boolean active, String notAppealable, State appeal) {
    }

    /** The appeal page of a player: everything in force against them, and what they appealed before. */
    public record Own(String name, List<OwnPunishment> punishments) {
    }

    private record Appealed(long id, UUID target, String name, PunishmentType type, Instant startsAt, Instant endsAt,
            Instant revokedAt) {

        boolean active() {
            return revokedAt == null && (endsAt == null || endsAt.isAfter(Instant.now()));
        }
    }

    private final JdbcClient jdbc;
    private final PunishmentService punishments;
    private final PunishmentRepository stored;
    private final PunishmentPublisher publisher;
    private final StaffAlerts alerts;
    private final AuditLog audit;
    private final CoreProperties properties;
    private final Notifications notifications;
    private final StaffDirectory staff;
    private final AppealCodes codes;
    private final PlayerDirectory players;
    private final Map<String, Deque<Instant>> requests = new ConcurrentHashMap<>();
    private final Inbox inbox;

    AppealService(JdbcClient jdbc, PunishmentService punishments, PunishmentRepository stored,
            PunishmentPublisher publisher, StaffAlerts alerts, AuditLog audit, CoreProperties properties,
            Notifications notifications, StaffDirectory staff, Inbox inbox, AppealCodes codes,
            PlayerDirectory players) {
        this.codes = codes;
        this.players = players;
        this.inbox = inbox;
        this.staff = staff;
        this.jdbc = jdbc;
        this.punishments = punishments;
        this.stored = stored;
        this.publisher = publisher;
        this.alerts = alerts;
        this.audit = audit;
        this.properties = properties;
        this.notifications = notifications;
    }

    public boolean enabled() {
        return properties.appeals().enabled();
    }

    /** Remembers the code a banned player sees right now, from the server that just turned them away. */
    AppealCodeResult expect(AppealCodeRequest request) {
        requireEnabled();
        Instant validUntil = codes.add(request.player(), request.code(), AppealCode.VALID)
                .orElseThrow(() -> new RequestException(ErrorCodes.INVALID_REQUEST, "This is not an appeal code"));
        return new AppealCodeResult(validUntil.toEpochMilli());
    }

    /**
     * Checks the code from a ban screen and uses it up.
     *
     * @return whose ban screen showed it
     */
    public UUID enter(String code, String address) {
        requireEnabled();
        throttle(address);
        return codes.redeem(code).orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND,
                "This code does not work. Each one works once and for " + AppealCode.VALID.toMinutes()
                        + " minutes, so join the server again to get a new one"));
    }

    /** What the appeal page shows a player who proved who they are; empty if the Core does not know them. */
    public Optional<Own> own(UUID player) {
        return players.find(player).map(known -> {
            List<Appealed> shown = jdbc.sql("""
                    SELECT p.id, p.target_uuid, pl.name, p.type, p.starts_at, p.ends_at, p.revoked_at
                    FROM punishments p JOIN players pl ON pl.uuid = p.target_uuid
                    LEFT JOIN appeals a ON a.punishment_id = p.id
                    WHERE p.target_uuid = ? AND p.type IN ('BAN', 'IP_BAN', 'SECURITY_BAN', 'MUTE')
                      AND (a.id IS NOT NULL OR p.revoked_at IS NULL AND (p.ends_at IS NULL OR p.ends_at > now()))
                    ORDER BY p.starts_at DESC, p.id DESC LIMIT ?
                    """)
                    .params(player, MAX_SHOWN)
                    .query((rs, row) -> appealed(rs))
                    .list();
            return new Own(known.name(), shown.stream()
                    // What still keeps them out comes first.
                    .sorted(Comparator.comparing(punishment -> punishment.active() ? 0 : 1))
                    .map(punishment -> {
                        State appeal = stateOf(punishment.id()).orElse(null);
                        return new OwnPunishment(punishment.id(), punishment.type().name(),
                                stored.info(punishment.id()).reasons(), punishment.startsAt(), punishment.endsAt(),
                                punishment.active(), appeal == null ? whyNot(punishment) : null, appeal);
                    })
                    .toList());
        });
    }

    /** An appeal from the appeal page, by the player who proved that the account is theirs. */
    @Transactional
    public void submit(UUID player, long punishmentId, String text) {
        requireEnabled();
        Appealed punishment = jdbc.sql("""
                SELECT p.id, p.target_uuid, pl.name, p.type, p.starts_at, p.ends_at, p.revoked_at FROM punishments p
                JOIN players pl ON pl.uuid = p.target_uuid
                WHERE p.id = ? AND p.target_uuid = ?
                """)
                .params(punishmentId, player)
                .query((rs, row) -> appealed(rs))
                .optional()
                .orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "This is not a punishment of yours"));
        String why = whyNot(punishment);
        if (why != null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, why);
        }
        insert(punishment, "WEB", text);
    }

    /** A muted player in game: appeals their mute with a text, or asks how the appeal stands without one. */
    @Transactional
    public AppealResult inGame(AppealRequest request) {
        requireEnabled();
        Appealed mute = jdbc.sql("""
                SELECT p.id, p.target_uuid, pl.name, p.type, p.starts_at, p.ends_at, p.revoked_at FROM punishments p
                JOIN players pl ON pl.uuid = p.target_uuid
                WHERE p.target_uuid = ? AND p.type = 'MUTE' AND p.revoked_at IS NULL
                  AND (p.ends_at IS NULL OR p.ends_at > now())
                ORDER BY p.starts_at DESC LIMIT 1
                """)
                .param(request.player())
                .query((rs, row) -> appealed(rs))
                .optional()
                .orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "You are not muted"));
        Optional<State> existing = stateOf(mute.id());
        if (existing.isPresent() || request.text() == null || request.text().isBlank()) {
            State state = existing.orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND,
                    "You have not appealed your mute yet"));
            return new AppealResult(mute.id(), state.status().name(), state.reply(), false);
        }
        insert(mute, "INGAME", request.text());
        return new AppealResult(mute.id(), Status.OPEN.name(), null, true);
    }

    /**
     * Staff decide an appeal. Accepting it revokes the punishment, which needs the right to revoke that
     * punishment; the reply is what the player reads, the note only staff.
     */
    @Transactional
    public void decide(long appealId, UUID actor, String actorName, boolean accept, String reply, String note) {
        String answer = reply == null ? "" : reply.strip();
        if (answer.isEmpty() || answer.length() > MAX_REPLY) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Write the player an answer of up to " + MAX_REPLY
                    + " characters");
        }
        String internal = note == null || note.isBlank() ? null : note.strip();
        if (internal != null && internal.length() > MAX_REPLY) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Keep the internal note under " + MAX_REPLY
                    + " characters");
        }
        record Open(long punishmentId, UUID player, UUID issuedBy) {
        }
        Open open = jdbc.sql("""
                SELECT a.punishment_id, a.player_uuid, p.issued_by FROM appeals a JOIN punishments p ON p.id = a.punishment_id
                WHERE a.id = ? AND a.status = 'OPEN' FOR UPDATE OF a
                """)
                .param(appealId)
                .query((rs, row) -> new Open(rs.getLong("punishment_id"), rs.getObject("player_uuid", UUID.class),
                        rs.getObject("issued_by", UUID.class)))
                .optional()
                .orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "There is no open appeal #" + appealId));
        if (actor.equals(open.issuedBy()) && !staff.requireStaff(actor).rules().answerOwnAppeals()) {
            throw new RequestException(ErrorCodes.NO_PERMISSION,
                    "Someone else answers appeals against your own punishments");
        }
        if (accept) {
            boolean revoked = jdbc.sql("SELECT revoked_at IS NOT NULL FROM punishments WHERE id = ?")
                    .param(open.punishmentId()).query(Boolean.class).single();
            if (!revoked) {
                PunishmentInfo info = punishments.revoke(new RevokeRequest(actor, open.punishmentId(),
                        "Appeal accepted: " + answer));
                publisher.revoked(actorName, info);
            }
        }
        jdbc.sql("UPDATE appeals SET status = ?, reply = ?, note = ?, decided_by = ?, decided_at = now() WHERE id = ?")
                .params(accept ? "ACCEPTED" : "REJECTED", answer, internal, actor, appealId)
                .update();
        JsonObject details = new JsonObject();
        details.addProperty("appeal", appealId);
        details.addProperty("punishment", open.punishmentId());
        details.addProperty("accepted", accept);
        audit.record(actor, "appeal_decided", open.player(), details);
    }

    private void requireEnabled() {
        if (!enabled()) {
            throw new RequestException(ErrorCodes.APPEALS_OFF, "Appeals are switched off on this network");
        }
    }

    /** Why the punishment cannot be appealed, or {@code null} if it can. */
    private static String whyNot(Appealed punishment) {
        if (punishment.type() == PunishmentType.SECURITY_BAN) {
            return "A security ban ends when the staff's review is done; it needs no appeal";
        }
        if (punishment.type() != PunishmentType.BAN && punishment.type() != PunishmentType.IP_BAN
                && punishment.type() != PunishmentType.MUTE) {
            return "Only bans and mutes can be appealed";
        }
        if (!punishment.active()) {
            return "This punishment is over already";
        }
        return null;
    }

    private long insert(Appealed punishment, String source, String text) {
        String written = text == null ? "" : text.strip();
        if (written.length() < MIN_TEXT || written.length() > MAX_TEXT) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Explain in " + MIN_TEXT + " to " + MAX_TEXT
                    + " characters why the punishment should be lifted");
        }
        Optional<Long> id = jdbc.sql("""
                INSERT INTO appeals (punishment_id, player_uuid, source, text) VALUES (?, ?, ?, ?)
                ON CONFLICT (punishment_id) DO NOTHING
                RETURNING id
                """)
                .params(punishment.id(), punishment.target(), source, written)
                .query(Long.class)
                .optional();
        if (id.isEmpty()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "This punishment was appealed already");
        }
        String type = punishment.type().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        alerts.send(Permission.APPEALS_DECIDE, "alert.appeal", List.of(punishment.name(), type,
                String.valueOf(punishment.id())), null);
        notifications.appeal(punishment.name(), type, punishment.id(), "INGAME".equals(source), written);
        inbox.toPermission(Permission.APPEALS_DECIDE, punishment.target(), "appeal", null,
                punishment.name() + " appealed their " + type + " #" + punishment.id(), "/appeals?appeal=" + id.get());
        return id.get();
    }

    private Optional<State> stateOf(long punishmentId) {
        return jdbc.sql("""
                SELECT status, text, reply, created_at, decided_at FROM appeals WHERE punishment_id = ?
                """)
                .param(punishmentId)
                .query((rs, row) -> new State(Status.valueOf(rs.getString("status")), rs.getString("text"),
                        rs.getString("reply"), Sql.instant(rs, "created_at"), Sql.instant(rs, "decided_at")))
                .optional();
    }

    private static Appealed appealed(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Appealed(rs.getLong("id"), rs.getObject("target_uuid", UUID.class), rs.getString("name"),
                PunishmentType.valueOf(rs.getString("type")), Sql.instant(rs, "starts_at"),
                Sql.instant(rs, "ends_at"), Sql.instant(rs, "revoked_at"));
    }

    /** Counts a code tried on the public page; too many from one address within the window are refused. */
    private void throttle(String address) {
        Instant now = Instant.now();
        Deque<Instant> times = requests.computeIfAbsent(ThrottleKeys.address(address), ignored -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && !times.peekFirst().plus(PUBLIC_WINDOW).isAfter(now)) {
                times.removeFirst();
            }
            if (times.size() >= MAX_CODES) {
                throw new RequestException(ErrorCodes.COOLDOWN, "Too many tries. Wait a few minutes.");
            }
            times.addLast(now);
        }
    }

    /** Forgets addresses whose requests are all old, so the map does not grow. */
    @Scheduled(fixedDelay = 900_000)
    void forgetOldRequests() {
        Instant cutoff = Instant.now().minus(PUBLIC_WINDOW);
        requests.entrySet().removeIf(entry -> {
            synchronized (entry.getValue()) {
                return entry.getValue().isEmpty() || !entry.getValue().peekLast().isAfter(cutoff);
            }
        });
    }
}
