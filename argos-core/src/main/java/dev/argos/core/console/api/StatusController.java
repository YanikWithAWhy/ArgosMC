package dev.argos.core.console.api;

import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import dev.argos.core.CoreProperties;
import dev.argos.core.connections.Connection;
import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.ip.GeoIp;
import dev.argos.core.ip.GeoIpUpdater;
import dev.argos.core.panoptes.PanoptesStore;
import dev.argos.core.servers.ServerRegistry;
import dev.argos.core.staff.Permission;
import dev.argos.core.status.EventStats;
import dev.argos.core.status.RecentProblems;
import dev.argos.protocol.ServerRole;
import java.lang.management.ManagementFactory;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The status page: whether the Core, its database and the servers are well, how busy they are, and what went
 * wrong lately. Needs {@link Permission#STATUS_VIEW}.
 */
@RestController
class StatusController {

    private static final Instant STARTED = Instant.ofEpochMilli(ManagementFactory.getRuntimeMXBean().getStartTime());
    /** GeoLite2's licence asks to replace a database within 30 days of a newer one. */
    private static final Duration STALE_GEOIP = Duration.ofDays(30);

    private final JdbcClient jdbc;
    private final DataSource dataSource;
    private final ServerRegistry servers;
    private final ConnectionRegistry connections;
    private final EventStats stats;
    private final RecentProblems problems;
    private final PanoptesStore panoptes;
    private final GeoIp geoIp;
    private final GeoIpUpdater geoIpUpdater;
    private final CoreProperties properties;
    private final Access access;
    private final String version;

    StatusController(JdbcClient jdbc, DataSource dataSource, ServerRegistry servers, ConnectionRegistry connections,
            EventStats stats, RecentProblems problems, PanoptesStore panoptes, GeoIp geoIp,
            GeoIpUpdater geoIpUpdater, CoreProperties properties, Access access,
            ObjectProvider<BuildProperties> build) {
        this.jdbc = jdbc;
        this.dataSource = dataSource;
        this.servers = servers;
        this.connections = connections;
        this.stats = stats;
        this.problems = problems;
        this.panoptes = panoptes;
        this.geoIp = geoIp;
        this.geoIpUpdater = geoIpUpdater;
        this.properties = properties;
        this.access = access;
        this.version = build.stream().map(BuildProperties::getVersion).findFirst().orElse("dev");
    }

    /**
     * @param cpuLoad of the whole machine from 0 to 1, {@code null} where the system does not tell
     * @param memoryUsed bytes of the Java heap in use, of {@code memoryMax}
     */
    record Core(String version, Instant startedAt, String java, long memoryUsed, long memoryMax, Double cpuLoad,
            int processors, int threads, boolean appeals, String publicUrl, GeoIpStatus geoIp) {
    }

    /**
     * @param downloads whether the Core downloads the databases itself
     * @param error why the last download failed, {@code null} if it did not
     */
    record GeoIpStatus(boolean downloads, List<GeoIp.Database> databases, String error) {
    }

    /** @param pool connections of the pool; {@code null} when the pool does not tell */
    record Database(boolean reachable, long latencyMillis, String version, Long sizeBytes, String migration,
            Pool pool) {
    }

    record Pool(int active, int idle, int total, int waiting) {
    }

    /**
     * @param connected whether it is connected right now
     * @param eventsPerMinute over the last hour, oldest first
     */
    record Server(long id, String name, ServerRole role, boolean connected, Instant connectedSince, Instant lastSeen,
            Instant lastEventAt, String platform, String platformVersion, String pluginVersion,
            int[] eventsPerMinute) {
    }

    /** Something an admin should look at: {@code warning} or {@code error}, with what to do. */
    record Notice(String level, String text) {
    }

    record Status(Instant at, Core core, Database database, List<Server> servers, int[] eventsPerMinute,
            List<Notice> notices, List<RecentProblems.Problem> problems) {
    }

    @GetMapping("/api/status")
    Status status(ConsoleUser user) {
        access.require(user, Permission.STATUS_VIEW);
        Instant now = Instant.now();
        Database database = database();
        Map<Long, Connection> open = connections.open().stream()
                .collect(Collectors.toMap(connection -> connection.server().id(), Function.identity(), (a, b) -> a));
        List<Server> list = servers.all().stream()
                .filter(server -> server.revokedAt() == null)
                .map(server -> {
                    Connection connection = open.get(server.id());
                    return new Server(server.id(), server.name(), server.role(), connection != null,
                            connection == null ? null : connection.connectedAt(), server.lastSeen(),
                            stats.lastAt(server.id()), server.platform(), server.platformVersion(),
                            server.pluginVersion(), stats.lastHour(server.id(), now));
                })
                .toList();
        int[] total = new int[EventStats.MINUTES];
        list.forEach(server -> Arrays.setAll(total, minute -> total[minute] + server.eventsPerMinute()[minute]));
        Core core = core();
        return new Status(now, core, database, list, total, notices(database, list, core.geoIp(), now),
                problems.recent());
    }

    private Core core() {
        Runtime runtime = Runtime.getRuntime();
        Double load = null;
        if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) {
            double cpu = os.getCpuLoad();
            load = cpu < 0 ? null : cpu;
        }
        return new Core(version, STARTED, Runtime.version().toString(), runtime.totalMemory() - runtime.freeMemory(),
                runtime.maxMemory(), load, runtime.availableProcessors(), Thread.activeCount(),
                properties.appeals().enabled(), properties.console().publicUrl().toString(),
                new GeoIpStatus(geoIpUpdater.downloads(), geoIp.databases(), geoIpUpdater.error()));
    }

    private Database database() {
        long start = System.nanoTime();
        try {
            jdbc.sql("SELECT 1").query(Integer.class).single();
        } catch (RuntimeException e) {
            return new Database(false, 0, null, null, null, null);
        }
        long latency = Duration.ofNanos(System.nanoTime() - start).toMillis();
        String version = jdbc.sql("SHOW server_version").query(String.class).single();
        Long size = jdbc.sql("SELECT pg_database_size(current_database())").query(Long.class).single();
        String migration = jdbc.sql("""
                SELECT version || ' ' || description FROM flyway_schema_history
                WHERE success AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1
                """).query(String.class).optional().orElse(null);
        return new Database(true, latency, version, size, migration, pool());
    }

    private Pool pool() {
        try {
            if (dataSource.isWrapperFor(HikariDataSource.class)) {
                HikariPoolMXBean pool = dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean();
                if (pool != null) {
                    return new Pool(pool.getActiveConnections(), pool.getIdleConnections(), pool.getTotalConnections(),
                            pool.getThreadsAwaitingConnection());
                }
            }
        } catch (SQLException e) {
            // No pool details then.
        }
        return null;
    }

    private List<Notice> notices(Database database, List<Server> list, GeoIpStatus geoIp, Instant now) {
        List<Notice> notices = new ArrayList<>();
        if (!database.reachable()) {
            notices.add(new Notice("error", "The database does not answer. Check that PostgreSQL runs and the Core's "
                    + "database settings are right."));
        } else if (database.pool() != null && database.pool().waiting() > 0) {
            notices.add(new Notice("warning", database.pool().waiting() + " requests wait for a database connection; "
                    + "the database is busy or slow."));
        }
        if (list.stream().noneMatch(server -> server.connected() && server.role() == ServerRole.GATEWAY)
                && list.stream().anyMatch(server -> server.role() == ServerRole.GATEWAY)) {
            notices.add(new Notice("error", "No proxy is connected: logins are not checked against bans."));
        }
        for (Server server : list) {
            if (!server.connected()) {
                notices.add(new Notice("warning", "“" + server.name() + "” is not connected"
                        + (server.lastSeen() == null ? " and never was." : ".")));
            }
        }
        if (!properties.console().secure() && !isLocal(properties.console().publicUrl().getHost())) {
            notices.add(new Notice("warning", "The Console is not reached over HTTPS. Put a reverse proxy with HTTPS in "
                    + "front of the Core and set ARGOS_PUBLIC_URL to its https address."));
        }
        long broken = panoptes.lists().stream().filter(wordList -> wordList.enabled() && wordList.error() != null).count();
        if (broken > 0) {
            notices.add(new Notice("warning", broken + (broken == 1 ? " word list" : " word lists")
                    + " could not be loaded; see Panoptes."));
        }
        if (geoIp.error() != null) {
            notices.add(new Notice("warning", "GeoIP databases could not be downloaded: " + geoIp.error()));
        }
        for (GeoIp.Database old : geoIp.databases()) {
            if (old.builtAt().isBefore(now.minus(STALE_GEOIP))) {
                notices.add(new Notice("warning", "The GeoIP database " + old.type() + " is more than "
                        + STALE_GEOIP.toDays() + " days old; MaxMind's licence asks for the current one. Set "
                        + "ARGOS_MAXMIND_ACCOUNT_ID and ARGOS_MAXMIND_LICENSE_KEY, or replace the file."));
            }
        }
        return notices;
    }

    private static boolean isLocal(String host) {
        return host == null || host.equals("localhost") || host.equals("127.0.0.1") || host.equals("[::1]");
    }
}
