package dev.argos.core.emergency;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.connections.RequestException;
import dev.argos.core.notify.Notifications;
import dev.argos.core.players.KnownPlayer;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.StaffAlerts;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.protocol.rpc.ErrorCodes;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * While the emergency mode is on, staff may punish with {@code /punish} in game, e.g. when the Console is down
 * during a wave of cheaters. Only staff allowed to switch it do so, and it ends by itself after 24 hours.
 */
@Service
public class EmergencyMode {

    public static final Duration DURATION = Duration.ofHours(24);
    static final DateTimeFormatter ALERT_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'")
            .withZone(ZoneOffset.UTC);
    private static final Logger log = LoggerFactory.getLogger(EmergencyMode.class);
    private static final String KEY = "emergency";

    private final JdbcClient jdbc;
    private final StaffDirectory staff;
    private final PlayerDirectory players;
    private final StaffAlerts alerts;
    private final AuditLog audit;
    private final Notifications notifications;

    EmergencyMode(JdbcClient jdbc, StaffDirectory staff, PlayerDirectory players, StaffAlerts alerts, AuditLog audit,
            Notifications notifications) {
        this.jdbc = jdbc;
        this.staff = staff;
        this.players = players;
        this.alerts = alerts;
        this.audit = audit;
        this.notifications = notifications;
    }

    public record State(Instant since, Instant until, UUID enabledBy, String enabledByName, String justification) {
    }

    /** The emergency mode if it is on right now. */
    public Optional<State> current() {
        return stored().filter(state -> state.until().isAfter(Instant.now()));
    }

    @Transactional
    public State enable(UUID actor, String justification) {
        staff.require(actor, Permission.EMERGENCY_SWITCH);
        if (justification == null || justification.isBlank()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Say why the emergency mode is needed");
        }
        Instant now = Instant.now();
        String name = nameOf(actor);
        State state = new State(now, now.plus(DURATION), actor, name, justification.strip());
        JsonObject value = new JsonObject();
        value.addProperty("since", state.since().toString());
        value.addProperty("until", state.until().toString());
        value.addProperty("justification", state.justification());
        jdbc.sql("""
                INSERT INTO core_settings (key, value, updated_by) VALUES (?, ?::jsonb, ?)
                ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_by = EXCLUDED.updated_by, updated_at = now()
                """)
                .params(KEY, value.toString(), actor)
                .update();
        audit.record(actor, "emergency_on", null, value);
        alerts.send(null, "alert.emergency-on", List.of(name, ALERT_TIME.format(state.until()),
                state.justification()), null);
        notifications.emergencyOn(name, state.until(), state.justification());
        return state;
    }

    @Transactional
    public void disable(UUID actor) {
        staff.require(actor, Permission.EMERGENCY_SWITCH);
        if (jdbc.sql("DELETE FROM core_settings WHERE key = ?").param(KEY).update() > 0) {
            audit.record(actor, "emergency_off", null, null);
            alerts.send(null, "alert.emergency-off", List.of(), null);
            notifications.emergencyOff(nameOf(actor));
        }
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    void endWhenExpired() {
        Optional<State> state = stored();
        if (state.isPresent() && !state.get().until().isAfter(Instant.now())
                && jdbc.sql("DELETE FROM core_settings WHERE key = ?").param(KEY).update() > 0) {
            log.info("The emergency mode switched on by {} is over", state.get().enabledByName());
            audit.record(null, "emergency_expired", null, null);
            alerts.send(null, "alert.emergency-off", List.of(), null);
            notifications.emergencyOff(null);
        }
    }

    private String nameOf(UUID id) {
        return players.find(id).map(KnownPlayer::name).orElse("?");
    }

    private Optional<State> stored() {
        return jdbc.sql("""
                SELECT s.value, s.updated_by, p.name FROM core_settings s
                LEFT JOIN players p ON p.uuid = s.updated_by
                WHERE s.key = ?
                """)
                .param(KEY)
                .query((rs, row) -> {
                    JsonObject value = JsonParser.parseString(rs.getString("value")).getAsJsonObject();
                    return new State(Instant.parse(value.get("since").getAsString()),
                            Instant.parse(value.get("until").getAsString()), rs.getObject("updated_by", UUID.class),
                            rs.getString("name"), value.get("justification").getAsString());
                })
                .optional();
    }
}
