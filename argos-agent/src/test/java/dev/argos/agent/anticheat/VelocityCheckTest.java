package dev.argos.agent.anticheat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class VelocityCheckTest {

    private static final MovementChecks.State GROUND = new MovementChecks.State(false, true, false, false, false,
            false, false, 1);
    private static final MovementChecks.State BESIDE_A_WALL = new MovementChecks.State(false, true, false, false,
            false, false, false, 1, false, true, 0.6);

    private final Recorder flags = new Recorder();
    private final VelocityCheck velocity = new VelocityCheck(flags, CheckConfig.defaults());

    /** Pushed 0.4 blocks per tick along x at 50 ms ping, then moving the given distance per movement. */
    private void pushedAndMoved(double perMovement, MovementChecks.State state) {
        velocity.pushed(0.4, 0, 0, 0, 50, 0);
        double x = 0;
        double step = perMovement;
        for (int tick = 1; tick <= 14; tick++) {
            x += step;
            step *= 0.6;
            velocity.moved(x, 0, state, tick * 50L);
        }
    }

    @Test
    void takingTheKnockbackIsFine() {
        pushedAndMoved(0.4, GROUND);

        assertEquals(0, flags.count(Check.VELOCITY));
    }

    @Test
    void ignoringTheKnockbackIsVelocity() {
        pushedAndMoved(0.01, GROUND);

        assertEquals(1, flags.count(Check.VELOCITY));
    }

    @Test
    void aWallMayStopTheKnockback() {
        pushedAndMoved(0, BESIDE_A_WALL);

        assertEquals(0, flags.count(Check.VELOCITY));
    }

    @Test
    void weakPushesAreNotJudged() {
        velocity.pushed(0.1, 0.05, 0, 0, 50, 0);
        for (int tick = 1; tick <= 14; tick++) {
            velocity.moved(0, 0, GROUND, tick * 50L);
        }

        assertEquals(0, flags.count(Check.VELOCITY));
    }
}
