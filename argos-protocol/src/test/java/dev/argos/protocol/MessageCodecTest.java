package dev.argos.protocol;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MessageCodecTest {

    @Test
    void helloSurvivesRoundTrip() {
        Hello hello = new Hello(ProtocolVersion.CURRENT, ServerRole.GATEWAY, "Velocity", "4.2.0", "0.1.0");

        assertEquals(hello, MessageCodec.decode(MessageCodec.encode(hello)));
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
    void encodedMessageNamesItsType() {
        assertTrue(MessageCodec.encode(new Ack(7)).contains("\"type\":\"ack\""));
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
