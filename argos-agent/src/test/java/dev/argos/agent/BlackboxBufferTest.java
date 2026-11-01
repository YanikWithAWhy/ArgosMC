package dev.argos.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The blackbox keeps one minute, in order, and starts over in another world. */
class BlackboxBufferTest {

    @Test
    void keepsTheLastMinuteInOrder() {
        BlackboxBuffer buffer = new BlackboxBuffer();
        long start = 1_000_000;
        // Two minutes of samples, twenty a second: more than the ring holds.
        for (int i = 0; i < 2400; i++) {
            buffer.sample(start + i * 50L, "Steve", "world", i, 64, -i, 90, 10, BlackboxBuffer.ON_GROUND, 40 + i % 3);
        }
        long now = start + 2399 * 50L;

        JsonObject replay = buffer.replay(UUID.randomUUID(), now - BlackboxBuffer.WINDOW_MILLIS, now);

        JsonArray samples = replay.getAsJsonArray("samples");
        assertTrue(samples.size() >= 1200 && samples.size() <= 1201, "one minute: " + samples.size());
        long previous = -1;
        for (var sample : samples) {
            long t = sample.getAsJsonArray().get(0).getAsLong();
            assertTrue(t > previous, "in order");
            previous = t;
        }
        JsonArray newest = samples.get(samples.size() - 1).getAsJsonArray();
        assertEquals(2399.0, newest.get(1).getAsDouble(), "the newest is last");
        assertEquals(60_000, newest.get(0).getAsLong(), "times count from the start of the minute");
        assertEquals(40 + 2399 % 3, newest.get(7).getAsInt(), "with the ping");
        assertEquals("Steve", replay.get("name").getAsString());
        assertEquals(samples.size(), buffer.path(now - BlackboxBuffer.WINDOW_MILLIS, now).length);
    }

    @Test
    void hitsOlderThanAMinuteAreGoneAndAnotherWorldStartsOver() {
        BlackboxBuffer buffer = new BlackboxBuffer();
        buffer.sample(0, "Alex", "world", 0, 64, 0, 0, 0, 0, 0);
        buffer.hit(1_000, "Steve", "PLAYER", 3.21, 4.0);
        buffer.sample(70_000, "Alex", "world", 1, 64, 1, 0, 0, 0, 0);
        buffer.hit(70_500, "Steve", "PLAYER", 5.8, 6.0);

        JsonObject snapshot = buffer.snapshot(71_000, 11_000);
        assertEquals(1, snapshot.getAsJsonArray("hits").size(), "only the hit of the last minute");
        JsonObject hit = snapshot.getAsJsonArray("hits").get(0).getAsJsonObject();
        assertEquals(5.8, hit.get("distance").getAsDouble());
        assertEquals(59_500, hit.get("t").getAsLong(), "since the start of the minute");

        buffer.sample(72_000, "Alex", "world_nether", 5, 70, 5, 0, 0, 0, 0);
        assertEquals(1, buffer.path(0, 72_000).length);
        assertEquals(0, buffer.snapshot(72_000, 12_000).getAsJsonArray("hits").size());
        assertEquals("world_nether", buffer.world());
    }

    @Test
    void gearSwingsAndLeavingAreInTheReplay() {
        BlackboxBuffer buffer = new BlackboxBuffer();
        String[] sword = {"minecraft:diamond_sword", null, null, null, null, null};
        buffer.gear(0, new String[6]);
        buffer.gear(5_000, sword);
        buffer.gear(5_050, sword.clone());
        buffer.sample(70_000, "Alex", "world", 1, 64, 1, 0, 0, 0, 30);
        buffer.swing(70_100);
        buffer.flinch(70_200);
        buffer.absent(70_300);

        JsonObject replay = buffer.replay(UUID.randomUUID(), 10_000, 71_000);

        JsonArray gear = replay.getAsJsonArray("gear");
        assertEquals(1, gear.size(), "only changes, and the last one before the minute says what they started with");
        assertEquals(0, gear.get(0).getAsJsonArray().get(0).getAsLong());
        assertEquals("minecraft:diamond_sword", gear.get(0).getAsJsonArray().get(1).getAsString());
        assertEquals(60_100, replay.getAsJsonArray("swings").get(0).getAsLong());
        assertEquals(60_200, replay.getAsJsonArray("hurt").get(0).getAsLong());
        JsonArray last = replay.getAsJsonArray("samples").get(1).getAsJsonArray();
        assertEquals(BlackboxBuffer.ABSENT, last.get(6).getAsInt(), "gone from the moment they left");
        assertEquals(1, buffer.path(0, 71_000).length, "and left out of the path");
    }
}
