package dev.argos.core.console.auth;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

class BootstrapCodeTest {

    /** The guide says: docker compose logs core | grep -i bootstrap | tail -n 1. */
    @Test
    void theCommandFromTheGuideFindsTheCode() {
        for (boolean pages : new boolean[] {true, false}) {
            List<String> found = BootstrapCode.notice("https://argos.example.com/onboarding", "ABCD-EFGH-JKLM", pages)
                    .lines().filter(line -> line.toLowerCase(Locale.ROOT).contains("bootstrap")).toList();
            assertTrue(found.getLast().endsWith("ABCD-EFGH-JKLM"), found.toString());
        }
    }
}
