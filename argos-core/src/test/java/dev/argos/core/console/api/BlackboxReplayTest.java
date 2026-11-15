package dev.argos.core.console.api;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.core.CoreIntegrationTest;
import dev.argos.core.RecordingLogger;
import dev.argos.core.blackbox.BlackboxStore;
import dev.argos.core.console.auth.TestAccounts;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.staff.TestRoles;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.replay.ReplayPack;
import dev.argos.protocol.replay.TerrainCodec;
import dev.argos.protocol.rpc.Topics;
import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Blackbox recordings with their replay: kept as sent, checked first, and played on the server the viewer is on. */
class BlackboxReplayTest extends CoreIntegrationTest {

    @Autowired
    BlackboxStore blackbox;

    @Autowired
    TestAccounts accounts;

    @Autowired
    OnlinePlayers online;

    @Test
    void aReplayIsKeptPackedAndABrokenOneIsDropped() throws Exception {
        TestPlayer target = player("Rpl");
        CoreClient agent = connected(AGENT_TOKEN, ServerRole.AGENT);
        byte[] packed = replay(target);

        agent.send(Events.player(EventTypes.BLACKBOX, target.id(), target.name(), recording("flag", packed)));
        agent.send(Events.player(EventTypes.BLACKBOX, target.id(), target.name(), recording("report", bomb())));
        agent.send(Events.player(EventTypes.CHAT, target.id(), target.name(), new JsonObject()));
        awaitUntil(() -> jdbc.sql("SELECT count(*) FROM events WHERE player_uuid = ? AND type = 'chat'")
                .param(target.id()).query(Integer.class).single() == 1);

        var listed = blackbox.of(target.id(), Instant.now().minus(Duration.ofHours(1)), Instant.now().plusSeconds(60));
        assertEquals(1, listed.size(), "the one that unpacks beyond the limits is dropped");
        assertTrue(listed.getFirst().replay());
        assertEquals(1, listed.getFirst().hits());
        assertArrayEquals(packed, blackbox.replay(listed.getFirst().id()).orElseThrow().packed());
        assertFalse(blackbox.find(listed.getFirst().id()).orElseThrow().data().contains("\"replay\""),
                "the case's data does not carry the replay twice");
    }

    @Test
    void theServerTheViewerIsOnPreparesItThenItStarts() throws Exception {
        TestPlayer target = player("Rpl");
        AtomicReference<JsonObject> prepared = new AtomicReference<>();
        AtomicReference<JsonObject> started = new AtomicReference<>();
        CoreClient agent = client(AGENT_TOKEN, ServerRole.AGENT, new RecordingLogger());
        agent.onPush(Topics.BLACKBOX_REPLAY, prepared::set);
        agent.onPush(Topics.BLACKBOX_REPLAY_START, started::set);
        agent.start();
        awaitUntil(agent::isConnected);
        byte[] packed = replay(target);
        agent.send(Events.player(EventTypes.BLACKBOX, target.id(), target.name(), recording("flag", packed)));
        awaitUntil(() -> !blackbox.of(target.id(), Instant.now().minus(Duration.ofHours(1)),
                Instant.now().plusSeconds(60)).isEmpty());
        long id = blackbox.of(target.id(), Instant.now().minus(Duration.ofHours(1)), Instant.now().plusSeconds(60))
                .getFirst().id();
        TestPlayer member = staffMember(TestRoles.SUPPORTER);
        ConsoleHttp browser = loggedIn(member);
        String base = "/api/blackbox/" + id;

        ConsoleHttp.Response offline = browser.post(base + "/prepare", null);
        assertEquals(400, offline.status());
        assertTrue(offline.json().get("message").getAsString().contains("not on the network"));
        assertEquals("none", browser.get(base + "/replay").json().get("state").getAsString());

        online.at(member.id(), "test-lobby");
        assertEquals(400, browser.post(base + "/watch", null).status(), "not prepared yet");
        ConsoleHttp.Response preparing = browser.post(base + "/prepare", null);
        assertEquals(200, preparing.status(), preparing.body().toString());
        assertEquals("preparing", preparing.json().get("state").getAsString());
        assertEquals("test-lobby", preparing.json().get("server").getAsString());
        awaitUntil(() -> prepared.get() != null);
        assertEquals(member.id().toString(), prepared.get().get("viewer").getAsString());
        assertArrayEquals(packed, Base64.getDecoder().decode(prepared.get().get("replay").getAsString()));

        agent.send(Events.player(EventTypes.BLACKBOX_REPLAY_STATUS, member.id(), member.name(), status(id, "preparing",
                0.4)));
        awaitUntil(() -> statusOf(browser, base).get("progress").getAsDouble() == 0.4);
        agent.send(Events.player(EventTypes.BLACKBOX_REPLAY_STATUS, member.id(), member.name(), status(id + 1, "ready",
                1)));
        agent.send(Events.player(EventTypes.BLACKBOX_REPLAY_STATUS, member.id(), member.name(), status(id, "ready", 1)));
        awaitUntil(() -> statusOf(browser, base).get("state").getAsString().equals("ready"));

        online.at(member.id(), "somewhere-else");
        assertEquals(400, browser.post(base + "/watch", null).status(), "no Agent where they are now");
        online.at(member.id(), "test-lobby");
        ConsoleHttp.Response watching = browser.post(base + "/watch", null);

        assertEquals(200, watching.status(), watching.body().toString());
        assertEquals("watching", watching.json().get("state").getAsString());
        awaitUntil(() -> started.get() != null);
        assertEquals(id, started.get().get("recording").getAsLong());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'blackbox_watched' AND actor_uuid = ?")
                .param(member.id()).query(Integer.class).single());
        assertEquals(0, jdbc.sql("SELECT count(*) FROM events WHERE player_uuid = ? AND type = 'blackbox_replay_status'")
                .param(member.id()).query(Integer.class).single(), "progress is not kept");
    }

    private static JsonObject statusOf(ConsoleHttp browser, String base) {
        try {
            return browser.get(base + "/replay").json();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static JsonObject status(long recording, String state, double progress) {
        JsonObject data = new JsonObject();
        data.addProperty("recording", recording);
        data.addProperty("state", state);
        data.addProperty("progress", progress);
        return data;
    }

    private ConsoleHttp loggedIn(TestPlayer member) throws Exception {
        byte[] secret = accounts.createActive(member.id());
        ConsoleHttp browser = new ConsoleHttp(port);
        ConsoleHttp.Response started = browser.post("/api/auth/login", Map.of("name", member.name(),
                "password", TestAccounts.PASSWORD));
        browser.post("/api/auth/code", Map.of("challenge", started.json().get("challenge").getAsString(),
                "code", TestAccounts.code(secret, 0)));
        return browser;
    }

    private static JsonObject recording(String trigger, byte[] packed) {
        JsonObject data = new JsonObject();
        data.addProperty("version", ReplayPack.VERSION);
        data.addProperty("trigger", trigger);
        data.addProperty("detail", "argos: Reach");
        data.addProperty("world", "world");
        long now = System.currentTimeMillis();
        data.addProperty("start", now - 60_000);
        data.addProperty("end", now);
        JsonArray hits = new JsonArray();
        JsonObject hit = new JsonObject();
        hit.addProperty("t", 58_000);
        hit.addProperty("other", "Victim");
        hit.addProperty("entity", "PLAYER");
        hit.addProperty("distance", 3.9);
        hit.addProperty("damage", 6);
        hits.add(hit);
        data.add("hits", hits);
        data.add("hurt", new JsonArray());
        data.addProperty("replay", Base64.getEncoder().encodeToString(packed));
        return data;
    }

    private static byte[] replay(TestPlayer target) throws Exception {
        JsonObject description = new JsonObject();
        description.addProperty("world", "world");
        description.addProperty("subject", target.id().toString());
        TerrainCodec.ColumnBuilder column = new TerrainCodec.ColumnBuilder(0, 0, 60, 1);
        for (int i = 0; i < 256; i++) {
            column.next(0);
        }
        return ReplayPack.pack(description, TerrainCodec.encode(List.of(column.build(List.of("minecraft:stone")))));
    }

    /** Small packed, far beyond the limit unpacked. */
    private static byte[] bomb() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(bytes)) {
            out.write(new byte[] {0x41, 0x52, 0x47, 0x52, 2, 0, 0, 0, 2, '{', '}'});
            byte[] zeros = new byte[1024 * 1024];
            for (int i = 0; i < 100; i++) {
                out.write(zeros);
            }
        }
        return bytes.toByteArray();
    }
}
