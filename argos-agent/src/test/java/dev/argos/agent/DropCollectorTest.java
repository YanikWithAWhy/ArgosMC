package dev.argos.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.protocol.Event;
import dev.argos.protocol.EventTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DropCollectorTest {

    private final List<Event> sent = new ArrayList<>();
    private final DropCollector drops = new DropCollector(sent::add);
    private final UUID player = UUID.randomUUID();

    @Test
    void dropsOfAFewSecondsBecomeOneEvent() {
        drops.record(player, "Steve", "dirt", 64, "world", 1, 64, 2, 1_000);
        drops.record(player, "Steve", "dirt", 10, "world", 1, 64, 2, 2_000);
        drops.record(player, "Steve", "diamond", 3, "world", 1, 64, 2, 3_000);
        drops.flushDue(4_000);
        assertTrue(sent.isEmpty(), "still within the window");

        drops.flushDue(6_000);

        assertEquals(1, sent.size());
        Event event = sent.getFirst();
        assertEquals(EventTypes.ITEM_DROP, event.type());
        assertEquals(1_000, event.timestamp());
        assertEquals(77, event.data().get("total").getAsInt());
        assertEquals("diamond", event.data().getAsJsonArray("items").get(0).getAsJsonObject().get("type").getAsString());
        assertEquals(74, event.data().getAsJsonArray("items").get(1).getAsJsonObject().get("amount").getAsInt());
    }

    @Test
    void leavingSendsWhatIsLeft() {
        drops.record(player, "Steve", "dirt", 1, "world", 0, 64, 0, 1_000);

        drops.flush(player);

        assertEquals(1, sent.size());
    }
}
