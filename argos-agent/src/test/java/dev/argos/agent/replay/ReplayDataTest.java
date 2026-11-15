package dev.argos.agent.replay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.argos.protocol.replay.ReplayPack;
import dev.argos.protocol.replay.TerrainCodec;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** A recording read for playing: tracks between their samples, absences, and what is refused. */
class ReplayDataTest {

    private static final UUID SUBJECT = UUID.randomUUID();

    @Test
    void readsTracksAndPlaysBetweenTheirSamples() throws Exception {
        ReplayData data = ReplayData.read(ReplayPack.pack(description(), terrain()));

        assertEquals(60_000, data.length);
        ReplayData.Track subject = data.subjectTrack();
        assertEquals("Steve", subject.name);
        double[] halfway = subject.pose(50);
        assertEquals(0.5, halfway[0], 1e-9);
        assertEquals(181, halfway[3], 1e-6, "turns the short way round, through 180");
        assertEquals(80, subject.pingAt(60), "the ping of the sample before");

        ReplayData.Track zombie = data.entities.getFirst();
        assertTrue(zombie.present(1_000));
        assertFalse(zombie.present(2_500), "gone after it died");
        ReplayData.Track diamond = data.entities.get(1);
        assertEquals("minecraft:diamond", diamond.item);
        assertEquals(3, diamond.amount);
        assertEquals("Steve", diamond.pickedBy);
        assertFalse(diamond.present(800), "picked up");
        assertEquals(1, data.terrain.size());
        assertEquals(1, data.changes.size());
        assertEquals("come at me", data.chat.getFirst().message(), "in order of time");
        assertEquals("Alex", data.chat.get(1).name());
    }

    @Test
    void refusesWhatItCannotPlay() throws Exception {
        JsonObject withoutSubject = description();
        withoutSubject.addProperty("subject", UUID.randomUUID().toString());
        assertThrows(IOException.class, () -> ReplayData.read(ReplayPack.pack(withoutSubject, terrain())));

        JsonObject far = description();
        far.getAsJsonArray("players").get(0).getAsJsonObject().getAsJsonArray("samples").get(0).getAsJsonArray()
                .set(1, new com.google.gson.JsonPrimitive(1e9));
        assertThrows(IOException.class, () -> ReplayData.read(ReplayPack.pack(far, terrain())));
    }

    private static JsonObject description() {
        return JsonParser.parseString("""
                {"world": "world", "start": 1000, "end": 61000, "subject": "%s",
                 "players": [{"id": "%s", "name": "Steve", "samples": [
                     [0, 0, 64, 0, 179, 0, 1, 80], [100, 1, 64, 0, -177, 0, 1, 85]],
                   "swings": [40], "gear": [[0, "minecraft:diamond_sword", null, null, null, null, null]], "hurt": []}],
                 "entities": [{"type": "minecraft:zombie", "samples": [[0, 3, 64, 3, 0, 0], [2000]], "hurt": [1500]},
                     {"type": "minecraft:item", "item": "minecraft:diamond", "amount": 3, "picked": [700, "Steve"],
                      "samples": [[0, 1, 64, 1, 0, 0], [700]], "hurt": []}],
                 "hits": [{"t": 40, "other": "Alex", "entity": "PLAYER", "distance": 3.4, "damage": 5}],
                 "hurt": [], "explosions": [],
                 "changes": [[500, 2, 63, 2, "minecraft:stone", "minecraft:air"]],
                 "chat": [[900, "Alex", "stop it"], [300, "Steve", "come at me"]]}
                """.formatted(SUBJECT, SUBJECT)).getAsJsonObject();
    }

    private static byte[] terrain() {
        TerrainCodec.ColumnBuilder column = new TerrainCodec.ColumnBuilder(0, 0, 63, 1);
        for (int i = 0; i < 256; i++) {
            column.next(0);
        }
        return TerrainCodec.encode(List.of(column.build(List.of("minecraft:stone"))));
    }
}
