package dev.argos.agent.anticheat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;

class CombatChecksTest {

    private static final int TARGET = 42;

    private final Recorder flags = new Recorder();
    private final Transactions transactions = new Transactions();
    private final TargetHistory history = new TargetHistory();
    private final CombatChecks combat = new CombatChecks(flags, CheckConfig.defaults(), transactions, history);

    /** A player's hitbox with the feet at x, 64, z. */
    private static TargetHistory.Box playerAt(double x, double z) {
        return new TargetHistory.Box(x - 0.3, 64, z - 0.3, x + 0.3, 65.8, z + 0.3);
    }

    /** The target stands at these z positions in ticks 1, 2, 3...; the client has seen up to tick {@code seen}. */
    private void history(long seen, double... zByTick) {
        for (int tick = 0; tick < zByTick.length; tick++) {
            history.record(tick + 1, Map.of(TARGET, playerAt(0, zByTick[tick])));
        }
        for (long tick = 1; tick <= seen; tick++) {
            int id = transactions.next(0, tick);
            transactions.encoded(id);
            transactions.answered(id, 40);
        }
    }

    @Test
    void aHitWithinRangeIsFine() {
        history(5, 3, 3, 3, 3, 3);
        // Attacker at the origin looking south (+z): the target's front is 2.7 blocks away.
        combat.attack(TARGET, 0, 64, 0, 3.0);
        combat.tickEnd(0, 0, 3.0, false);

        assertTrue(flags.checks.isEmpty(), flags.details.toString());
    }

    @Test
    void aHitFromFourBlocksIsReach() {
        history(5, 4.3, 4.3, 4.3, 4.3, 4.3);
        combat.attack(TARGET, 0, 64, 0, 3.0);

        assertEquals(1, flags.count(Check.REACH));
    }

    @Test
    void theTargetsEarlierPositionCountsForALaggingClient() {
        // The target walked away; the client has only seen up to tick 4, when it was still close.
        history(4, 3, 3, 3, 3, 4.5, 5, 5.5, 6);
        combat.attack(TARGET, 0, 64, 0, 3.0);

        assertEquals(0, flags.count(Check.REACH), flags.details.toString());
    }

    @Test
    void hittingSomeoneBehindIsHitbox() {
        history(5, 3, 3, 3, 3, 3);
        combat.attack(TARGET, 0, 64, 0, 3.0);
        // Yaw 180 looks north, away from the target.
        combat.tickEnd(180, 0, 3.0, false);

        assertEquals(1, flags.count(Check.HITBOX));
    }

    @Test
    void mobsAreNotJudged() {
        history(5, 3, 3, 3, 3, 3);
        combat.attack(99, 0, 64, 0, 3.0);
        combat.tickEnd(180, 0, 3.0, false);

        assertTrue(flags.checks.isEmpty());
    }

    @Test
    void turningOntoTheTargetWithinTheTickOfTheHitIsAimSnap() {
        history(5, 3, 3, 3, 3, 3);
        // Looking north, away from the target, at the end of the tick before.
        combat.tickEnd(180, 0, 3.0, false);
        combat.attack(TARGET, 0, 64, 0, 3.0);
        // Right at the centre of the target's hitbox, a little below the eyes.
        combat.tickEnd(0, 13.5f, 3.0, false);

        assertEquals(1, flags.count(Check.AIM_SNAP));
        assertEquals(0, flags.count(Check.HITBOX));
    }

    @Test
    void aimingAtTheTargetAlreadyIsFine() {
        history(5, 3, 3, 3, 3, 3);
        combat.tickEnd(12, 0, 3.0, false);
        combat.attack(TARGET, 0, 64, 0, 3.0);
        combat.tickEnd(0, 0, 3.0, false);

        assertTrue(flags.checks.isEmpty(), flags.details.toString());
    }

    @Test
    void aTurnTheServerForcedIsNotAimSnap() {
        history(5, 3, 3, 3, 3, 3);
        combat.tickEnd(180, 0, 3.0, false);
        combat.attack(TARGET, 0, 64, 0, 3.0);
        combat.tickEnd(0, 0, 3.0, true);

        assertEquals(0, flags.count(Check.AIM_SNAP));
    }
}
