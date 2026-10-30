package dev.argos.agent.anticheat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MovementChecksTest {

    /** Nothing special around: open air, or flat ground. */
    private static final MovementChecks.State AIR = state(false, false, false, false, 1);
    private static final MovementChecks.State GROUND = state(true, false, false, false, 1);
    private static final MovementChecks.State WATER_BELOW = new MovementChecks.State(false, false, false, true, false,
            false, false, 1);

    private final Recorder flags = new Recorder();
    private final MovementChecks movement = new MovementChecks(flags, CheckConfig.defaults());
    private long now = 1_000;
    private double x;
    private double y = 64;

    private static MovementChecks.State state(boolean ground, boolean slippery, boolean bouncy, boolean exempt,
            double speedFactor) {
        return new MovementChecks.State(exempt, ground, false, false, slippery, bouncy, false, speedFactor);
    }

    private void move(double dx, double dy, boolean onGround, MovementChecks.State state) {
        x += dx;
        y += dy;
        now += 50;
        movement.moved(x, y, 0, onGround, state, now);
    }

    @Test
    void sprintJumpingIsFine() {
        move(0, 0, true, GROUND);
        // About 0.36 blocks per tick on average, jumping every 12 ticks.
        for (int tick = 0; tick < 120; tick++) {
            move(tick % 12 == 0 ? 0.62 : 0.33, 0, tick % 12 == 0, GROUND);
        }

        assertTrue(flags.checks.isEmpty(), flags.details.toString());
    }

    @Test
    void goingTwiceAsFastIsSpeed() {
        move(0, 0, true, GROUND);
        for (int tick = 0; tick < 25; tick++) {
            move(0.75, 0, true, GROUND);
        }

        assertEquals(1, flags.count(Check.SPEED));
    }

    @Test
    void aSpeedEffectRaisesTheLimit() {
        MovementChecks.State fast = state(true, false, false, false, 1.8);
        move(0, 0, true, fast);
        for (int tick = 0; tick < 40; tick++) {
            move(0.75, 0, true, fast);
        }

        assertEquals(0, flags.count(Check.SPEED));
    }

    @Test
    void iceKeepsPlayersFastForAWhile() {
        MovementChecks.State ice = state(true, true, false, false, 1);
        move(0, 0, true, ice);
        for (int tick = 0; tick < 30; tick++) {
            move(0.9, 0, true, tick < 5 ? ice : GROUND);
        }

        assertEquals(0, flags.count(Check.SPEED));
    }

    @Test
    void hoveringHighUpIsFly() {
        move(0, 0, false, AIR);
        for (int tick = 0; tick < 40; tick++) {
            move(0.1, 0, false, AIR);
        }

        assertEquals(1, flags.count(Check.FLY));
    }

    @Test
    void fallingIsNotFly() {
        move(0, 0, false, AIR);
        for (int tick = 0; tick < 60; tick++) {
            move(0, -0.08 * Math.min(tick + 1, 30), false, AIR);
        }

        assertEquals(0, flags.count(Check.FLY));
    }

    @Test
    void slimeBouncesAreNotFly() {
        move(0, 0, true, state(true, false, true, false, 1));
        for (int tick = 0; tick < 30; tick++) {
            move(0, 0.3, false, AIR);
        }

        assertEquals(0, flags.count(Check.FLY));
    }

    @Test
    void knockbackGivesTime() {
        move(0, 0, false, AIR);
        movement.grace(now, 2_500);
        for (int tick = 0; tick < 30; tick++) {
            move(1.2, 0.1, false, AIR);
        }

        assertTrue(flags.checks.isEmpty(), flags.details.toString());
    }

    @Test
    void claimingGroundWhileFallingIsNoFall() {
        move(0, 0, false, AIR);
        for (int tick = 0; tick < 6; tick++) {
            move(0, -0.8, true, AIR);
        }

        assertEquals(2, flags.count(Check.NO_FALL));
    }

    @Test
    void landingIsNotNoFall() {
        move(0, 0, false, AIR);
        move(0, -0.8, false, AIR);
        move(0, -0.9, false, AIR);
        // The server still sees the player in the air for a tick when the landing arrives.
        move(0, -0.4, true, AIR);
        move(0, 0, true, GROUND);

        assertEquals(0, flags.count(Check.NO_FALL));
    }

    @Test
    void standingOnWaterIsJesus() {
        move(0, 0, true, WATER_BELOW);
        for (int tick = 0; tick < 12; tick++) {
            move(0.2, 0, true, WATER_BELOW);
        }

        assertEquals(1, flags.count(Check.JESUS));
    }

    @Test
    void exemptPlayersAreNotJudged() {
        MovementChecks.State flying = state(false, false, false, true, 1);
        for (int tick = 0; tick < 60; tick++) {
            move(1.5, 0.2, false, flying);
        }

        assertTrue(flags.checks.isEmpty());
    }

    private static final MovementChecks.State USING = new MovementChecks.State(false, true, false, false, false,
            false, false, 1, true, false, 0.6);

    @Test
    void steppingOntoAFullBlockIsStep() {
        move(0, 0, true, GROUND);
        move(0.2, 0, true, GROUND);
        move(0.2, 0.5, true, GROUND);
        assertEquals(0, flags.count(Check.STEP), "a slab or stair is fine");

        move(0.2, 1.0, true, GROUND);
        assertEquals(1, flags.count(Check.STEP));
    }

    @Test
    void aJumpIsNoStep() {
        move(0, 0, true, GROUND);
        move(0.2, 0.42, false, GROUND);
        move(0.2, 0.33, false, GROUND);
        move(0.2, 0.25, true, GROUND);

        assertEquals(0, flags.count(Check.STEP));
    }

    @Test
    void fullSpeedWhileEatingIsNoSlow() {
        move(0, 0, true, USING);
        for (int tick = 0; tick < 10; tick++) {
            move(0.05, 0, true, USING);
        }
        assertEquals(0, flags.count(Check.NO_SLOW), "eating slows down");

        for (int tick = 0; tick < 10; tick++) {
            move(0.28, 0, true, USING);
        }
        assertEquals(1, flags.count(Check.NO_SLOW));
    }

    @Test
    void hitsAfterTinyHopsAreFakedCriticals() {
        move(0, 0, true, GROUND);
        move(0, 0, true, GROUND);
        move(0, 0.0625, false, GROUND);
        movement.attacked(GROUND);
        assertEquals(1, flags.count(Check.CRITICALS));

        move(0, -0.0625, true, GROUND);
        move(0, 0.42, false, GROUND);
        move(0, 0.33, false, GROUND);
        move(0, -0.1, false, GROUND);
        movement.attacked(GROUND);
        move(0, 0, true, GROUND);
        move(0, -0.2, false, AIR);
        movement.attacked(AIR);
        assertEquals(1, flags.count(Check.CRITICALS), "a real jump, or stepping off an edge, is fine");
    }
}
