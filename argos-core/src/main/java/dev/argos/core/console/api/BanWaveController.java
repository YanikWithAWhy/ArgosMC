package dev.argos.core.console.api;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.argos.core.cases.BanWaveSettings;
import dev.argos.core.cases.BanWaves;
import dev.argos.core.cases.WaveVerdicts;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.staff.Permission;
import dev.argos.core.support.Sql;
import java.time.DayOfWeek;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ban waves for staff who manage them: whether they are on and when they run, the verdicts waiting, and the last
 * waves. Changing the settings and running a wave early each need a fresh code; a wave issues many bans at once.
 */
@RestController
@RequestMapping("/api/waves")
class BanWaveController {

    private static final int RECENT = 10;

    private final BanWaves banWaves;
    private final BanWaveSettings settings;
    private final WaveVerdicts waves;
    private final JdbcClient jdbc;
    private final Access access;

    BanWaveController(BanWaves banWaves, BanWaveSettings settings, WaveVerdicts waves, JdbcClient jdbc,
            Access access) {
        this.banWaves = banWaves;
        this.settings = settings;
        this.waves = waves;
        this.jdbc = jdbc;
        this.access = access;
    }

    record WaveStatus(boolean enabled) {
    }

    /** Whether ban waves are on, for everyone who sets up the catalogue or gives verdicts. */
    @GetMapping("/status")
    WaveStatus status(ConsoleUser user) {
        access.require(user, null);
        return new WaveStatus(settings.current().enabled());
    }

    @GetMapping
    Views.BanWaves overview(ConsoleUser user) {
        access.require(user, Permission.WAVES_MANAGE);
        return overview();
    }

    @PutMapping
    Views.BanWaves update(ConsoleUser user, @RequestBody BanWaves.Change change) {
        access.requireStepUp(user, Permission.WAVES_MANAGE);
        banWaves.update(user.id(), change);
        return overview();
    }

    @PostMapping("/run")
    Views.BanWaves run(ConsoleUser user) {
        access.requireStepUp(user, Permission.WAVES_MANAGE);
        banWaves.runNow(user.id());
        return overview();
    }

    private Views.BanWaves overview() {
        BanWaveSettings.Settings current = settings.current();
        Map<String, String> names = jdbc.sql("SELECT code, name FROM punishment_reasons")
                .query((rs, row) -> Map.entry(rs.getString("code"), rs.getString("name")))
                .list().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a));
        List<Views.QueuedVerdict> queue = waves.all().stream()
                .map(queued -> new Views.QueuedVerdict(queued.caseId(),
                        new Views.PlayerRef(queued.target(), queued.targetName()),
                        new Views.PlayerRef(queued.decidedBy(), queued.decidedByName()), queued.decidedAt(),
                        queued.reasons().stream().map(code -> names.getOrDefault(code, code)).toList(), queued.ipBan(),
                        queued.failure()))
                .toList();
        List<Views.WaveRun> recent = jdbc.sql("""
                SELECT l.occurred_at, l.actor_uuid, a.name AS actor_name, l.details::text AS details
                FROM audit_log l LEFT JOIN players a ON a.uuid = l.actor_uuid
                WHERE l.action = 'ban_wave' ORDER BY l.id DESC LIMIT ?
                """)
                .param(RECENT)
                .query((rs, row) -> {
                    UUID actor = rs.getObject("actor_uuid", UUID.class);
                    String text = rs.getString("details");
                    JsonObject details = text == null ? new JsonObject() : JsonParser.parseString(text).getAsJsonObject();
                    return new Views.WaveRun(Sql.instant(rs, "occurred_at"),
                            actor == null ? null : new Views.PlayerRef(actor, rs.getString("actor_name")),
                            details.has("trigger") ? details.get("trigger").getAsString() : null,
                            details.has("issued") ? details.get("issued").getAsInt() : 0,
                            details.has("failed") ? details.get("failed").getAsInt() : 0);
                })
                .list();
        return new Views.BanWaves(new Views.BanWaveSettings(current.enabled(),
                current.days().stream().map(DayOfWeek::name).toList(), current.from().toString(),
                current.to().toString(), current.zone().getId(), current.enabled() ? current.nextAt() : null),
                queue, recent);
    }
}
