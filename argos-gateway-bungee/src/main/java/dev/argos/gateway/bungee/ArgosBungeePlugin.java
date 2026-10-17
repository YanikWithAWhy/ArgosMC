package dev.argos.gateway.bungee;

import dev.argos.common.CoreClient;
import dev.argos.common.CoreConnectionConfig;
import dev.argos.common.JulLogger;
import dev.argos.gateway.GatewayConfig;
import dev.argos.gateway.GatewayEvents;
import dev.argos.protocol.Hello;
import dev.argos.protocol.ProtocolVersion;
import dev.argos.protocol.ServerRole;
import java.io.IOException;
import java.nio.file.Path;
import java.util.logging.Level;
import net.md_5.bungee.api.plugin.Plugin;

public final class ArgosBungeePlugin extends Plugin {

    private CoreClient client;

    @Override
    public void onEnable() {
        Path dataDirectory = getDataFolder().toPath();
        CoreConnectionConfig connection;
        try {
            connection = GatewayConfig.load(dataDirectory);
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Could not read " + dataDirectory.resolve(GatewayConfig.FILE_NAME), e);
            return;
        } catch (IllegalArgumentException e) {
            getLogger().severe("Not connected to an Argos Core: " + e.getMessage() + ". Set it in "
                    + dataDirectory.resolve(GatewayConfig.FILE_NAME) + " and restart the proxy.");
            return;
        }

        String platform = getProxy().getName();
        String version = getProxy().getVersion();
        Hello hello = new Hello(ProtocolVersion.CURRENT, ServerRole.GATEWAY, platform, version,
                getDescription().getVersion());
        client = new CoreClient(connection, hello, new JulLogger(getLogger()));
        client.start();
        client.send(GatewayEvents.proxyStart(platform, version));
        getProxy().getPluginManager().registerListener(this, new PlayerListener(client));
    }

    @Override
    public void onDisable() {
        if (client != null) {
            client.close();
            client = null;
        }
    }
}
