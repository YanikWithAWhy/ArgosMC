package dev.argos.core.ingest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.RecordingLogger;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.ServerRole;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The proxy and the game servers report the same players at the same time. Found by the load test: their batches
 * touched the players in opposite orders, deadlocked in the database, and the Core dropped the connection.
 */
class ConcurrentIngestTest extends CoreIntegrationTest {

    private static final int PLAYERS = 200;
    private static final int ROUNDS = 10;

    @Test
    void batchesNamingTheSamePlayersInOppositeOrderAreAllStored() throws Exception {
        List<TestPlayer> players = new ArrayList<>();
        for (int i = 0; i < PLAYERS; i++) {
            players.add(player("Con"));
        }
        RecordingLogger agentLog = new RecordingLogger();
        RecordingLogger proxyLog = new RecordingLogger();
        CoreClient agent = client(AGENT_TOKEN, ServerRole.AGENT, agentLog);
        CoreClient proxy = client(GATEWAY_TOKEN, ServerRole.GATEWAY, proxyLog);
        agent.start();
        proxy.start();
        awaitUntil(() -> agent.isConnected() && proxy.isConnected());

        for (int round = 0; round < ROUNDS; round++) {
            for (int i = 0; i < PLAYERS; i++) {
                agent.send(chat(players.get(i)));
                proxy.send(chat(players.get(PLAYERS - 1 - i)));
            }
        }
        String first = players.getFirst().name().substring(0, 3) + "%";
        awaitUntil(() -> jdbc.sql("""
                SELECT count(*) FROM events e JOIN players p ON p.uuid = e.player_uuid
                WHERE e.type = 'chat' AND p.name LIKE ?
                """).param(first).query(Integer.class).single() >= 2 * PLAYERS * ROUNDS);

        assertTrue(agent.isConnected() && proxy.isConnected());
        assertFalse(agentLog.warned("No connection") || proxyLog.warned("No connection"),
                "no connection was dropped on the way");
        agent.close();
        proxy.close();
    }

    private static com.google.gson.JsonObject message() {
        JsonObject data = new JsonObject();
        data.addProperty("message", "hello");
        return data;
    }

    private static dev.argos.protocol.Event chat(TestPlayer player) {
        return Events.player(EventTypes.CHAT, player.id(), player.name(), message());
    }
}
