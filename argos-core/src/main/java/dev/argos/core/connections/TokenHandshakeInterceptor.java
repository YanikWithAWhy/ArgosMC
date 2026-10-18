package dev.argos.core.connections;

import dev.argos.core.servers.RegisteredServer;
import dev.argos.core.servers.ServerRegistry;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/** Rejects the WebSocket handshake unless it carries the token of a registered server. */
@Component
class TokenHandshakeInterceptor implements HandshakeInterceptor {

    static final String SERVER_ATTRIBUTE = "argos.server";

    private static final Logger log = LoggerFactory.getLogger(TokenHandshakeInterceptor.class);
    private static final String BEARER = "Bearer ";

    private final ServerRegistry registry;

    TokenHandshakeInterceptor(ServerRegistry registry) {
        this.registry = registry;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
            Map<String, Object> attributes) {
        String header = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        Optional<RegisteredServer> server = header != null && header.startsWith(BEARER)
                ? registry.authenticate(header.substring(BEARER.length()).trim())
                : Optional.empty();
        if (server.isEmpty()) {
            log.warn("Rejected connection from {}: missing or unknown token", request.getRemoteAddress());
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        attributes.put(SERVER_ATTRIBUTE, server.get());
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
            Exception exception) {
    }
}
