package dev.argos.gateway;

import dev.argos.common.CoreConnectionConfig;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * The Gateway's {@code config.properties}, the same on Velocity and BungeeCord.
 *
 * @param allowWhenCoreUnknown let players in while no punishments from the Core are known at all, e.g. on the very
 *     first start with the Core unreachable
 */
public record GatewayConfig(CoreConnectionConfig connection, boolean allowWhenCoreUnknown) {

    public static final String FILE_NAME = "config.properties";

    private static final String DEFAULTS = """
            # Connection to the Argos Core.
            # WebSocket address of the Core, e.g. wss://argos.example.com/agent
            core.url=ws://localhost:8080/agent
            # Token of this proxy. Create one with the Core's --add-server option (later in the Console).
            core.token=

            # Let players in while no punishments are known yet, e.g. on the very first start with the Core
            # unreachable. Once the proxy has talked to the Core, it keeps a copy and checks against that.
            login.allow-when-core-unknown=true
            """;

    /**
     * Loads the settings, writing a default file first if there is none.
     *
     * @throws IllegalArgumentException if a value is missing or invalid
     */
    public static GatewayConfig load(Path dataDirectory) throws IOException {
        Path file = dataDirectory.resolve(FILE_NAME);
        if (Files.notExists(file)) {
            Files.createDirectories(dataDirectory);
            Files.writeString(file, DEFAULTS);
        }
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file)) {
            properties.load(reader);
        }
        return new GatewayConfig(
                CoreConnectionConfig.of(properties.getProperty("core.url"), properties.getProperty("core.token")),
                Boolean.parseBoolean(properties.getProperty("login.allow-when-core-unknown", "true").trim()));
    }
}
