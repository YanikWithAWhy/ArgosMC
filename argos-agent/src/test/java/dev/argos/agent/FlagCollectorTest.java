package dev.argos.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import dev.argos.protocol.Event;
import dev.argos.protocol.EventTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class FlagCollectorTest {

    private final List<Event> sent = new ArrayList<>();
    private final FlagCollector flags = new FlagCollector(sent::add);
    private final UUID player = UUID.randomUUID();

    @Test
    void foldsFlagsOfOneCheckIntoOneEventPerMinute() {
        flags.record(player, "Steve", "grim", "Reach", 1.0, () -> "3.1", 40, false, 1_000);
        flags.record(player, "Steve", "grim", "Reach", 4.0, () -> "3.4", 60, false, 20_000);
        flags.record(player, "Steve", "grim", "Reach", 2.0, () -> "3.2", 50, false, 59_000);

        flags.flushDue(59_999);
        assertTrue(sent.isEmpty(), "the minute is not over yet");
        flags.flushDue(61_000);

        assertEquals(1, sent.size());
        Event event = sent.getFirst();
        JsonObject data = event.data();
        assertEquals(EventTypes.FLAG, event.type());
        assertEquals(1_000, event.timestamp(), "the cluster starts with its first flag");
        assertEquals(3, data.get("count").getAsInt());
        assertEquals(4.0, data.get("violations").getAsDouble());
        assertEquals(50, data.get("ping").getAsInt());
        assertEquals("3.1", data.get("verbose").getAsString());
    }

    @Test
    void checksAndPlayersStaySeparate() {
        flags.record(player, "Steve", "grim", "Reach", 1, null, null, false, 0);
        flags.record(player, "Steve", "grim", "Timer", 1, null, null, true, 0);
        flags.record(UUID.randomUUID(), "Alex", "grim", "Reach", 1, null, null, false, 0);

        flags.flush(player);

        assertEquals(2, sent.size());
        assertEquals(1, flags.pending());
        assertTrue(sent.stream().anyMatch(e -> e.data().has("experimental")));
    }

    @Test
    void detailsAreOnlyBuiltForSampledFlags() {
        AtomicInteger built = new AtomicInteger();
        for (int i = 0; i < 100; i++) {
            flags.record(player, "Steve", "grim", "Simulation", i, () -> "offset " + built.incrementAndGet(), 30,
                    false, i);
        }

        assertTrue(built.get() <= 1 + 100 / FlagCollector.VERBOSE_SAMPLE, "built " + built.get());
        flags.flushAll();
        assertEquals(100, sent.getFirst().data().get("count").getAsInt());
    }

    @Test
    void longDetailsAreShortenedAndEmptyFlagsIgnored() {
        flags.record(player, "Steve", "grim", " ", 1, null, null, false, 0);
        flags.record(player, "Steve", "vulcan", "Speed (Type A)", 1, () -> "x".repeat(1_000), null, false, 0);

        flags.flushAll();

        assertEquals(1, sent.size());
        assertEquals(FlagCollector.MAX_VERBOSE_LENGTH, sent.getFirst().data().get("verbose").getAsString().length());
    }
}
