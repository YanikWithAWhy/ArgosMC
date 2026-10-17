package dev.argos.core.ingest;

import dev.argos.core.servers.RegisteredServer;
import dev.argos.core.servers.ServerRegistry;
import dev.argos.protocol.Ack;
import dev.argos.protocol.CloseCodes;
import dev.argos.protocol.EventBatch;
import dev.argos.protocol.Hello;
import dev.argos.protocol.Message;
import dev.argos.protocol.MessageCodec;
import dev.argos.protocol.ProtocolException;
import dev.argos.protocol.ProtocolVersion;
import dev.argos.protocol.Welcome;
import java.io.IOException;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * One connection per Agent or Gateway. The first message must be a {@link Hello}; after the {@link Welcome}
 * every {@link EventBatch} is stored and acknowledged.
 */
@Component
class AgentSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(AgentSocketHandler.class);
    private static final String HELLO_ATTRIBUTE = "argos.hello";

    private final ServerRegistry servers;
    private final EventStore events;
    private final String coreVersion;

    AgentSocketHandler(ServerRegistry servers, EventStore events, ObjectProvider<BuildProperties> buildProperties) {
        this.servers = servers;
        this.events = events;
        this.coreVersion = buildProperties.stream().map(BuildProperties::getVersion).findFirst().orElse("dev");
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage text) throws IOException {
        RegisteredServer server = (RegisteredServer) session.getAttributes().get(TokenHandshakeInterceptor.SERVER_ATTRIBUTE);
        Message message;
        try {
            message = MessageCodec.decode(text.getPayload());
        } catch (ProtocolException e) {
            close(session, CloseCodes.INVALID_MESSAGE, e.getMessage());
            return;
        }

        if (!session.getAttributes().containsKey(HELLO_ATTRIBUTE)) {
            if (message instanceof Hello hello) {
                onHello(session, server, hello);
            } else {
                close(session, CloseCodes.INVALID_MESSAGE, "expected hello first");
            }
            return;
        }

        if (message instanceof EventBatch batch) {
            events.store(server, batch.events());
            session.sendMessage(new TextMessage(MessageCodec.encode(new Ack(batch.sequence()))));
        } else {
            close(session, CloseCodes.INVALID_MESSAGE, "unexpected " + message.getClass().getSimpleName());
        }
    }

    private void onHello(WebSocketSession session, RegisteredServer server, Hello hello) throws IOException {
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
        session.getAttributes().put(HELLO_ATTRIBUTE, hello);
        servers.recordHello(server.id(), hello);
        session.sendMessage(new TextMessage(MessageCodec.encode(
                new Welcome(ProtocolVersion.CURRENT, server.name(), coreVersion))));
        log.info("{} '{}' connected ({} {}, Argos {})", roleName(server), server.name(), hello.platform(),
                hello.platformVersion(), hello.pluginVersion());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        RegisteredServer server = (RegisteredServer) session.getAttributes().get(TokenHandshakeInterceptor.SERVER_ATTRIBUTE);
        if (server != null && session.getAttributes().containsKey(HELLO_ATTRIBUTE)) {
            log.info("{} '{}' disconnected ({})", roleName(server), server.name(), status.getCode());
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
