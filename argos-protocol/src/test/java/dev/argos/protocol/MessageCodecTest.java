package dev.argos.protocol;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.PunishRequest;
import dev.argos.protocol.rpc.PunishmentInfo;
import dev.argos.protocol.rpc.Topics;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MessageCodecTest {

    @Test
    void helloSurvivesRoundTrip() {
        Hello hello = new Hello(ProtocolVersion.CURRENT, ServerRole.AGENT, true, false, "Paper", "26.3", "0.1.0");

        Hello decoded = (Hello) MessageCodec.decode(MessageCodec.encode(hello));

        assertEquals(hello, decoded);
        assertTrue(decoded.handlesLogins());
    }

    @Test
    void eventBatchKeepsEventsAndData() {
        JsonObject data = new JsonObject();
        data.addProperty("to", "lobby");
        Event withPlayer = new Event(UUID.randomUUID(), EventTypes.SERVER_SWITCH, 1_760_000_000_000L,
                UUID.randomUUID(), "Steve", data);
        Event withoutPlayer = new Event(UUID.randomUUID(), EventTypes.SERVER_START, 1_760_000_000_001L,
                null, null, null);
        EventBatch batch = new EventBatch(42, List.of(withPlayer, withoutPlayer));

        EventBatch decoded = (EventBatch) MessageCodec.decode(MessageCodec.encode(batch));

        assertEquals(batch, decoded);
        assertEquals("lobby", decoded.events().getFirst().data().get("to").getAsString());
        assertNull(decoded.events().get(1).playerId());
    }

    @Test
    void requestCarriesTypedPayload() {
        PunishRequest punish = new PunishRequest(UUID.randomUUID(), "Steve", List.of("hacking", "bug_abuse"), false,
                "KillAura in the arena");
        Request request = new Request(7, Actions.PUNISH, Payloads.toJson(punish));

        Request decoded = (Request) MessageCodec.decode(MessageCodec.encode(request));

        assertEquals(punish, Payloads.fromJson(decoded.payload(), PunishRequest.class));
    }

    @Test
    void pushWithPunishmentSurvivesRoundTrip() {
        PunishmentInfo info = new PunishmentInfo(5, UUID.randomUUID(), "Steve", PunishmentType.BAN,
                List.of("Hacking"), 1_000, null, 12L, null);
        Push push = new Push(Topics.PUNISHMENT_ADDED, Payloads.toJson(info));

        Push decoded = (Push) MessageCodec.decode(MessageCodec.encode(push));

        assertEquals(info, Payloads.fromJson(decoded.payload(), PunishmentInfo.class));
    }

    @Test
    void failedResponseHasNoPayload() {
        Response response = (Response) MessageCodec.decode(MessageCodec.encode(
                Response.failure(3, "no_permission", "You may not do that")));

        assertEquals("no_permission", response.errorCode());
        assertNull(response.payload());
    }

    @Test
    void rejectsUnknownType() {
        ProtocolException e = assertThrows(ProtocolException.class,
                () -> MessageCodec.decode("{\"type\":\"teleport\"}"));
        assertTrue(e.getMessage().contains("teleport"));
    }

    @Test
    void rejectsMessageWithoutType() {
        assertThrows(ProtocolException.class, () -> MessageCodec.decode("{\"sequence\":1}"));
    }

    @Test
    void rejectsMissingRequiredField() {
        assertThrows(ProtocolException.class, () -> MessageCodec.decode("{\"type\":\"event_batch\",\"sequence\":1}"));
    }

    @Test
    void rejectsNonJson() {
        assertThrows(ProtocolException.class, () -> MessageCodec.decode("hello"));
    }
}
