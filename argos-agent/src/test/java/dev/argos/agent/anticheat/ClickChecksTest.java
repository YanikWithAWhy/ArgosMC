package dev.argos.agent.anticheat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

class ClickChecksTest {

    private final Recorder flags = new Recorder();
    private final ClickChecks clicks = new ClickChecks(flags, CheckConfig.defaults());

    private void ticks(int count) {
        for (int i = 0; i < count; i++) {
            clicks.tickEnd();
        }
    }

    @Test
    void aPersonClickingFastIsFine() {
        Random random = new Random(7);
        // About 12 clicks per second, one to three ticks apart.
        for (int i = 0; i < 400; i++) {
            clicks.swing();
            ticks(1 + random.nextInt(3));
        }

        assertTrue(flags.checks.isEmpty(), flags.details.toString());
    }

    @Test
    void thirtyClicksPerSecondAreTooMany() {
        for (int tick = 0; tick < 40; tick++) {
            clicks.swing();
            if (tick % 2 == 0) {
                clicks.swing();
            }
            clicks.tickEnd();
        }

        assertEquals(2, flags.count(Check.AUTO_CLICKER_CPS));
    }

    @Test
    void clicksExactlyTwoTicksApartAreAPattern() {
        for (int i = 0; i < 45; i++) {
            clicks.swing();
            ticks(2);
        }

        assertEquals(1, flags.count(Check.AUTO_CLICKER_PATTERN));
    }

    @Test
    void breakingABlockSwingsWithoutClicking() {
        clicks.digging(true);
        for (int tick = 0; tick < 200; tick++) {
            clicks.swing();
            clicks.tickEnd();
        }

        assertTrue(flags.checks.isEmpty(), flags.details.toString());
    }

    @Test
    void placingBlocksIsNotClicking() {
        for (int tick = 0; tick < 200; tick++) {
            clicks.used();
            clicks.swing();
            clicks.tickEnd();
        }

        assertTrue(flags.checks.isEmpty());
    }
}
