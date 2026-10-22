package dev.argos.core.console.api;

import com.google.gson.JsonObject;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.servers.ServerRegistry;
import dev.argos.core.servers.ServerRegistry.ServerDetails;
import dev.argos.core.staff.Permission;
import dev.argos.protocol.CloseCodes;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.ErrorCodes;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The servers allowed to connect to the Core and their tokens. Managers only. */
@RestController
@RequestMapping("/api/servers")
class ServerController {

    private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9_-]{0,31}");

    private final ServerRegistry servers;
    private final ConnectionRegistry connections;
    private final AuditLog audit;
    private final Access access;

    ServerController(ServerRegistry servers, ConnectionRegistry connections, AuditLog audit, Access access) {
        this.servers = servers;
        this.connections = connections;
        this.audit = audit;
        this.access = access;
    }

    record AddRequest(String name, ServerRole role) {
    }

    /** Shown once; only its hash is stored. */
    record Token(String name, String token) {
    }

    @GetMapping
    List<Views.Server> list(ConsoleUser user) {
        access.require(user, Permission.SERVERS_MANAGE);
        Set<String> connected = connections.connectedServers();
        return servers.all().stream()
                .map(s -> new Views.Server(s.name(), s.role(), s.platform(), s.platformVersion(), s.pluginVersion(),
                        s.protocolVersion(), s.inGamePunishments(), s.createdAt(), s.lastSeen(), s.revokedAt(),
                        connected.contains(s.name())))
                .toList();
    }

    @PostMapping
    Token add(ConsoleUser user, @RequestBody AddRequest request) {
        access.requireStepUp(user, Permission.SERVERS_MANAGE);
        String name = request.name() == null ? "" : request.name().strip().toLowerCase(Locale.ROOT);
        if (!NAME.matcher(name).matches()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST,
                    "Use 1 to 32 lowercase letters, digits, - or _, like the server's name in the proxy config");
        }
        if (request.role() == null) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Choose agent or gateway");
        }
        if (servers.exists(name)) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "There is a server called " + name + " already");
        }
        String token = servers.register(name, request.role());
        record(user, "server_added", name);
        return new Token(name, token);
    }

    /** A new token; the old one stops working and the server is disconnected until it uses the new one. */
    @PostMapping("/{name}/token")
    Token rotate(ConsoleUser user, @PathVariable String name) {
        access.requireStepUp(user, Permission.SERVERS_MANAGE);
        ServerDetails server = find(name);
        String token = servers.rotateToken(server.name()).orElseThrow();
        connections.disconnect(server.id(), CloseCodes.TOKEN_REVOKED, "token replaced");
        record(user, "server_token_rotated", server.name());
        return new Token(server.name(), token);
    }

    @DeleteMapping("/{name}")
    void revoke(ConsoleUser user, @PathVariable String name) {
        access.requireStepUp(user, Permission.SERVERS_MANAGE);
        ServerDetails server = find(name);
        if (servers.revoke(server.name())) {
            connections.disconnect(server.id(), CloseCodes.TOKEN_REVOKED, "token revoked");
            record(user, "server_revoked", server.name());
        }
    }

    private ServerDetails find(String name) {
        return servers.all().stream().filter(s -> s.name().equalsIgnoreCase(name)).findFirst()
                .orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "There is no server called " + name));
    }

    private void record(ConsoleUser user, String action, String server) {
        JsonObject details = new JsonObject();
        details.addProperty("server", server);
        audit.record(user.id(), action, null, details);
    }
}
