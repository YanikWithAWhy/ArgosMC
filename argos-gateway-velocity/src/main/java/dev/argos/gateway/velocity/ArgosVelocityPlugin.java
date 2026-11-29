package dev.argos.gateway.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Dependency;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.util.ProxyVersion;
import dev.argos.gateway.GatewayConfig;
import dev.argos.gateway.GatewayPlatform;
import dev.argos.gateway.GatewayRuntime;
import dev.argos.protocol.Hello;
import dev.argos.protocol.ProtocolVersion;
import dev.argos.protocol.ServerRole;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.slf4j.Logger;

@Plugin(
        id = "argos",
        name = "Argos",
        version = BuildInfo.VERSION,
        description = "Reports, anticheat and punishments for Spigot and Paper networks",
        // Loaded first when installed, so Argos can read role nodes of offline staff.
        dependencies = @Dependency(id = "luckperms", optional = true))
public final class ArgosVelocityPlugin implements GatewayPlatform {

    private final ProxyServer proxy;
    private final Logger logger;
    private final Path dataDirectory;
    private GatewayRuntime runtime;

    @Inject
    public ArgosVelocityPlugin(ProxyServer proxy, Logger logger, @DataDirectory Path dataDirectory) {
        this.proxy = proxy;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    @Subscribe
    public void onProxyInitialize(ProxyInitializeEvent event) {
        GatewayConfig config;
        try {
            config = GatewayConfig.load(dataDirectory);
        } catch (IOException e) {
            logger.error("Could not read {}", dataDirectory.resolve(GatewayConfig.FILE_NAME), e);
            return;
        } catch (IllegalArgumentException e) {
            logger.error("Not connected to an Argos Core: {}. Set it in {} and restart the proxy.", e.getMessage(),
                    dataDirectory.resolve(GatewayConfig.FILE_NAME));
            return;
        }

        ProxyVersion version = proxy.getVersion();
        Hello hello = new Hello(ProtocolVersion.CURRENT, ServerRole.GATEWAY, false, config.inGamePunishments(), version.getName(),
                version.getVersion(), BuildInfo.VERSION);
        runtime = new GatewayRuntime(dataDirectory, config, hello, new Slf4jLogger(logger), this);
        runtime.start(version.getName(), version.getVersion());
        proxy.getEventManager().register(this, new PlayerListener(runtime));
        GatewayRuntime started = runtime;
        proxy.getScheduler().buildTask(this, started::checkRoles).repeat(1, TimeUnit.MINUTES).schedule();
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        if (runtime != null) {
            runtime.close();
            runtime = null;
        }
    }

    @Override
    public void kick(UUID playerId, String message) {
        proxy.getPlayer(playerId).ifPresent(player -> player.disconnect(component(message)));
    }

    @Override
    public void connect(UUID playerId, String server) {
        proxy.getPlayer(playerId).ifPresent(player -> proxy.getServer(server)
                .ifPresent(target -> player.createConnectionRequest(target).fireAndForget()));
    }

    @Override
    public boolean hasPermission(UUID playerId, String permission) {
        return proxy.getPlayer(playerId).map(player -> player.hasPermission(permission)).orElse(false);
    }

    @Override
    public Map<UUID, String> onlinePlayers() {
        Map<UUID, String> online = new HashMap<>();
        proxy.getAllPlayers().forEach(player -> online.put(player.getUniqueId(), player.getUsername()));
        return online;
    }

    @Override
    public Map<UUID, String> currentServers() {
        Map<UUID, String> servers = new HashMap<>();
        proxy.getAllPlayers().forEach(player -> player.getCurrentServer()
                .ifPresent(server -> servers.put(player.getUniqueId(), server.getServerInfo().getName())));
        return servers;
    }

    static Component component(String legacyText) {
        return LegacyComponentSerializer.legacySection().deserialize(legacyText);
    }
}
