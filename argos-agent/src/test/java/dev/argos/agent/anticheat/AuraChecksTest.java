package dev.argos.agent.anticheat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AuraChecksTest {

    private final Recorder flags = new Recorder();
    private final AuraChecks aura = new AuraChecks(flags, CheckConfig.defaults());

    @Test
    void anAttackWithItsSwingIsFine() {
        aura.attack(7);
        aura.swing();
        aura.tickEnd(true);

        assertTrue(flags.checks.isEmpty());
    }

    @Test
    void fastClicksOnOneTargetAreFine() {
        aura.swing();
        aura.attack(7);
        aura.swing();
        aura.attack(7);
        aura.tickEnd(true);

        assertTrue(flags.checks.isEmpty());
    }

    @Test
    void twoTargetsInOneTickIsMultiAura() {
        aura.attack(7);
        aura.swing();
        aura.attack(8);
        aura.swing();
        aura.tickEnd(true);

        assertEquals(1, flags.count(Check.MULTI_AURA));
    }

    @Test
    void olderClientsAreNotJudgedForMultiAura() {
        // Without the packet at the end of each tick, two ticks of a player standing still look like one.
        aura.attack(7);
        aura.swing();
        aura.attack(8);
        aura.swing();
        aura.tickEnd(false);

        assertEquals(0, flags.count(Check.MULTI_AURA));
    }

    @Test
    void anAttackWithoutASwingIsNoSwing() {
        aura.attack(7);
        aura.tickEnd(true);

        assertEquals(1, flags.count(Check.NO_SWING));
    }

    @Test
    void swingingAloneIsFine() {
        aura.swing();
        aura.tickEnd(true);
        aura.tickEnd(true);

        assertTrue(flags.checks.isEmpty());
    }
}
