package dev.argos.core.ingest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.ip.IpHashKey;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.ServerRole;
import java.net.InetAddress;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class SessionIngestTest extends CoreIntegrationTest {

    @Autowired
    IpHashKey ipHashKey;

    @Test
    void addressIsHashedAndNeverStored() throws Exception {
        TestPlayer player = player("Ses");
        CoreClient gateway = connected(GATEWAY_TOKEN, ServerRole.GATEWAY);

        JsonObject data = new JsonObject();
        data.addProperty("ip", "198.51.100.23");
        data.addProperty("protocolVersion", 775);
        gateway.send(Events.player(EventTypes.SESSION_START, player.id(), player.name(), data));
        awaitUntil(() -> sessionCount(player) == 1);

        String expectedHash = ipHashKey.hasher().hash(InetAddress.ofLiteral("198.51.100.23"));
        assertEquals(expectedHash, jdbc.sql("""
                SELECT h.ip_hmac FROM sessions s JOIN ip_hashes h ON h.id = s.ip_hash_id WHERE s.player_uuid = ?
                """).param(player.id()).query(String.class).single());
        assertEquals("775", jdbc.sql("SELECT client_version FROM sessions WHERE player_uuid = ?")
                .param(player.id()).query(String.class).single());
        String storedEvent = jdbc.sql("SELECT data::text FROM events WHERE player_uuid = ? AND type = 'session_start'")
                .param(player.id()).query(String.class).single();
        assertFalse(storedEvent.contains("198.51.100.23"), storedEvent);
    }

    /** Events kept over a restart have no address any more, and those of older plugins a hash of the subnet. */
    @Test
    void hashAloneIsEnoughAndTheSubnetIsDropped() throws Exception {
        TestPlayer player = player("Ses");
        CoreClient gateway = connected(GATEWAY_TOKEN, ServerRole.GATEWAY);
        String hash = ipHashKey.hasher().hash(InetAddress.ofLiteral("198.51.100.25"));

        JsonObject data = new JsonObject();
        data.addProperty("ipHash", hash);
        data.addProperty("subnetHash", "hash-of-the-subnet");
        gateway.send(Events.player(EventTypes.SESSION_START, player.id(), player.name(), data));
        awaitUntil(() -> sessionCount(player) == 1);

        assertEquals(hash, jdbc.sql("""
                SELECT h.ip_hmac FROM sessions s JOIN ip_hashes h ON h.id = s.ip_hash_id WHERE s.player_uuid = ?
                """).param(player.id()).query(String.class).single());
        String storedEvent = jdbc.sql("SELECT data::text FROM events WHERE player_uuid = ? AND type = 'session_start'")
                .param(player.id()).query(String.class).single();
        assertFalse(storedEvent.contains("hash-of-the-subnet"), storedEvent);
    }

    @Test
    void clientInfoAndEndCompleteTheSession() throws Exception {
        TestPlayer player = player("Ses");
        CoreClient gateway = connected(GATEWAY_TOKEN, ServerRole.GATEWAY);

        gateway.send(Events.player(EventTypes.SESSION_START, player.id(), player.name(), new JsonObject()));
        JsonObject info = new JsonObject();
        info.addProperty("brand", "fabric");
        gateway.send(Events.player(EventTypes.CLIENT_INFO, player.id(), player.name(), info));
        gateway.send(Events.player(EventTypes.SESSION_END, player.id(), player.name(), null));

        awaitUntil(() -> jdbc.sql("SELECT count(*) FROM sessions WHERE player_uuid = ? AND ended_at IS NOT NULL")
                .param(player.id()).query(Integer.class).single() == 1);
        assertEquals("fabric", jdbc.sql("SELECT client_brand FROM sessions WHERE player_uuid = ?")
                .param(player.id()).query(String.class).single());
    }

    @Test
    void agentInNetworkModeCannotStartSessions() throws Exception {
        TestPlayer player = player("Ses");
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);

        JsonObject data = new JsonObject();
        data.addProperty("ip", "198.51.100.24");
        agent.send(Events.player(EventTypes.SESSION_START, player.id(), player.name(), data));
        agent.send(Events.player(EventTypes.PLAYER_JOIN, player.id(), player.name(), null));
        awaitUntil(() -> jdbc.sql("SELECT count(*) FROM events WHERE player_uuid = ?").param(player.id())
                .query(Integer.class).single() == 2);

        assertEquals(0, sessionCount(player));
        String storedEvent = jdbc.sql("SELECT data::text FROM events WHERE player_uuid = ? AND type = 'session_start'")
                .param(player.id()).query(String.class).single();
        assertNotNull(storedEvent);
        assertTrue(!storedEvent.contains("198.51.100.24"), storedEvent);
    }

    private int sessionCount(TestPlayer player) {
        return jdbc.sql("SELECT count(*) FROM sessions WHERE player_uuid = ?").param(player.id())
                .query(Integer.class).single();
    }
}
