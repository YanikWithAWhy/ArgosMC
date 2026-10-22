package dev.argos.gateway.bungee;

import dev.argos.common.JulLogger;
import dev.argos.gateway.GatewayConfig;
import dev.argos.gateway.GatewayPlatform;
import dev.argos.gateway.GatewayRuntime;
import dev.argos.protocol.Hello;
import dev.argos.protocol.ProtocolVersion;
import dev.argos.protocol.ServerRole;
import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Level;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.config.ServerInfo;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.plugin.Plugin;

public final class ArgosBungeePlugin extends Plugin implements GatewayPlatform {

    private GatewayRuntime runtime;

    @Override
    public void onEnable() {
        Path dataDirectory = getDataFolder().toPath();
        GatewayConfig config;
        try {
            config = GatewayConfig.load(dataDirectory);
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
        Hello hello = new Hello(ProtocolVersion.CURRENT, ServerRole.GATEWAY, false, config.inGamePunishments(),
                platform, version, getDescription().getVersion());
        runtime = new GatewayRuntime(dataDirectory, config, hello, new JulLogger(getLogger()), this);
        runtime.start(platform, version);
        getProxy().getPluginManager().registerListener(this, new PlayerListener(runtime));
    }

    @Override
    public void onDisable() {
        if (runtime != null) {
            runtime.close();
            runtime = null;
        }
    }

    @Override
    public void kick(UUID playerId, String message) {
        ProxiedPlayer player = getProxy().getPlayer(playerId);
        if (player != null) {
            player.disconnect(TextComponent.fromLegacy(message));
        }
    }

    @Override
    public void connect(UUID playerId, String server) {
        ProxiedPlayer player = getProxy().getPlayer(playerId);
        ServerInfo target = getProxy().getServerInfo(server);
        if (player != null && target != null) {
            player.connect(target);
        }
    }
}
