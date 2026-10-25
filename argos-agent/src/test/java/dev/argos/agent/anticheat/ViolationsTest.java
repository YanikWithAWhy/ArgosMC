package dev.argos.agent.anticheat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

class ViolationsTest {

    private final Violations violations = new Violations();

    private static CheckSettings settings(boolean silent) {
        TreeMap<Double, CheckSettings.Action> actions = new TreeMap<>();
        actions.put(3.0, CheckSettings.Action.SETBACK);
        actions.put(5.0, CheckSettings.Action.SUGGEST_SECURITY_BAN);
        return new CheckSettings(true, silent, 2, actions, Map.of());
    }

    @Test
    void actionsFireOnceWhenTheirLevelIsReached() {
        CheckSettings live = settings(false);
        assertEquals(List.of(), violations.add(Check.REACH, live, 1, 0).actions());
        assertEquals(List.of(), violations.add(Check.REACH, live, 1, 0).actions());
        assertEquals(List.of(CheckSettings.Action.SETBACK), violations.add(Check.REACH, live, 1, 0).actions());
        assertEquals(List.of(), violations.add(Check.REACH, live, 1, 0).actions());
        assertEquals(List.of(CheckSettings.Action.SUGGEST_SECURITY_BAN),
                violations.add(Check.REACH, live, 1, 0).actions());
    }

    @Test
    void theLevelSinksOverTime() {
        CheckSettings live = settings(false);
        violations.add(Check.REACH, live, 4, 0);

        assertEquals(2, violations.level(Check.REACH, live, 60_000), 1e-9);
        assertEquals(0, violations.level(Check.REACH, live, 10 * 60_000), 1e-9);
    }

    @Test
    void silentChecksNeverAct() {
        CheckSettings silent = settings(true);
        for (int i = 0; i < 10; i++) {
            assertEquals(List.of(), violations.add(Check.REACH, silent, 1, 0).actions());
        }
        assertEquals(10, violations.level(Check.REACH, silent, 0), 1e-9);
    }
}
