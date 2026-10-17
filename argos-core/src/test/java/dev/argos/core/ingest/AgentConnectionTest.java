package dev.argos.core.ingest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.fail;

import dev.argos.common.CoreClient;
import dev.argos.common.CoreConnectionConfig;
import dev.argos.common.Events;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.Hello;
import dev.argos.protocol.ProtocolVersion;
import dev.argos.protocol.ServerRole;
import java.time.Duration;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The Phase 0 gate: Agents and Gateways connect to the Core with the real client and their events arrive. */
class AgentConnectionTest extends CoreIntegrationTest {

    @Value("${local.server.port}")
    int port;

    @Autowired
    JdbcClient jdbc;

    @Test
    void agentEventsAreStored() throws Exception {
        UUID player = UUID.randomUUID();
        try (CoreClient client = client(AGENT_TOKEN, ServerRole.AGENT, new RecordingLogger())) {
            client.start();
            client.send(Events.server(EventTypes.SERVER_START, null));
            client.send(Events.player(EventTypes.PLAYER_JOIN, player, "Steve", null));
            client.send(Events.player(EventTypes.PLAYER_QUIT, player, "Steve", null));

            awaitUntil(() -> eventCount(player) == 2);
        }

        assertEquals("Steve", jdbc.sql("SELECT name FROM players WHERE uuid = ?").param(player)
                .query(String.class).single());
        assertEquals("test-lobby", jdbc.sql("""
                SELECT s.name FROM events e JOIN servers s ON s.id = e.server_id
                WHERE e.player_uuid = ? LIMIT 1
                """).param(player).query(String.class).single());
    }

    @Test
    void gatewayEventsAreStored() throws Exception {
        UUID player = UUID.randomUUID();
        try (CoreClient client = client(GATEWAY_TOKEN, ServerRole.GATEWAY, new RecordingLogger())) {
            client.start();
            client.send(Events.player(EventTypes.PROXY_LOGIN, player, "Alex", null));

            awaitUntil(() -> eventCount(player) == 1);
        }

        assertEquals("Velocity", jdbc.sql("SELECT platform FROM servers WHERE name = 'test-proxy'")
                .query(String.class).single());
    }

    @Test
    void unknownTokenIsRejected() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        try (CoreClient client = client("not-a-token", ServerRole.AGENT, logger)) {
            client.start();

            awaitUntil(() -> logger.warned("HTTP 401"));
            assertFalse(client.isConnected());
        }
    }

    @Test
    void tokenOfAnotherRoleIsRejected() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        try (CoreClient client = client(GATEWAY_TOKEN, ServerRole.AGENT, logger)) {
            client.start();

            awaitUntil(() -> logger.warned("4004"));
            assertFalse(client.isConnected());
        }
    }

    private CoreClient client(String token, ServerRole role, RecordingLogger logger) {
        CoreConnectionConfig config = CoreConnectionConfig.of("ws://localhost:" + port + "/agent", token);
        String platform = role == ServerRole.AGENT ? "Paper" : "Velocity";
        return new CoreClient(config, new Hello(ProtocolVersion.CURRENT, role, platform, "test", "test"), logger);
    }

    private int eventCount(UUID player) {
        return jdbc.sql("SELECT count(*) FROM events WHERE player_uuid = ?").param(player)
                .query(Integer.class).single();
    }

    private static void awaitUntil(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                fail("Condition not met within 15 seconds");
            }
            Thread.sleep(50);
        }
    }
}
