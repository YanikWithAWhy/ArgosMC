package dev.argos.core.servers;

import dev.argos.core.CoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

/** Registers the servers from {@code argos.core.bootstrap-servers} before the WebSocket endpoint opens. */
@Component
class BootstrapServers implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(BootstrapServers.class);

    private final CoreProperties properties;
    private final ServerRegistry registry;

    BootstrapServers(CoreProperties properties, ServerRegistry registry) {
        this.properties = properties;
        this.registry = registry;
    }

    @Override
    public void afterSingletonsInstantiated() {
        for (CoreProperties.BootstrapServer server : properties.bootstrapServers()) {
            registry.registerWithToken(server.name(), server.role(), server.token());
            log.warn("Server '{}' uses a token from the configuration. Only do this for local development.",
                    server.name());
        }
    }
}
