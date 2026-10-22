package dev.argos.core.risk;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.argos.core.cases.Priority;
import dev.argos.core.flags.FlagIngestAccess;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The rules behind the score, without a database. */
class RiskRulesTest {

    @Test
    void reportersEarnTrustWithJustifiedReports() {
        assertEquals(1.0, RiskEngine.trust(reporter(10, 0, 0)), 0.001);
        assertEquals(0.5, RiskEngine.trust(reporter(0, 0, 0)), 0.001, "barely played");
        assertEquals(1.5, RiskEngine.trust(reporter(10, 4, 0)), 0.001, "always right");
        assertEquals(0.5, RiskEngine.trust(reporter(10, 0, 4)), 0.001, "always wrong");
        assertEquals(0.25, RiskEngine.trust(reporter(0, 0, 4)), 0.001, "never below a quarter");
    }

    @Test
    void highPingDiscountsFlags() {
        assertEquals(1.0, RiskEngine.lagFactor(null));
        assertEquals(1.0, RiskEngine.lagFactor(80));
        assertEquals(0.75, RiskEngine.lagFactor(200));
        assertEquals(0.5, RiskEngine.lagFactor(450));
    }

    @Test
    void agingAloneLiftsAnOldCaseThroughThePriorities() {
        int perDay = RiskEngine.AGING_POINTS_PER_DAY;
        assertEquals(Priority.P4, Priority.of(3 * perDay));
        assertEquals(Priority.P3, Priority.of(4 * perDay));
        assertEquals(Priority.P2, Priority.of(9 * perDay));
        assertEquals(Priority.P1, Priority.of(14 * perDay));
    }

    @Test
    void severityGrowsWithTheNumberOfFlags() {
        assertEquals(1, FlagIngestAccess.severity(1));
        assertEquals(2, FlagIngestAccess.severity(5));
        assertEquals(3, FlagIngestAccess.severity(10));
        assertEquals(4, FlagIngestAccess.severity(30));
        assertEquals(5, FlagIngestAccess.severity(500));
        assertEquals(0.35, FlagIngestAccess.confidence("grim", true), 0.001);
    }

    private static RiskInputs.Reporter reporter(int playedHours, int justified, int unjustified) {
        return new RiskInputs.Reporter(UUID.randomUUID(), Duration.ofHours(playedHours).toSeconds(), justified,
                unjustified);
    }
}
