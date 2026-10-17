package dev.argos.gateway.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.util.ProxyVersion;
import dev.argos.common.CoreClient;
import dev.argos.common.CoreConnectionConfig;
import dev.argos.gateway.GatewayConfig;
import dev.argos.gateway.GatewayEvents;
import dev.argos.protocol.Hello;
import dev.argos.protocol.ProtocolVersion;
import dev.argos.protocol.ServerRole;
import java.io.IOException;
import java.nio.file.Path;
import org.slf4j.Logger;

@Plugin(
        id = "argos",
        name = "Argos",
        version = BuildInfo.VERSION,
        description = "Reports, anticheat and punishments for Spigot and Paper networks")
public final class ArgosVelocityPlugin {

    private final ProxyServer proxy;
    private final Logger logger;
    private final Path dataDirectory;
    private CoreClient client;

    @Inject
    public ArgosVelocityPlugin(ProxyServer proxy, Logger logger, @DataDirectory Path dataDirectory) {
        this.proxy = proxy;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    @Subscribe
    public void onProxyInitialize(ProxyInitializeEvent event) {
        CoreConnectionConfig connection;
        try {
            connection = GatewayConfig.load(dataDirectory);
        } catch (IOException e) {
            logger.error("Could not read {}", dataDirectory.resolve(GatewayConfig.FILE_NAME), e);
            return;
        } catch (IllegalArgumentException e) {
            logger.error("Not connected to an Argos Core: {}. Set it in {} and restart the proxy.", e.getMessage(),
                    dataDirectory.resolve(GatewayConfig.FILE_NAME));
            return;
        }

        ProxyVersion version = proxy.getVersion();
        Hello hello = new Hello(ProtocolVersion.CURRENT, ServerRole.GATEWAY, version.getName(), version.getVersion(),
                BuildInfo.VERSION);
        client = new CoreClient(connection, hello, new Slf4jLogger(logger));
        client.start();
        client.send(GatewayEvents.proxyStart(version.getName(), version.getVersion()));
        proxy.getEventManager().register(this, new PlayerListener(client));
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        if (client != null) {
            client.close();
            client = null;
        }
    }
}
