package dev.argos.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
                "core.url=wss://argos.example.com/agent\ncore.token=abc\nlogin.allow-when-core-unknown=false\n");

        GatewayConfig config = GatewayConfig.load(dataDirectory);

        assertEquals("argos.example.com", config.connection().uri().getHost());
        assertEquals("abc", config.connection().token());
        assertFalse(config.allowWhenCoreUnknown());
    }

    @Test
    void letsPlayersInByDefault() throws Exception {
        Files.writeString(dataDirectory.resolve(GatewayConfig.FILE_NAME),
                "core.url=ws://localhost:8080/agent\ncore.token=abc\n");

        assertTrue(GatewayConfig.load(dataDirectory).allowWhenCoreUnknown());
    }

    @Test
    void keepsPunishmentsInTheConsoleByDefault() throws Exception {
        Path file = dataDirectory.resolve(GatewayConfig.FILE_NAME);
        Files.writeString(file, "core.url=ws://localhost:8080/agent\ncore.token=abc\n");
        assertFalse(GatewayConfig.load(dataDirectory).inGamePunishments());

        Files.writeString(file, "core.url=ws://localhost:8080/agent\ncore.token=abc\npunishments.in-game=true\n");
        assertTrue(GatewayConfig.load(dataDirectory).inGamePunishments());
    }

    @Test
    void checksConsoleAccessByDefault() throws Exception {
        Path file = dataDirectory.resolve(GatewayConfig.FILE_NAME);
        Files.writeString(file, "core.url=ws://localhost:8080/agent\ncore.token=abc\n");
        assertTrue(GatewayConfig.load(dataDirectory).consoleAccessCheck(), "a file from before the setting existed");

        Files.writeString(file, "core.url=ws://localhost:8080/agent\ncore.token=abc\nconsole.access-check=false\n");
        assertFalse(GatewayConfig.load(dataDirectory).consoleAccessCheck());
    }

    @Test
    void theDefaultFileExplainsTheConsoleAccessCheck() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> GatewayConfig.load(dataDirectory));
        assertTrue(Files.readString(dataDirectory.resolve(GatewayConfig.FILE_NAME)).contains("console.access-check=true"));
    }
}
