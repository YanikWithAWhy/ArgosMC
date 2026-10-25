package dev.argos.agent.anticheat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PacketChecksTest {

    private final Recorder flags = new Recorder();
    private final PacketChecks checks = new PacketChecks(flags, CheckConfig.defaults());

    @Test
    void normalPacketsPass() {
        checks.rotation(90f);
        checks.rotation(-90f);
        checks.heldSlot(0);
        checks.heldSlot(4);
        checks.sprint(true);
        checks.sprint(false);
        checks.attack(7, 1);

        assertTrue(flags.checks.isEmpty(), flags.details.toString());
    }

    @Test
    void impossiblePacketsAreFlagged() {
        checks.rotation(90.5f);
        checks.attack(1, 1);
        checks.heldSlot(3);
        checks.heldSlot(3);
        checks.heldSlot(9);
        checks.sprint(true);
        checks.sprint(true);

        assertEquals(1, flags.count(Check.BAD_PITCH));
        assertEquals(1, flags.count(Check.SELF_HIT));
        assertEquals(2, flags.count(Check.SAME_SLOT));
        assertEquals(1, flags.count(Check.DOUBLE_SPRINT));
    }

    @Test
    void aRespawnForgetsTheSprintState() {
        checks.sprint(true);
        checks.respawned();
        checks.sprint(true);

        assertTrue(flags.checks.isEmpty());
    }

    @Test
    void switchedOffChecksStayQuiet() {
        CheckSettings off = new CheckSettings(false, true, 1, new java.util.TreeMap<>(), java.util.Map.of());
        PacketChecks quiet = new PacketChecks(flags, CheckConfig.defaults().with(Check.BAD_PITCH, off));

        quiet.rotation(120f);

        assertTrue(flags.checks.isEmpty());
    }
}
