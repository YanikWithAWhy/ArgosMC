package dev.argos.core.console.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/** When a check may leave silent mode. */
class CheckVerdictTest {

    private static Views.CheckStats stats(boolean silent, int justified, int unjustified) {
        return CheckController.stats("argos", "Reach", silent, 100, 10, null, justified, unjustified, 3, 0, 0);
    }

    @Test
    void tooFewVerdictsTellNothing() {
        Views.CheckStats none = stats(true, 0, 0);
        assertEquals(Views.CheckStats.Verdict.COLLECTING, none.verdict());
        assertNull(none.falseAlarmRate());
        assertEquals(Views.CheckStats.Verdict.COLLECTING, stats(true, 9, 0).verdict(), "unclear cases do not count");
    }

    @Test
    void fewFalseAlarmsMakeASilentCheckReady() {
        assertEquals(Views.CheckStats.Verdict.READY, stats(true, 19, 1).verdict());
        assertEquals(Views.CheckStats.Verdict.GOOD, stats(false, 19, 1).verdict());
    }

    @Test
    void moreThanFivePercentFalseAlarmsAreTooMany() {
        Views.CheckStats noisy = stats(true, 18, 2);
        assertEquals(Views.CheckStats.Verdict.TOO_MANY_FALSE_ALARMS, noisy.verdict());
        assertEquals(0.1, noisy.falseAlarmRate(), 1e-9);
    }
}
