package dev.argos.core.status;

import dev.argos.core.connections.Connection;
import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.core.notify.Notifications;
import dev.argos.core.servers.RegisteredServer;
import dev.argos.core.servers.ServerRegistry;
import dev.argos.core.servers.ServerRegistry.ServerDetails;
import dev.argos.protocol.ServerRole;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Notices servers and proxies that lose their connection and do not come back, for the Discord notifications. A
 * restart is over within {@link #GRACE} and stays quiet. Only servers seen since the Core started count, so a Core
 * that restarts does not report those that have yet to reconnect.
 */
@Component
class ServerOutages {

    static final Duration GRACE = Duration.ofMinutes(2);

    private final ConnectionRegistry connections;
    private final ServerRegistry servers;
    private final Notifications notifications;
    private Map<Long, RegisteredServer> connected = Map.of();
    private final Map<Long, Outage> outages = new HashMap<>();

    private record Outage(RegisteredServer server, Instant since, boolean told) {
    }

    ServerOutages(ConnectionRegistry connections, ServerRegistry servers, Notifications notifications) {
        this.connections = connections;
        this.servers = servers;
        this.notifications = notifications;
    }

    @Scheduled(fixedDelay = 10_000, initialDelay = 10_000)
    void check() {
        check(Instant.now());
    }

    synchronized void check(Instant now) {
        Map<Long, RegisteredServer> open = connections.open().stream().map(Connection::server)
                .collect(Collectors.toMap(RegisteredServer::id, Function.identity(), (one, same) -> one));
        connected.forEach((id, server) -> {
            if (!open.containsKey(id)) {
                outages.put(id, new Outage(server, now, false));
            }
        });
        connected = open;

        Map<String, Duration> back = new TreeMap<>();
        outages.values().removeIf(outage -> {
            boolean over = open.containsKey(outage.server().id());
            if (over && outage.told()) {
                back.put(title(outage.server()), Duration.between(outage.since(), now));
            }
            return over;
        });
        if (!back.isEmpty()) {
            notifications.serversBack(back);
        }
        tellLost(now);
    }

    private void tellLost(Instant now) {
        if (outages.values().stream().noneMatch(outage -> due(outage, now))) {
            return;
        }
        // A server taken off the network in the Console is gone on purpose.
        servers.all().stream().filter(server -> server.revokedAt() != null).map(ServerDetails::id)
                .forEach(outages::remove);
        Map<String, Instant> lost = new TreeMap<>();
        outages.replaceAll((id, outage) -> {
            if (!due(outage, now)) {
                return outage;
            }
            lost.put(title(outage.server()), outage.since());
            return new Outage(outage.server(), outage.since(), true);
        });
        if (!lost.isEmpty()) {
            notifications.serversLost(lost);
        }
    }

    private static boolean due(Outage outage, Instant now) {
        return !outage.told() && !outage.since().plus(GRACE).isAfter(now);
    }

    private static String title(RegisteredServer server) {
        return (server.role() == ServerRole.GATEWAY ? "Proxy " : "Server ") + server.name();
    }
}
