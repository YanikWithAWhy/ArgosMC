package dev.argos.core.connections;

import dev.argos.protocol.Push;
import dev.argos.protocol.rpc.Payloads;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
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

    void remove(String sessionId) {
        connections.remove(sessionId);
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
