package dev.argos.protocol;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AppealCodeTest {

    @Test
    void aNewCodeIsOneTheCoreTakes() {
        for (int i = 0; i < 1_000; i++) {
            String code = AppealCode.random();

            assertTrue(code.matches("[A-Z2-9]{4}-[A-Z2-9]{4}"), code);
            assertEquals(code.replace("-", ""), AppealCode.normalize(code));
        }
    }

    @Test
    void forgivesHowSomeoneTypesIt() {
        assertEquals("K7QM4XPD", AppealCode.normalize(" k7qm 4xpd "));
        assertEquals("85264XPD", AppealCode.normalize("BSZG-4XPD"), "letters that look like a digit");
    }

    @Test
    void refusesWhatCannotBeACode() {
        assertNull(AppealCode.normalize(null));
        assertNull(AppealCode.normalize(""));
        assertNull(AppealCode.normalize("1234"), "a ban ID");
        assertNull(AppealCode.normalize("K7QM-4XP0"), "0 is in no code");
        assertNull(AppealCode.normalize("K7QM-4XPD-K7QM"));
    }
}
