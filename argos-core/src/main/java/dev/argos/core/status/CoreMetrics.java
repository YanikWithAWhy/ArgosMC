package dev.argos.core.status;

import dev.argos.core.cases.Priority;
import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.core.emergency.EmergencyMode;
import dev.argos.core.players.OnlinePlayers;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Argos' own numbers for Prometheus, next to what Spring Boot measures anyway (memory, threads, the database pool,
 * requests). What comes from the database is counted every 30 seconds, so a scrape never runs a query.
 */
@Component
class CoreMetrics {

    private static final Logger log = LoggerFactory.getLogger(CoreMetrics.class);

    private final JdbcClient jdbc;
    private final EmergencyMode emergency;
    private final Map<Priority, AtomicInteger> openCases = new EnumMap<>(Priority.class);
    private final AtomicInteger unassigned = new AtomicInteger();
    private final AtomicInteger openAppeals = new AtomicInteger();
    private final AtomicInteger securityBans = new AtomicInteger();
    private final AtomicInteger emergencyOn = new AtomicInteger();

    CoreMetrics(MeterRegistry registry, JdbcClient jdbc, ConnectionRegistry connections, OnlinePlayers online,
            EmergencyMode emergency) {
        this.jdbc = jdbc;
        this.emergency = emergency;
        Gauge.builder("argos.servers.connected", connections, c -> c.connectedServers().size())
                .description("Servers connected to the Core right now")
                .register(registry);
        Gauge.builder("argos.players.online", online, OnlinePlayers::count)
                .description("Players online in the network")
                .register(registry);
        for (Priority priority : Priority.values()) {
            AtomicInteger count = new AtomicInteger();
            openCases.put(priority, count);
            Gauge.builder("argos.cases.open", count, AtomicInteger::get)
                    .description("Open cases by priority")
                    .tag("priority", priority.name())
                    .register(registry);
        }
        Gauge.builder("argos.cases.unassigned", unassigned, AtomicInteger::get)
                .description("Open cases nobody has taken")
                .register(registry);
        Gauge.builder("argos.appeals.open", openAppeals, AtomicInteger::get)
                .description("Appeals waiting for an answer")
                .register(registry);
        Gauge.builder("argos.security.bans", securityBans, AtomicInteger::get)
                .description("Accounts locked by a security ban")
                .register(registry);
        Gauge.builder("argos.emergency.active", emergencyOn, AtomicInteger::get)
                .description("1 while the emergency mode is on")
                .register(registry);
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 5_000)
    void refresh() {
        try {
            Map<Priority, Integer> byPriority = new EnumMap<>(Priority.class);
            jdbc.sql("SELECT score FROM cases WHERE status <> 'CLOSED'").query(Integer.class).list()
                    .forEach(score -> byPriority.merge(Priority.of(score), 1, Integer::sum));
            openCases.forEach((priority, count) -> count.set(byPriority.getOrDefault(priority, 0)));
            unassigned.set(count("SELECT count(*) FROM cases WHERE status <> 'CLOSED' AND assignee_uuid IS NULL"));
            openAppeals.set(count("SELECT count(*) FROM appeals WHERE status = 'OPEN'"));
            securityBans.set(count("""
                    SELECT count(*) FROM punishments
                    WHERE type = 'SECURITY_BAN' AND revoked_at IS NULL AND ends_at IS NULL
                    """));
            emergencyOn.set(emergency.current().isPresent() ? 1 : 0);
        } catch (RuntimeException e) {
            // The health check reports a database that is down; the metrics just keep their last values.
            log.debug("Could not refresh the metrics: {}", e.getMessage());
        }
    }

    private int count(String sql) {
        return jdbc.sql(sql).query(Integer.class).single();
    }
}
