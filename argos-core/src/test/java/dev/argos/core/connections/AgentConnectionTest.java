package dev.argos.core.connections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.RecordingLogger;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.ServerRole;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Agents and Gateways connect with the real client, and their events arrive. */
class AgentConnectionTest extends CoreIntegrationTest {

    @Test
    void agentEventsAreStored() throws Exception {
        UUID player = UUID.randomUUID();
        CoreClient client = connected(AGENT_TOKEN, ServerRole.AGENT);
        client.send(Events.server(EventTypes.SERVER_START, null));
        client.send(Events.player(EventTypes.PLAYER_JOIN, player, "Steve", null));
        client.send(Events.player(EventTypes.PLAYER_QUIT, player, "Steve", null));

        awaitUntil(() -> eventCount(player) == 2);

        assertEquals("Steve", jdbc.sql("SELECT name FROM players WHERE uuid = ?").param(player)
                .query(String.class).single());
        assertEquals("test-lobby", jdbc.sql("""
                SELECT s.name FROM events e JOIN servers s ON s.id = e.server_id
                WHERE e.player_uuid = ? LIMIT 1
                """).param(player).query(String.class).single());
    }

    @Test
    void gatewayRecordsItsPlatform() throws Exception {
        connected(GATEWAY_TOKEN, ServerRole.GATEWAY);

        assertEquals("Velocity", jdbc.sql("SELECT platform FROM servers WHERE name = 'test-proxy'")
                .query(String.class).single());
    }

    @Test
    void unknownTokenIsRejected() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        CoreClient client = client("not-a-token", ServerRole.AGENT, logger);
        client.start();

        awaitUntil(() -> logger.warned("HTTP 401"));
        assertFalse(client.isConnected());
    }

    @Test
    void tokenOfAnotherRoleIsRejected() throws Exception {
        RecordingLogger logger = new RecordingLogger();
        CoreClient client = client(GATEWAY_TOKEN, ServerRole.AGENT, logger);
        client.start();

        awaitUntil(() -> logger.warned("4004"));
        assertFalse(client.isConnected());
    }

    private int eventCount(UUID player) {
        return jdbc.sql("SELECT count(*) FROM events WHERE player_uuid = ?").param(player)
                .query(Integer.class).single();
    }
}
