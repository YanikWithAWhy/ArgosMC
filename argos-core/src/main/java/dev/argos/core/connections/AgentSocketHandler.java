package dev.argos.core.connections;

import dev.argos.core.CoreProperties;
import dev.argos.core.ingest.EventIngestor;
import dev.argos.core.ip.IpHashKey;
import dev.argos.core.servers.RegisteredServer;
import dev.argos.core.servers.ServerRegistry;
import dev.argos.core.status.EventStats;
import dev.argos.protocol.Ack;
import dev.argos.protocol.CloseCodes;
import dev.argos.protocol.EventBatch;
import dev.argos.protocol.Hello;
import dev.argos.protocol.Message;
import dev.argos.protocol.MessageCodec;
import dev.argos.protocol.ProtocolException;
import dev.argos.protocol.ProtocolVersion;
import dev.argos.protocol.Request;
import dev.argos.protocol.Welcome;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * One WebSocket per Agent or Gateway. The first message must be a {@link Hello}; after the {@link Welcome} the
 * server sends event batches and requests, and the Core pushes state changes.
 */
@Component
class AgentSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(AgentSocketHandler.class);
    private static final String SAFE_SESSION_ATTRIBUTE = "argos.safeSession";
    private static final String CONNECTION_ATTRIBUTE = "argos.connection";
    private static final int SEND_TIME_LIMIT_MILLIS = 10_000;
    private static final int SEND_BUFFER_LIMIT_BYTES = 32 * 1024 * 1024;
    /** A batch that loses a deadlock this often closes the connection; the server then sends it again. */
    private static final int INGEST_ATTEMPTS = 3;

    private final ServerRegistry servers;
    private final ConnectionRegistry connections;
    private final EventIngestor events;
    private final RequestDispatcher requests;
    private final IpHashKey ipHashKey;
    private final List<ConnectionListener> listeners;
    private final String coreVersion;
    /** The appeal page for the ban screen, {@code null} while appeals are off. */
    private final String appealUrl;
    private final EventStats stats;

    AgentSocketHandler(ServerRegistry servers, ConnectionRegistry connections, EventIngestor events,
            RequestDispatcher requests, IpHashKey ipHashKey, List<ConnectionListener> listeners,
            ObjectProvider<BuildProperties> buildProperties, CoreProperties properties, EventStats stats) {
        this.servers = servers;
        this.connections = connections;
        this.events = events;
        this.requests = requests;
        this.ipHashKey = ipHashKey;
        this.listeners = listeners;
        this.coreVersion = buildProperties.stream().map(BuildProperties::getVersion).findFirst().orElse("dev");
        String base = properties.console().publicUrl().toString().replaceAll("/+$", "");
        this.appealUrl = properties.appeals().enabled() ? base + "/appeal" : null;
        this.stats = stats;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        session.getAttributes().put(SAFE_SESSION_ATTRIBUTE,
                new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MILLIS, SEND_BUFFER_LIMIT_BYTES));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage text) throws IOException {
        Message message;
        try {
            message = MessageCodec.decode(text.getPayload());
        } catch (ProtocolException e) {
            close(session, CloseCodes.INVALID_MESSAGE, e.getMessage());
            return;
        }

        Connection connection = (Connection) session.getAttributes().get(CONNECTION_ATTRIBUTE);
        if (connection == null) {
            if (message instanceof Hello hello) {
                onHello(session, hello);
            } else {
                close(session, CloseCodes.INVALID_MESSAGE, "expected hello first");
            }
            return;
        }

        switch (message) {
            case EventBatch batch -> {
                ingest(connection, batch);
                connection.send(new Ack(batch.sequence()));
            }
            case Request request -> connection.send(requests.dispatch(connection, request));
            default -> close(session, CloseCodes.INVALID_MESSAGE, "unexpected " + message.getClass().getSimpleName());
        }
    }

    /**
     * Stores a batch, trying again when the database picked it as the loser of a deadlock. Should it fail every
     * time, the connection closes and the server sends the batch again after reconnecting.
     */
    private void ingest(Connection connection, EventBatch batch) {
        for (int attempt = 1; ; attempt++) {
            try {
                events.ingest(connection, batch.events());
                stats.received(connection.server().id(), connection.server().name(), batch.events().size(),
                        java.time.Instant.now());
                return;
            } catch (PessimisticLockingFailureException e) {
                if (attempt >= INGEST_ATTEMPTS) {
                    throw e;
                }
                log.debug("Batch {} of {} lost a deadlock, trying again", batch.sequence(),
                        connection.server().name());
                try {
                    Thread.sleep(ThreadLocalRandom.current().nextLong(10, 50L * attempt));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    private void onHello(WebSocketSession session, Hello hello) throws IOException {
        RegisteredServer server = (RegisteredServer) session.getAttributes().get(TokenHandshakeInterceptor.SERVER_ATTRIBUTE);
        if (hello.protocolVersion() != ProtocolVersion.CURRENT) {
            close(session, CloseCodes.UNSUPPORTED_PROTOCOL, "Core speaks protocol " + ProtocolVersion.CURRENT
                    + ", server sent " + hello.protocolVersion() + "; update Argos on both sides");
            return;
        }
        if (hello.role() != server.role()) {
            close(session, CloseCodes.ROLE_MISMATCH, "this token belongs to a " + roleName(server)
                    + ", not a " + hello.role().name().toLowerCase(Locale.ROOT));
            return;
        }

        java.util.Optional<Boolean> pinned = servers.standalone(server.id());
        if (pinned.isPresent() && pinned.get() != hello.standalone()) {
            close(session, CloseCodes.ROLE_MISMATCH, pinned.get()
                    ? "this token belongs to a standalone server; replace the token to use it behind a proxy"
                    : "this token belongs to a server behind a proxy; replace the token to run it standalone");
            return;
        }
        if (pinned.isEmpty()) {
            servers.pinStandalone(server.id(), hello.standalone());
        }

        WebSocketSession safeSession = (WebSocketSession) session.getAttributes().get(SAFE_SESSION_ATTRIBUTE);
        Connection connection = new Connection(safeSession, server, hello);
        session.getAttributes().put(CONNECTION_ATTRIBUTE, connection);
        servers.recordHello(server.id(), hello);
        connection.send(new Welcome(ProtocolVersion.CURRENT, server.name(), coreVersion,
                hello.handlesLogins() ? ipHashKey.base64() : null, appealUrl));
        // One connection per token: a second one takes over, so a stolen token does not go unnoticed.
        connections.replaceOthers(connection);
        // Register before sending the snapshots: a change in between then arrives twice, never not at all.
        connections.add(connection);
        listeners.forEach(listener -> listener.onConnected(connection));
        log.info("{} '{}' connected ({} {}, Argos {}{})", roleName(server), server.name(), hello.platform(),
                hello.platformVersion(), hello.pluginVersion(), hello.standalone() ? ", standalone" : "");
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        connections.remove(session.getId());
        Connection connection = (Connection) session.getAttributes().get(CONNECTION_ATTRIBUTE);
        if (connection != null) {
            log.info("{} '{}' disconnected ({})", roleName(connection.server()), connection.server().name(),
                    status.getCode());
        }
    }

    private static void close(WebSocketSession session, int code, String reason) throws IOException {
        log.warn("Closing connection {}: {}", session.getId(), reason);
        // Close reasons are limited to 123 bytes.
        session.close(new CloseStatus(code, reason.length() > 100 ? reason.substring(0, 100) : reason));
    }

    private static String roleName(RegisteredServer server) {
        return server.role().name().toLowerCase(Locale.ROOT);
    }
}
