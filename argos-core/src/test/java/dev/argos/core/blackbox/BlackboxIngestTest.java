package dev.argos.core.blackbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.ServerRole;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Blackbox recordings from the Agent land in their own table; anything else is dropped. These are as Agents sent them
 * before in-game replays; {@code BlackboxReplayTest} has the newer ones.
 */
class BlackboxIngestTest extends CoreIntegrationTest {

    @Autowired
    BlackboxStore blackbox;

    @Test
    void recordingsAreStoredAndListedForThePlayer() throws Exception {
        TestPlayer target = player("Box");
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);

        agent.send(Events.player(EventTypes.BLACKBOX, target.id(), target.name(), recording("flag", "grim: Reach", 300)));
        agent.send(Events.player(EventTypes.BLACKBOX, target.id(), target.name(), recording("anything", null, 10)));
        agent.send(Events.player(EventTypes.BLACKBOX, target.id(), target.name(), recording("report", "hacking", 5000)));
        agent.send(Events.player(EventTypes.CHAT, target.id(), target.name(), new JsonObject()));
        awaitUntil(() -> jdbc.sql("SELECT count(*) FROM events WHERE player_uuid = ? AND type = 'chat'")
                .param(target.id()).query(Integer.class).single() == 1);

        var listed = blackbox.of(target.id(), Instant.now().minus(Duration.ofHours(1)), Instant.now().plusSeconds(60));
        assertEquals(1, listed.size(), "an unknown trigger and a recording too long are dropped");
        assertEquals("flag", listed.getFirst().trigger());
        assertEquals("grim: Reach", listed.getFirst().detail());
        assertFalse(listed.getFirst().replay(), "no replay from before in-game replays");
        assertEquals(1, listed.getFirst().hits());
        assertEquals(0, jdbc.sql("SELECT count(*) FROM events WHERE player_uuid = ? AND type = 'blackbox'")
                .param(target.id()).query(Integer.class).single(), "not kept twice");
        assertEquals("test-lobby", blackbox.find(listed.getFirst().id()).orElseThrow().server());
    }

    private static JsonObject recording(String trigger, String detail, int samples) {
        JsonObject data = new JsonObject();
        data.addProperty("trigger", trigger);
        if (detail != null) {
            data.addProperty("detail", detail);
        }
        data.addProperty("world", "world");
        data.addProperty("start", System.currentTimeMillis() - samples * 100L);
        JsonArray list = new JsonArray();
        for (int i = 0; i < samples; i++) {
            JsonArray sample = new JsonArray();
            sample.add(i * 100);
            sample.add(i * 0.2);
            sample.add(64);
            sample.add(-i * 0.1);
            sample.add(90);
            sample.add(5);
            sample.add(1);
            list.add(sample);
        }
        data.add("samples", list);
        JsonArray hits = new JsonArray();
        JsonObject hit = new JsonObject();
        hit.addProperty("t", 1200);
        hit.addProperty("other", "Victim");
        hit.addProperty("entity", "PLAYER");
        hit.addProperty("distance", 3.4);
        hit.addProperty("damage", 4);
        hits.add(hit);
        data.add("hits", hits);
        data.add("hurt", new JsonArray());
        return data;
    }
}
