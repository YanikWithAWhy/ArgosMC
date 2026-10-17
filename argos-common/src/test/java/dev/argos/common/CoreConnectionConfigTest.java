package dev.argos.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CoreConnectionConfigTest {

    @Test
    void acceptsSecureWebSocketUrl() {
        CoreConnectionConfig config = CoreConnectionConfig.of(" wss://argos.example.com/agent ", " secret ");

        assertEquals("wss", config.uri().getScheme());
        assertEquals("secret", config.token());
    }

    @Test
    void rejectsHttpUrl() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> CoreConnectionConfig.of("https://argos.example.com", "secret"));
        assertTrue(e.getMessage().contains("ws://"));
    }

    @Test
    void rejectsMissingToken() {
        assertThrows(IllegalArgumentException.class, () -> CoreConnectionConfig.of("ws://localhost:8080/agent", ""));
    }

    @Test
    void rejectsMissingUrl() {
        assertThrows(IllegalArgumentException.class, () -> CoreConnectionConfig.of(null, "secret"));
    }

    @Test
    void toStringHidesToken() {
        CoreConnectionConfig config = CoreConnectionConfig.of("ws://localhost:8080/agent", "secret");

        assertFalse(config.toString().contains("secret"));
    }
}
