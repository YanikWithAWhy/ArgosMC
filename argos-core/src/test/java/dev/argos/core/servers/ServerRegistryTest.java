package dev.argos.core.servers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.core.CoreIntegrationTest;
import dev.argos.protocol.ServerRole;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class ServerRegistryTest extends CoreIntegrationTest {

    @Autowired
    ServerRegistry registry;

    @Autowired
    JdbcClient jdbc;

    @Test
    void registeredServerAuthenticatesWithItsToken() {
        String name = "server-" + UUID.randomUUID();

        String token = registry.register(name, ServerRole.AGENT);

        RegisteredServer server = registry.authenticate(token).orElseThrow();
        assertEquals(name, server.name());
        assertEquals(ServerRole.AGENT, server.role());
    }

    @Test
    void onlyTheHashOfTheTokenIsStored() {
        String name = "server-" + UUID.randomUUID();

        String token = registry.register(name, ServerRole.GATEWAY);

        String stored = jdbc.sql("SELECT token_hash FROM servers WHERE name = ?").param(name)
                .query(String.class).single();
        assertNotEquals(token, stored);
        assertTrue(token.startsWith("argos_"));
    }

    @Test
    void revokedServerCannotAuthenticate() {
        String name = "server-" + UUID.randomUUID();
        String token = registry.register(name, ServerRole.AGENT);

        jdbc.sql("UPDATE servers SET revoked_at = now() WHERE name = ?").param(name).update();

        assertTrue(registry.authenticate(token).isEmpty());
    }
}
