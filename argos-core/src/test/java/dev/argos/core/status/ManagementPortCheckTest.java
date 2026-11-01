package dev.argos.core.status;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/** The Core only starts when health and metrics cannot be reached from other machines without a token. */
class ManagementPortCheckTest {

    private static final String TOKEN = "0123456789abcdef0123456789abcdef";

    @Test
    void onlyThisMachineNeedsNoToken() {
        for (String address : new String[] {"127.0.0.1", "::1", "localhost"}) {
            assertDoesNotThrow(() -> check(address, "8081", ""), address);
        }
    }

    @Test
    void listeningBeyondThisMachineNeedsAToken() {
        for (String address : new String[] {"0.0.0.0", "::", ""}) {
            IllegalStateException refused = assertThrows(IllegalStateException.class, () -> check(address, "8081", ""));
            assertTrue(refused.getMessage().contains("ARGOS_MANAGEMENT_TOKEN"), refused.getMessage());
        }
        assertDoesNotThrow(() -> check("0.0.0.0", "8081", TOKEN));
    }

    @Test
    void theTokenIsLongEnough() {
        assertThrows(IllegalStateException.class, () -> check("0.0.0.0", "8081", "secret"));
        assertThrows(IllegalStateException.class, () -> check("127.0.0.1", "8081", TOKEN.substring(1)));
    }

    @Test
    void notOnTheConsolePort() {
        assertThrows(IllegalStateException.class, () -> check("127.0.0.1", "8080", TOKEN));
        assertDoesNotThrow(() -> check("0.0.0.0", "-1", ""), "switched off");
    }

    private static void check(String address, String port, String token) {
        new ManagementPortCheck(new MockEnvironment()
                .withProperty("server.port", "8080")
                .withProperty("management.server.port", port)
                .withProperty("management.server.address", address)
                .withProperty("argos.core.management-token", token))
                .check();
    }
}
