package dev.argos.core.console.api;

import dev.argos.core.console.api.ServerRegistration.Token;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.staff.Permission;
import dev.argos.protocol.ServerRole;
import java.util.List;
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

    private final ServerRegistration servers;
    private final Access access;

    ServerController(ServerRegistration servers, Access access) {
        this.servers = servers;
        this.access = access;
    }

    record AddRequest(String name, ServerRole role) {
    }

    @GetMapping
    List<Views.Server> list(ConsoleUser user) {
        access.require(user, Permission.SERVERS_MANAGE);
        return servers.list();
    }

    @PostMapping
    Token add(ConsoleUser user, @RequestBody AddRequest request) {
        access.requireStepUp(user, Permission.SERVERS_MANAGE);
        return servers.add(user.id(), request.name(), request.role());
    }

    @PostMapping("/{name}/token")
    Token rotate(ConsoleUser user, @PathVariable String name) {
        access.requireStepUp(user, Permission.SERVERS_MANAGE);
        return servers.renewToken(user.id(), name);
    }

    @DeleteMapping("/{name}")
    void revoke(ConsoleUser user, @PathVariable String name) {
        access.requireStepUp(user, Permission.SERVERS_MANAGE);
        servers.revoke(user.id(), name);
    }
}
