package dev.argos.core.panoptes;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.cases.CaseEvents;
import dev.argos.core.cases.CaseOrigin;
import dev.argos.core.cases.CaseRepository;
import dev.argos.core.connections.Connection;
import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.core.notify.Notifications;
import dev.argos.core.players.KnownPlayer;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.punishments.PunishmentPublisher;
import dev.argos.core.punishments.PunishmentService;
import dev.argos.core.risk.RiskQueue;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.StaffAlerts;
import dev.argos.core.support.Sql;
import dev.argos.protocol.Push;
import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.PanoptesPlayer;
import dev.argos.protocol.rpc.PanoptesRules;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.PunishmentInfo;
import dev.argos.protocol.rpc.Topics;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Panoptes in the Core: records what the rules did on the game servers, and carries out the actions that need the
 * Core: telling staff, opening cases and punishing. A punishment comes with a case of its own that is closed with
 * its verdict at once, so the player's history says why; staff never find it in their queue.
 */
@Service
public class Panoptes {

    private static final Logger log = LoggerFactory.getLogger(Panoptes.class);
    /** How long the facts for a join wait for the session of the login. */
    static final Duration SESSION_WAIT = Duration.ofSeconds(5);
    private static final Duration SESSION_POLL = Duration.ofMillis(250);

    private final ScheduledExecutorService later = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().name("panoptes-join").daemon().factory());
    public static final String NAME = "Panoptes";
    /** What staff are shown of the text, at most. */
    private static final int ALERT_TEXT = 80;

    private final PanoptesStore store;
    private final PunishmentService punishments;
    private final PunishmentPublisher publisher;
    private final PlayerDirectory players;
    private final CaseRepository cases;
    private final CaseEvents events;
    private final RiskQueue risk;
    private final StaffAlerts alerts;
    private final AuditLog audit;
    private final JdbcClient jdbc;
    private final ConnectionRegistry connections;
    private final Notifications notifications;

    Panoptes(PanoptesStore store, PunishmentService punishments, PunishmentPublisher publisher,
            PlayerDirectory players, CaseRepository cases, CaseEvents events, RiskQueue risk, StaffAlerts alerts,
            AuditLog audit, JdbcClient jdbc, ConnectionRegistry connections, Notifications notifications) {
        this.store = store;
        this.punishments = punishments;
        this.publisher = publisher;
        this.players = players;
        this.cases = cases;
        this.events = events;
        this.risk = risk;
        this.alerts = alerts;
        this.audit = audit;
        this.jdbc = jdbc;
        this.connections = connections;
        this.notifications = notifications;
    }

    /** What a rule did on a game server, inside the transaction that stores its events. */
    public void hit(UUID player, long serverId, Instant at, JsonObject data) {
        if (data == null || !data.has("rule")) {
            return;
        }
        long ruleId = data.get("rule").getAsLong();
        boolean testMode = bool(data, "testMode");
        boolean counted = bool(data, "counted");
        boolean reset = bool(data, "reset");
        String ruleName = text(data, "ruleName", "rule #" + ruleId);
        String trigger = text(data, "trigger", PanoptesRules.CHAT);
        String text = text(data, "text", null);
        String detail = text(data, "detail", null);
        JsonArray actions = data.has("actions") && data.get("actions").isJsonArray() ? data.getAsJsonArray("actions")
                : new JsonArray();
        var rule = store.rule(ruleId);
        long hitId = store.addHit(at, player, serverId, rule.isPresent() ? ruleId : null, ruleName, trigger, text,
                detail, testMode, actions.toString(), counted, reset);
        if (rule.isPresent() && (counted || reset)) {
            // The other servers count it too, should the player come over.
            connections.push(connection -> connection.hello().role() == ServerRole.AGENT
                    && connection.server().id() != serverId, Topics.PANOPTES_PLAYER, new PanoptesPlayer(player, null,
                    List.of(new PanoptesPlayer.Hit(ruleId, at.toEpochMilli(), reset, detail))));
        }
        if (testMode || rule.isEmpty()) {
            return;
        }
        KnownPlayer target = players.find(player).orElse(null);
        if (target == null) {
            return;
        }
        String shown = text != null ? text : detail != null ? detail : trigger;
        for (JsonElement element : actions) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject action = element.getAsJsonObject();
            String note = text(action, "text", null);
            switch (text(action, "type", "")) {
                case PanoptesRules.NOTIFY -> {
                    alerts.send(Permission.ALERTS_PANOPTES, note == null ? "alert.panoptes" : "alert.panoptes-note",
                            List.of(target.name(), ruleName, shorten(shown, ALERT_TEXT), note == null ? "" : note),
                            target.name());
                    notifications.panoptes(target.name(), ruleName, shown, note);
                }
                case PanoptesRules.OPEN_CASE -> openCase(target, ruleName, hitId);
                case PanoptesRules.PUNISH -> punish(target, rule.get(), action.has("reasonId")
                        && !action.get("reasonId").isJsonNull() ? action.get("reasonId").getAsLong() : null, hitId,
                        shown);
                case PanoptesRules.KICK -> immediate(target, ruleName, PunishmentType.KICK, null, note);
                case PanoptesRules.MUTE -> immediate(target, ruleName, PunishmentType.MUTE,
                        Duration.ofMinutes(Math.clamp(action.has("minutes") && !action.get("minutes").isJsonNull()
                                ? action.get("minutes").getAsInt() : 10, 1, PanoptesRules.MAX_MUTE_MINUTES)), note);
                default -> {
                }
            }
        }
    }

    /**
     * A player joined a game server: it gets what the rules need to know about them. At a login the proxy's batch
     * with the session may come after the game server's, so the facts wait for the session, and with it the links
     * found at login, at most {@link #SESSION_WAIT}.
     */
    public void joined(UUID player, Connection connection) {
        if (connection.hello().role() != ServerRole.AGENT) {
            return;
        }
        sendFacts(player, connection, System.nanoTime() + SESSION_WAIT.toNanos());
    }

    private void sendFacts(UUID player, Connection connection, long deadline) {
        try {
            if (!store.hasOpenSession(player) && System.nanoTime() < deadline) {
                later.schedule(() -> sendFacts(player, connection, deadline), SESSION_POLL.toMillis(),
                        TimeUnit.MILLISECONDS);
                return;
            }
            PanoptesPlayer.Facts facts = store.facts(player);
            if (facts != null) {
                connection.send(new Push(Topics.PANOPTES_PLAYER, Payloads.toJson(new PanoptesPlayer(player, facts,
                        store.countingHits(player)))));
            }
        } catch (RuntimeException e) {
            log.warn("Could not send what Panoptes knows about {} to '{}': {}", player, connection.server().name(),
                    e.getMessage());
        }
    }

    @PreDestroy
    void stop() {
        later.shutdownNow();
    }

    /** The player's open case, or a new one for the staff to look at; the hit points to it. */
    private void openCase(KnownPlayer player, String ruleName, long hitId) {
        CaseRepository.Opening opening = cases.open(player.id(), CaseOrigin.PANOPTES, null);
        if (opening.created()) {
            risk.mark(player.id());
            JsonObject details = new JsonObject();
            details.addProperty("case", opening.id());
            details.addProperty("rule", ruleName);
            audit.record(null, "panoptes_case_opened", player.id(), details);
        }
        jdbc.sql("UPDATE panoptes_hits SET case_id = ? WHERE id = ?").params(opening.id(), hitId).update();
    }

    private void punish(KnownPlayer player, PanoptesStore.Rule rule, Long reasonId, long hitId, String text) {
        String reason = reasonId == null ? null : jdbc.sql("SELECT code FROM punishment_reasons WHERE id = ? AND active")
                .param(reasonId).query(String.class).optional().orElse(null);
        if (reason == null) {
            log.warn("Panoptes rule {} has no active catalogue reason; nothing was punished", rule.name());
            return;
        }
        String justification = NAME + ": the rule “" + rule.name() + "” matched for " + player.name() + ": “" + text
                + "”";
        // A case of its own, closed at once: the player may have an open case, which this must not decide.
        long caseId = jdbc.sql("""
                INSERT INTO cases (target_uuid, origin, status, resolution, justification, decided_at)
                VALUES (?, 'PANOPTES', 'CLOSED', 'JUSTIFIED', ?, now())
                RETURNING id
                """)
                .params(player.id(), justification)
                .query(Long.class)
                .single();
        JsonObject opened = new JsonObject();
        opened.addProperty("origin", "PANOPTES");
        events.add(caseId, null, CaseEvents.OPENED, opened);
        List<PunishmentInfo> issued = punishments.punishAutomatically(player, reason, justification, caseId);
        Instant decidedAt = issued.stream().map(p -> Instant.ofEpochMilli(p.startsAt())).min(Instant::compareTo)
                .orElseGet(Instant::now);
        jdbc.sql("UPDATE cases SET decided_at = ? WHERE id = ?").params(Sql.utc(decidedAt), caseId).update();
        JsonObject verdict = new JsonObject();
        verdict.addProperty("resolution", "JUSTIFIED");
        verdict.addProperty("justification", justification);
        verdict.add("punishments", ids(issued));
        verdict.add("lifted", new JsonArray());
        events.add(caseId, null, CaseEvents.VERDICT, verdict);
        jdbc.sql("UPDATE panoptes_hits SET case_id = ? WHERE id = ?").params(caseId, hitId).update();
        JsonObject details = new JsonObject();
        details.addProperty("case", caseId);
        details.addProperty("rule", rule.name());
        audit.record(null, "panoptes_punished", player.id(), details);
        if (!issued.isEmpty()) {
            publisher.issued(NAME, issued);
        }
    }

    /**
     * A kick or a short mute, as staff give them in game: the reason the player sees is the action's text, or the
     * rule's name.
     */
    private void immediate(KnownPlayer player, String ruleName, PunishmentType type, Duration duration, String note) {
        String reason = note == null || note.isBlank() ? ruleName : note.strip();
        punishments.immediateAutomatically(player, type, duration, reason).ifPresent(info -> {
            JsonObject details = new JsonObject();
            details.addProperty("rule", ruleName);
            details.addProperty("punishment", info.id());
            audit.record(null, type == PunishmentType.KICK ? "panoptes_kicked" : "panoptes_muted", player.id(),
                    details);
            publisher.issued(NAME, List.of(info));
        });
    }

    private static JsonArray ids(List<PunishmentInfo> punishments) {
        JsonArray ids = new JsonArray();
        punishments.forEach(punishment -> ids.add(punishment.id()));
        return ids;
    }

    private static String shorten(String text, int length) {
        return text.length() > length ? text.substring(0, length - 1) + "…" : text;
    }

    private static boolean bool(JsonObject data, String key) {
        JsonElement value = data.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsBoolean();
    }

    private static String text(JsonObject data, String key, String fallback) {
        JsonElement value = data.get(key);
        return value != null && value.isJsonPrimitive() && !value.getAsString().isBlank() ? value.getAsString()
                : fallback;
    }
}
