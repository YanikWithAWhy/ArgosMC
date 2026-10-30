package dev.argos.core.connections;

import dev.argos.protocol.Push;
import dev.argos.protocol.rpc.Payloads;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** All Agents and Gateways that are connected right now, for pushing messages to them. */
@Component
public class ConnectionRegistry {

    private static final Logger log = LoggerFactory.getLogger(ConnectionRegistry.class);

    private final Map<String, Connection> connections = new ConcurrentHashMap<>();

    void add(Connection connection) {
        connections.put(connection.session().getId(), connection);
    }

    /** Closes the other connections of the same server; there should only ever be one. */
    void replaceOthers(Connection connection) {
        for (Connection other : connections.values()) {
            if (other != connection && other.server().id() == connection.server().id()) {
                log.warn("'{}' connected again while still connected; closing the older connection. If this repeats, "
                        + "two servers use the same token.", connection.server().name());
                connections.remove(other.session().getId());
                other.close(dev.argos.protocol.CloseCodes.REPLACED, "another connection with this token took over");
            }
        }
    }

    void remove(String sessionId) {
        connections.remove(sessionId);
    }

    /** Closes the connections of a server, e.g. after its token was revoked. */
    public void disconnect(long serverId, int code, String reason) {
        for (Connection connection : connections.values()) {
            if (connection.server().id() == serverId) {
                connection.close(code, reason);
            }
        }
    }

    /** The connections that are open right now. */
    public java.util.List<Connection> open() {
        return connections.values().stream().filter(Connection::isOpen).toList();
    }

    /** Names of the servers connected right now. */
    public Set<String> connectedServers() {
        return connections.values().stream().filter(Connection::isOpen).map(c -> c.server().name())
                .collect(Collectors.toUnmodifiableSet());
    }

    public void push(String topic, Object payload) {
        push(connection -> true, topic, payload);
    }

    public void push(Predicate<Connection> recipients, String topic, Object payload) {
        Push push = new Push(topic, Payloads.toJson(payload));
        for (Connection connection : connections.values()) {
            if (!connection.isOpen() || !recipients.test(connection)) {
                continue;
            }
            try {
                connection.send(push);
            } catch (RuntimeException e) {
                log.warn("Could not push {} to '{}': {}", topic, connection.server().name(), e.getMessage());
            }
        }
    }
}
