package dev.argos.core.connections;

import dev.argos.core.servers.RegisteredServer;
import dev.argos.protocol.Hello;
import dev.argos.protocol.Message;
import dev.argos.protocol.MessageCodec;
import java.io.IOException;
import java.io.UncheckedIOException;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

/** A connected Agent or Gateway that has introduced itself with a {@link Hello}. */
public final class Connection {

    private final WebSocketSession session;
    private final RegisteredServer server;
    private final Hello hello;
    private final java.time.Instant connectedAt = java.time.Instant.now();

    Connection(WebSocketSession session, RegisteredServer server, Hello hello) {
        this.session = session;
        this.server = server;
        this.hello = hello;
    }

    public RegisteredServer server() {
        return server;
    }

    public Hello hello() {
        return hello;
    }

    public java.time.Instant connectedAt() {
        return connectedAt;
    }

    /** Thread-safe: the session is wrapped so pushes from other threads do not collide with replies. */
    public void send(Message message) {
        try {
            session.sendMessage(new TextMessage(MessageCodec.encode(message)));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not send to " + server.name(), e);
        }
    }

    void close(int code, String reason) {
        try {
            session.close(new CloseStatus(code, reason));
        } catch (IOException e) {
            // Gone already.
        }
    }

    boolean isOpen() {
        return session.isOpen();
    }

    WebSocketSession session() {
        return session;
    }
}
