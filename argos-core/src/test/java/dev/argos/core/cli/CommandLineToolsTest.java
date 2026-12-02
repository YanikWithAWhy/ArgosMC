package dev.argos.core.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.core.ArgosCoreApplication;
import dev.argos.core.EmbeddedDatabaseConfiguration;
import dev.argos.core.servers.ServerRegistry;
import dev.argos.protocol.ServerRole;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/** {@code --add-server} and the other commands start the Core without a web server, also next to a running one. */
class CommandLineToolsTest {

    @Test
    void theCommandsAreRecognised() {
        assertTrue(CommandLineTools.isRequested(new String[] {"--add-server=lobby", "--role=agent"}));
        assertTrue(CommandLineTools.isRequested(new String[] {"--set-role=Steve", "--role=manager"}));
        assertEquals(false, CommandLineTools.isRequested(new String[] {"--server.port=8080"}));
    }

    @Test
    void theCoreStartsWithoutAWebServerAndRegistersAServer() {
        try (ConfigurableApplicationContext core = new SpringApplicationBuilder(ArgosCoreApplication.class,
                EmbeddedDatabaseConfiguration.class)
                .web(WebApplicationType.NONE)
                .run("--argos.core.ip-hash-key-file=build/test-data/ip-hash.key",
                        "--argos.core.skip-db-password-check=true",
                        "--argos.core.panoptes.fetch-lists=false")) {
            ServerRegistry servers = core.getBean(ServerRegistry.class);
            String name = "cli-" + UUID.randomUUID().toString().substring(0, 8);

            String token = servers.register(name, ServerRole.AGENT);

            assertEquals(name, servers.authenticate(token).orElseThrow().name());
        }
    }
}
