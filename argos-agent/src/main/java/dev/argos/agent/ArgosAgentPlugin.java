package dev.argos.agent;

import com.google.gson.JsonObject;
import dev.argos.common.CoreClient;
import dev.argos.common.CoreConnectionConfig;
import dev.argos.common.Events;
import dev.argos.common.JulLogger;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.Hello;
import dev.argos.protocol.ProtocolVersion;
import dev.argos.protocol.ServerRole;
import org.bukkit.plugin.java.JavaPlugin;

public final class ArgosAgentPlugin extends JavaPlugin {

    private CoreClient client;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        CoreConnectionConfig connection;
        try {
            connection = CoreConnectionConfig.of(getConfig().getString("core.url"), getConfig().getString("core.token"));
        } catch (IllegalArgumentException e) {
            getLogger().severe("Not connected to an Argos Core: " + e.getMessage()
                    + ". Set it in plugins/Argos/config.yml and restart the server.");
            return;
        }

        Hello hello = new Hello(ProtocolVersion.CURRENT, ServerRole.AGENT, getServer().getName(),
                getServer().getBukkitVersion(), getDescription().getVersion());
        client = new CoreClient(connection, hello, new JulLogger(getLogger()));
        client.start();
        client.send(Events.server(EventTypes.SERVER_START, serverInfo()));
        getServer().getPluginManager().registerEvents(new PlayerListener(client), this);
    }

    @Override
    public void onDisable() {
        if (client != null) {
            client.close();
            client = null;
        }
    }

    private JsonObject serverInfo() {
        JsonObject data = new JsonObject();
        data.addProperty("platform", getServer().getName());
        data.addProperty("version", getServer().getVersion());
        data.addProperty("maxPlayers", getServer().getMaxPlayers());
        return data;
    }
}
