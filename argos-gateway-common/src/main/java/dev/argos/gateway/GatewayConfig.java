package dev.argos.gateway;

import dev.argos.common.CoreConnectionConfig;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Reads the Gateway's {@code config.properties}, which is the same on Velocity and BungeeCord. */
public final class GatewayConfig {

    public static final String FILE_NAME = "config.properties";

    private static final String DEFAULTS = """
            # Connection to the Argos Core.
            # WebSocket address of the Core, e.g. wss://argos.example.com/agent
            core.url=ws://localhost:8080/agent
            # Token of this proxy. Create one with the Core's --add-server option (later in the Console).
            core.token=
            """;

    private GatewayConfig() {
    }

    /**
     * Loads the connection settings, writing a default file first if there is none.
     *
     * @throws IllegalArgumentException if a value is missing or invalid
     */
    public static CoreConnectionConfig load(Path dataDirectory) throws IOException {
        Path file = dataDirectory.resolve(FILE_NAME);
        if (Files.notExists(file)) {
            Files.createDirectories(dataDirectory);
            Files.writeString(file, DEFAULTS);
        }
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file)) {
            properties.load(reader);
        }
        return CoreConnectionConfig.of(properties.getProperty("core.url"), properties.getProperty("core.token"));
    }
}
