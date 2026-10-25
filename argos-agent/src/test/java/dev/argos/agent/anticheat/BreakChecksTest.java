package dev.argos.agent.anticheat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class BreakChecksTest {

    private final Recorder flags = new Recorder();
    private final BreakChecks breaking = new BreakChecks(flags, CheckConfig.defaults());

    @Test
    void breakingInTimeIsFine() {
        // Stone with a wooden pickaxe: 0.0667 per tick, 15 ticks.
        breaking.started(0, 10, 0, 0);
        breaking.broke(0, 10, 0, 1 / 15f, 2, 4.5, 15, 760);

        assertTrue(flags.checks.isEmpty(), flags.details.toString());
    }

    @Test
    void breakingInHalfTheTimeIsFastBreak() {
        breaking.started(0, 10, 0, 0);
        breaking.broke(0, 10, 0, 1 / 15f, 2, 4.5, 8, 380);

        assertEquals(1, flags.count(Check.FAST_BREAK));
    }

    @Test
    void threeBlocksInOneTickAreNuker() {
        breaking.broke(0, 10, 0, 1, 2, 4.5, 5, 250);
        breaking.broke(1, 10, 0, 1, 2, 4.5, 5, 250);
        breaking.broke(2, 10, 0, 1, 2, 4.5, 5, 250);

        assertEquals(1, flags.count(Check.NUKER));
    }

    @Test
    void breakingOutOfReachIsNuker() {
        breaking.broke(0, 10, 0, 1, 8, 4.5, 5, 250);

        assertEquals(1, flags.count(Check.NUKER));
    }

    /** Digs a tunnel of the given length to the ore, which only the tunnel opens up, then breaks the vein. */
    private void digToVein(int ore, int tunnel, long now) {
        int x = ore * 100;
        for (int i = 0; i < tunnel; i++) {
            breaking.broke(x, 12, i, 0.5f, 2, 4.5, now / 50 + i, now + i);
            breaking.dug(now + i);
        }
        breaking.brokeOre("diamond", x, 12, tunnel, List.of(new int[] {x, 12, tunnel - 1}), now + tunnel);
        breaking.brokeOre("diamond", x + 1, 12, tunnel, List.of(), now + tunnel + 1);
    }

    @Test
    void walkingStraightToHiddenDiamondsIsXRay() {
        for (int vein = 0; vein < 4; vein++) {
            digToVein(vein, 10, vein * 60_000L);
        }

        assertEquals(1, flags.count(Check.X_RAY));
    }

    @Test
    void stripMiningFindsDiamondsWithoutAFlag() {
        for (int vein = 0; vein < 4; vein++) {
            digToVein(vein, 120, vein * 60_000L);
        }

        assertTrue(flags.checks.isEmpty(), flags.details.toString());
    }

    @Test
    void diamondsInACaveAreNotHidden() {
        for (int vein = 0; vein < 6; vein++) {
            // Open to the cave air the player did not dig.
            breaking.brokeOre("diamond", vein * 100, 12, 0, List.of(new int[] {vein * 100, 13, 0}), vein * 60_000L);
        }

        assertTrue(flags.checks.isEmpty());
    }
}
