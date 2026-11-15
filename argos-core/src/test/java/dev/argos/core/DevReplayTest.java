package dev.argos.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.protocol.replay.ReplayPack;
import dev.argos.protocol.replay.TerrainCodec;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The dev Console's example recording is one the Core keeps and an Agent plays. */
class DevReplayTest {

    @Test
    void packsWithinTheLimitsAndUnpacks() throws Exception {
        DevReplay.Result replay = DevReplay.build(UUID.randomUUID(), "Blaze", UUID.randomUUID(), "Creeper",
                UUID.randomUUID(), "Moss", System.currentTimeMillis());

        assertTrue(replay.packed().length < ReplayPack.MAX_PACKED_BYTES / 8, replay.packed().length + " bytes");
        ReplayPack.Contents contents = ReplayPack.unpack(replay.packed());
        assertEquals(3, contents.description().getAsJsonArray("players").size());
        assertTrue(TerrainCodec.decode(contents.terrain()).size() > 50);
        assertTrue(replay.light().getAsJsonArray("hits").size() > 30);
    }
}
