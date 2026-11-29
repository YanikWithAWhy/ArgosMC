package dev.argos.core.cases;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.cases.BanWaveSettings.Settings;
import dev.argos.core.connections.RequestException;
import dev.argos.core.notify.Notifications;
import dev.argos.core.players.KnownPlayer;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.StaffAlerts;
import dev.argos.core.staff.StaffDirectory;
import java.security.SecureRandom;
import java.time.DayOfWeek;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.random.RandomGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Runs ban waves: every verdict waiting for one is carried out together, at a random minute of a window on chosen
 * days, so cheaters cannot tell which cheat gave them away. Each verdict runs on its own; one that cannot be carried
 * out stays waiting with the reason, and the rest go ahead. A wave lands in the audit log, on Discord and in the chat
 * of staff who see punishments.
 */
@Service
public class BanWaves {

    private static final Logger log = LoggerFactory.getLogger(BanWaves.class);

    private final BanWaveSettings settings;
    private final WaveVerdicts waves;
    private final CaseService cases;
    private final StaffDirectory staff;
    private final PlayerDirectory players;
    private final AuditLog audit;
    private final Notifications notifications;
    private final StaffAlerts alerts;
    /** One wave at a time, whether the schedule or a Manager starts it. */
    private final ReentrantLock running = new ReentrantLock();
    /** Hard to predict, so nobody can work out the next wave from the last ones. */
    private final RandomGenerator random = new SecureRandom();

    BanWaves(BanWaveSettings settings, WaveVerdicts waves, CaseService cases, StaffDirectory staff,
            PlayerDirectory players, AuditLog audit, Notifications notifications, StaffAlerts alerts) {
        this.settings = settings;
        this.waves = waves;
        this.cases = cases;
        this.staff = staff;
        this.players = players;
        this.audit = audit;
        this.notifications = notifications;
        this.alerts = alerts;
    }

    /** @param cases the cases whose verdicts were carried out */
    public record Result(int issued, int failed, List<Long> cases) {
    }

    /** What a Manager changes; {@code null} keeps a value as it is. */
    public record Change(Boolean enabled, List<String> days, String from, String to, String zone) {
    }

    /** Runs a wave now instead of waiting for the schedule. */
    public Result runNow(UUID actor) {
        staff.require(actor, Permission.WAVES_MANAGE);
        return run(actor, "manual");
    }

    /**
     * Switches ban waves on or off and sets when they run. A new window rolls the next wave again; switching off first
     * carries out everything still waiting, so no verdict is left hanging.
     */
    public Settings update(UUID actor, Change change) {
        staff.require(actor, Permission.WAVES_MANAGE);
        Settings before = settings.current();
        boolean enabled = change.enabled() == null ? before.enabled() : change.enabled();
        Settings parsed = BanWaveSettings.parse(enabled,
                change.days() == null ? before.days().stream().map(DayOfWeek::name).toList() : change.days(),
                change.from() == null ? before.from().toString() : change.from(),
                change.to() == null ? before.to().toString() : change.to(),
                change.zone() == null ? before.zone().getId() : change.zone());
        Result flushed = null;
        if (before.enabled() && !enabled && waves.count() > 0) {
            flushed = run(actor, "switched_off");
        }
        Instant now = Instant.now();
        boolean sameWindow = parsed.days().equals(before.days()) && parsed.from().equals(before.from())
                && parsed.to().equals(before.to()) && parsed.zone().equals(before.zone());
        Instant next = !enabled ? null
                : sameWindow && before.enabled() && before.nextAt() != null && before.nextAt().isAfter(now)
                        ? before.nextAt() : BanWaveSettings.nextWave(parsed, now, random).orElse(null);
        Settings saved = parsed.withNext(next);
        settings.save(saved, actor);
        JsonObject details = saved.toJson();
        details.remove("nextAt");
        if (flushed != null) {
            details.addProperty("carriedOut", flushed.issued());
        }
        audit.record(actor, "ban_waves_changed", null, details);
        return saved;
    }

    /** Starts a wave once its minute has come, and rolls the one after it first, so a failing wave does not repeat. */
    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    void tick() {
        Settings current = settings.current();
        if (!current.enabled()) {
            return;
        }
        Instant now = Instant.now();
        if (current.nextAt() != null && now.isBefore(current.nextAt())) {
            return;
        }
        settings.save(current.withNext(BanWaveSettings.nextWave(current, now, random).orElse(null)), null);
        if (current.nextAt() != null) {
            run(null, "schedule");
        }
    }

    /** @param actor who started it, or {@code null} for the schedule */
    Result run(UUID actor, String trigger) {
        running.lock();
        try {
            List<WaveVerdicts.Queued> queue = waves.all();
            List<Long> issued = new ArrayList<>();
            List<Long> failed = new ArrayList<>();
            for (WaveVerdicts.Queued queued : queue) {
                try {
                    cases.carryOutQueued(queued.caseId(), null);
                    issued.add(queued.caseId());
                } catch (RuntimeException e) {
                    String why = e instanceof RequestException ? e.getMessage()
                            : "It could not be carried out: " + e.getClass().getSimpleName();
                    waves.fail(queued.caseId(), why);
                    failed.add(queued.caseId());
                    log.warn("The ban wave left the verdict of case #{} waiting: {}", queued.caseId(), why);
                }
            }
            JsonObject details = new JsonObject();
            details.addProperty("trigger", trigger);
            details.addProperty("issued", issued.size());
            details.addProperty("failed", failed.size());
            details.add("cases", array(issued));
            details.add("failedCases", array(failed));
            audit.record(actor, "ban_wave", null, details);
            if (!queue.isEmpty()) {
                String by = actor == null ? null : players.find(actor).map(KnownPlayer::name).orElse("?");
                notifications.banWave(issued.size(), failed.size(), by);
                alerts.send(Permission.ALERTS_PUNISHMENTS, "alert.ban_wave",
                        List.of(String.valueOf(issued.size()), by == null ? "the schedule" : by), null);
            }
            log.info("Ban wave ({}): {} verdicts carried out, {} left waiting", trigger, issued.size(), failed.size());
            return new Result(issued.size(), failed.size(), issued);
        } finally {
            running.unlock();
        }
    }

    private static JsonArray array(List<Long> ids) {
        JsonArray array = new JsonArray();
        ids.forEach(array::add);
        return array;
    }
}
