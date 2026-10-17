package dev.argos.core;

import dev.argos.protocol.ServerRole;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("argos.core")
public record CoreProperties(List<BootstrapServer> bootstrapServers) {

    public CoreProperties {
        bootstrapServers = bootstrapServers == null ? List.of() : List.copyOf(bootstrapServers);
    }

    /** A server whose token comes from the configuration instead of the Console. Meant for development only. */
    public record BootstrapServer(String name, ServerRole role, String token) {
    }
}
