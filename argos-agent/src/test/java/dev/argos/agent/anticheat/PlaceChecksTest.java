package dev.argos.agent.anticheat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PlaceChecksTest {

    private final Recorder flags = new Recorder();
    private final PlaceChecks place = new PlaceChecks(flags, CheckConfig.defaults());

    /** Standing on top of block 0 64 0, clicking the top of block 0 64 1 in front (south). */
    private static PlaceChecks.Placement topOfBlockInFront() {
        return new PlaceChecks.Placement(0, 64, 1, 0, 1, 0, 0.5f, 1f, 0.5f, 0.5, 65, 0.5);
    }

    /** Pitch that looks from standing eye height at the top centre of the block in front. */
    private static float pitchToBlockInFront() {
        double dy = 65 + 1.62 - 65;
        double dz = 1.5 - 0.5;
        return (float) Math.toDegrees(Math.atan2(dy, dz));
    }

    @Test
    void lookingAtTheSpotIsFine() {
        place.placed(topOfBlockInFront());
        place.tickEnd(0, pitchToBlockInFront());

        assertTrue(flags.checks.isEmpty(), flags.details.toString());
    }

    @Test
    void sneakingEyesAreAllowedToo() {
        // Sneaking: eyes at 1.27.
        float pitch = (float) Math.toDegrees(Math.atan2(1.27, 1.0));
        place.placed(topOfBlockInFront());
        place.tickEnd(0, pitch);

        assertTrue(flags.checks.isEmpty(), flags.details.toString());
    }

    @Test
    void placingWhileLookingAwayIsScaffold() {
        place.placed(topOfBlockInFront());
        // Looking straight ahead to the north, away from the block.
        place.tickEnd(180, 0);

        assertEquals(1, flags.count(Check.SCAFFOLD_AIM));
    }

    @Test
    void clickingTheUndersideFromAboveIsAHiddenFace() {
        // Bridging: clicks the bottom of the block it stands on.
        place.placed(new PlaceChecks.Placement(0, 64, 0, 0, -1, 0, 0.5f, 0f, 0.5f, 0.5, 65, 0.5));
        place.tickEnd(0, 90);

        assertEquals(1, flags.count(Check.HIDDEN_FACE));
    }

    @Test
    void clickingTheNearSideOfABlockIsFine() {
        // The north side of block 0 64 2, seen from z 0.5.
        place.placed(new PlaceChecks.Placement(0, 64, 2, 0, 0, -1, 0.5f, 0.5f, 0f, 0.5, 64, 0.5));
        place.tickEnd(0, (float) Math.toDegrees(Math.atan2(64 + 1.62 - 64.5, 1.5)));

        assertTrue(flags.checks.isEmpty(), flags.details.toString());
    }

    @Test
    void fiveBlocksInOneTickAreFastPlace() {
        for (int i = 0; i < 5; i++) {
            place.placed(topOfBlockInFront());
        }
        place.tickEnd(0, pitchToBlockInFront());

        assertEquals(1, flags.count(Check.FAST_PLACE));
    }

    @Test
    void fastClickingIsNotFastPlace() {
        // A butterfly clicker: one or two blocks every tick, 30 per second at most.
        for (int tick = 0; tick < 200; tick++) {
            int blocks = tick % 2 == 0 ? 2 : 1;
            for (int i = 0; i < blocks; i++) {
                place.placed(topOfBlockInFront());
            }
            if (tick % 4 == 3) {
                // A pause now and then keeps it under 25 per second.
                place.tickEnd(0, pitchToBlockInFront());
                place.tickEnd(0, pitchToBlockInFront());
            } else {
                place.tickEnd(0, pitchToBlockInFront());
            }
        }

        assertEquals(0, flags.count(Check.FAST_PLACE), flags.details.toString());
    }
}
