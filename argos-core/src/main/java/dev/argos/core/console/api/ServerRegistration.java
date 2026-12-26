package dev.argos.core.console.api;

import com.google.gson.JsonObject;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.core.connections.RequestException;
import dev.argos.core.servers.ServerRegistry;
import dev.argos.core.servers.ServerRegistry.ServerDetails;
import dev.argos.protocol.CloseCodes;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.ErrorCodes;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Registers servers for the Console and the onboarding, which check on their own who may do it.
 */
@Component
class ServerRegistration {

    private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9_-]{0,31}");

    private final ServerRegistry servers;
    private final ConnectionRegistry connections;
    private final AuditLog audit;

    ServerRegistration(ServerRegistry servers, ConnectionRegistry connections, AuditLog audit) {
        this.servers = servers;
        this.connections = connections;
        this.audit = audit;
    }

    /** Shown once; only its hash is stored. */
    record Token(String name, String token) {
    }

    List<Views.Server> list() {
        Set<String> connected = connections.connectedServers();
        return servers.all().stream()
                .map(s -> new Views.Server(s.name(), s.role(), s.platform(), s.platformVersion(), s.pluginVersion(),
                        s.protocolVersion(), s.inGamePunishments(), s.createdAt(), s.lastSeen(), s.revokedAt(),
                        connected.contains(s.name())))
                .toList();
    }

    /** @param actor {@code null} during the onboarding, when nobody is logged in yet */
    Token add(UUID actor, String wanted, ServerRole role) {
        String name = wanted == null ? "" : wanted.strip().toLowerCase(Locale.ROOT);
        if (!NAME.matcher(name).matches()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST,
                    "Use 1 to 32 lowercase letters, digits, - or _, like the server's name in the proxy config");
        }
        if (role == null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Choose agent or gateway");
        }
        if (servers.exists(name)) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "There is a server called " + name + " already");
        }
        String token = servers.register(name, role);
        record(actor, "server_added", name);
        return new Token(name, token);
    }

    /** A new token; the old one stops working and the server is disconnected until it uses the new one. */
    Token renewToken(UUID actor, String name) {
        ServerDetails server = find(name);
        String token = servers.rotateToken(server.name()).orElseThrow();
        connections.disconnect(server.id(), CloseCodes.TOKEN_REVOKED, "token replaced");
        record(actor, "server_token_rotated", server.name());
        return new Token(server.name(), token);
    }

    void revoke(UUID actor, String name) {
        ServerDetails server = find(name);
        if (servers.revoke(server.name())) {
            connections.disconnect(server.id(), CloseCodes.TOKEN_REVOKED, "token revoked");
            record(actor, "server_revoked", server.name());
        }
    }

    /** Takes back a server that never connected, e.g. one with a typo in its name. */
    void remove(UUID actor, String name) {
        ServerDetails server = requireUnused(name);
        if (servers.removeUnused(server.name())) {
            record(actor, "server_removed", server.name());
        }
    }

    /** @return the server, if it never connected; the others are only changed by someone who is logged in */
    ServerDetails requireUnused(String name) {
        ServerDetails server = find(name);
        if (server.lastSeen() != null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, server.name() + " has connected before. Log in to "
                    + "change it under Servers");
        }
        return server;
    }

    private ServerDetails find(String name) {
        return servers.all().stream().filter(s -> s.name().equalsIgnoreCase(name)).findFirst()
                .orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "There is no server called " + name));
    }

    private void record(UUID actor, String action, String server) {
        JsonObject details = new JsonObject();
        details.addProperty("server", server);
        if (actor == null) {
            details.addProperty("source", "onboarding");
        }
        audit.record(actor, action, null, details);
    }
}
