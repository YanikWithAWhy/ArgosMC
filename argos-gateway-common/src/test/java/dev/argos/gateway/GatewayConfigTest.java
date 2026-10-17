package dev.argos.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.common.CoreConnectionConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GatewayConfigTest {

    @TempDir
    Path dataDirectory;

    @Test
    void writesDefaultsAndAsksForToken() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> GatewayConfig.load(dataDirectory));

        assertTrue(Files.exists(dataDirectory.resolve(GatewayConfig.FILE_NAME)));
        assertTrue(e.getMessage().contains("core.token"));
    }

    @Test
    void readsConfiguredValues() throws Exception {
        Files.writeString(dataDirectory.resolve(GatewayConfig.FILE_NAME),
                "core.url=wss://argos.example.com/agent\ncore.token=abc\n");

        CoreConnectionConfig config = GatewayConfig.load(dataDirectory);

        assertEquals("argos.example.com", config.uri().getHost());
        assertEquals("abc", config.token());
    }
}
