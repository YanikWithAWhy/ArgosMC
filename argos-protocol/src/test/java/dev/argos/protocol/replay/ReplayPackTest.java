package dev.argos.protocol.replay;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;

class ReplayPackTest {

    @Test
    void terrainSurvivesTheRoundTrip() throws Exception {
        TerrainCodec.ColumnBuilder builder = new TerrainCodec.ColumnBuilder(-3, 7, -64, 3);
        int[] expected = new int[256 * 3];
        for (int i = 0; i < expected.length; i++) {
            // Stone at the bottom, a dirt layer with one flower, air above.
            expected[i] = i < 256 ? 0 : i < 512 ? (i == 300 ? 2 : 1) : 3;
            builder.next(expected[i]);
        }
        TerrainCodec.Column column = builder.build(List.of("minecraft:stone", "minecraft:dirt", "minecraft:poppy",
                "minecraft:air"));

        JsonObject description = new JsonObject();
        description.addProperty("world", "world");
        byte[] packed = ReplayPack.pack(description, TerrainCodec.encode(List.of(column)));
        ReplayPack.Contents contents = ReplayPack.unpack(packed);

        assertEquals("world", contents.description().get("world").getAsString());
        TerrainCodec.Column decoded = TerrainCodec.decode(contents.terrain()).getFirst();
        assertEquals(-3, decoded.chunkX());
        assertEquals(7, decoded.chunkZ());
        assertEquals(-64, decoded.minY());
        assertEquals(10, decoded.runs().length, "five runs: stone, dirt, poppy, dirt, air");
        int[] seen = new int[expected.length];
        List<int[]> flower = new ArrayList<>();
        decoded.forEach((x, y, z, index) -> {
            seen[((y + 64) * 16 + z) * 16 + x] = index;
            if (index == 2) {
                flower.add(new int[] {x, y, z});
            }
        });
        assertArrayEquals(expected, seen);
        assertArrayEquals(new int[] {300 % 16, -63, (300 - 256) / 16}, flower.getFirst());
    }

    @Test
    void refusesWhatIsNoRecordingOrTooLargeUnpacked() throws Exception {
        assertThrows(IOException.class, () -> ReplayPack.unpack(gzip(new byte[64])));

        // Zeros compress very well: a few hundred KB packed would be far beyond the limit unpacked.
        ByteArrayOutputStream bomb = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(bomb)) {
            out.write(new byte[] {0x41, 0x52, 0x47, 0x52, 2, 0, 0, 0, 2, '{', '}'});
            byte[] zeros = new byte[1024 * 1024];
            for (int i = 0; i < 100; i++) {
                out.write(zeros);
            }
        }
        assertTrue(bomb.size() < ReplayPack.MAX_PACKED_BYTES);
        IOException refused = assertThrows(IOException.class, () -> ReplayPack.unpack(bomb.toByteArray()));
        assertTrue(refused.getMessage().contains("too large"), refused.getMessage());
    }

    @Test
    void refusesBrokenTerrain() {
        byte[] wrongCount = TerrainCodec.encode(List.of(new TerrainCodec.Column(0, 0, 0, 1, List.of("minecraft:air"),
                new int[] {255, 0})));
        assertThrows(IOException.class, () -> TerrainCodec.decode(wrongCount));
        byte[] badIndex = TerrainCodec.encode(List.of(new TerrainCodec.Column(0, 0, 0, 1, List.of("minecraft:air"),
                new int[] {256, 1})));
        assertThrows(IOException.class, () -> TerrainCodec.decode(badIndex));
    }

    private static byte[] gzip(byte[] data) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(bytes)) {
            out.write(data);
        }
        return bytes.toByteArray();
    }
}
