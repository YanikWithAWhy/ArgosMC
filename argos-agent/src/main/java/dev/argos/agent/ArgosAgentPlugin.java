package dev.argos.agent;

import com.google.gson.JsonObject;
import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.common.JulLogger;
import dev.argos.common.LoginGuard;
import dev.argos.common.Messages;
import dev.argos.common.PunishmentCache;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.Hello;
import dev.argos.protocol.ProtocolVersion;
import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.KickPlayer;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.PunishmentInfo;
import dev.argos.protocol.rpc.StaffAlert;
import dev.argos.protocol.rpc.Topics;
import java.nio.file.Path;
import java.util.UUID;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class ArgosAgentPlugin extends JavaPlugin {

    private AgentConfig config;
    private CoreClient client;
    private Messages messages;
    private PunishmentCache punishments;
    private StaffRoster roster;
    private LoginGuard loginGuard;
    private final ChatHistory chatHistory = new ChatHistory();
    private volatile String serverName = "?";

    @Override
    public void onEnable() {
        saveDefaultConfig();
        try {
            config = AgentConfig.from(getConfig());
        } catch (IllegalArgumentException e) {
            getLogger().severe("Not connected to an Argos Core: " + e.getMessage()
                    + ". Set it in plugins/Argos/config.yml and restart the server.");
            return;
        }

        Path dataDirectory = getDataFolder().toPath();
        JulLogger logger = new JulLogger(getLogger());
        messages = Messages.load(dataDirectory, logger);
        Hello hello = new Hello(ProtocolVersion.CURRENT, ServerRole.AGENT, config.standalone(), getServer().getName(),
                getServer().getBukkitVersion(), getDescription().getVersion());
        client = new CoreClient(config.connection(), hello, logger, dataDirectory.resolve("event-buffer.json"));
        client.onWelcome(welcome -> serverName = welcome.serverName());

        punishments = new PunishmentCache(dataDirectory.resolve("punishments.json"), logger);
        punishments.bind(client);
        punishments.onAdded(punishment -> sync(() -> notifyPlayer(punishment)));
        punishments.onRevoked(punishment -> sync(() -> notifyRevoked(punishment)));

        roster = new StaffRoster(this);
        roster.bind(client);
        Alerts alerts = new Alerts(this, roster, messages);
        client.onPush(Topics.STAFF_ALERT, json -> {
            StaffAlert alert = Payloads.fromJson(json, StaffAlert.class);
            sync(() -> alerts.show(alert));
        });

        if (config.standalone()) {
            // Without a proxy, this server checks logins and carries out kicks itself.
            loginGuard = new LoginGuard(punishments, messages, config.allowWhenCoreUnknown());
            loginGuard.bind(client);
            punishments.onAdded(punishment -> sync(() -> loginGuard.playersToKick(punishment)
                    .forEach(playerId -> kick(playerId, messages.denial(punishment)))));
            client.onPush(Topics.KICK_PLAYER, json -> {
                KickPlayer kick = Payloads.fromJson(json, KickPlayer.class);
                sync(() -> kick(kick.playerId(), messages.get("kick.message", messages.reasons(kick.punishment()))));
            });
        }

        client.start();
        JsonObject data = new JsonObject();
        data.addProperty("platform", getServer().getName());
        data.addProperty("version", getServer().getVersion());
        client.send(Events.server(EventTypes.SERVER_START, data));

        getServer().getPluginManager().registerEvents(new PlayerListener(this), this);
        getServer().getPluginManager().registerEvents(new ChatListener(this), this);
        getServer().getPluginManager().registerEvents(new ReportMenu.Listener(this), this);
        register("report", new ReportCommand(this));
        StaffCommands staffCommands = new StaffCommands(this);
        for (String command : StaffCommands.NAMES) {
            register(command, staffCommands);
        }
    }

    @Override
    public void onDisable() {
        if (client != null) {
            client.close();
            client = null;
        }
    }

    /** Runs the task on the main thread; Core callbacks arrive on the connection thread. */
    void sync(Runnable task) {
        if (isEnabled()) {
            getServer().getScheduler().runTask(this, task);
        }
    }

    AgentConfig config() {
        return config;
    }

    CoreClient client() {
        return client;
    }

    Messages messages() {
        return messages;
    }

    PunishmentCache punishments() {
        return punishments;
    }

    StaffRoster roster() {
        return roster;
    }

    /** {@code null} unless standalone. */
    LoginGuard loginGuard() {
        return loginGuard;
    }

    ChatHistory chatHistory() {
        return chatHistory;
    }

    String serverName() {
        return serverName;
    }

    private void register(String name, CommandExecutor executor) {
        PluginCommand command = getCommand(name);
        if (command == null) {
            return;
        }
        command.setExecutor(executor);
        if (executor instanceof TabCompleter completer) {
            command.setTabCompleter(completer);
        }
    }

    private void kick(UUID playerId, String message) {
        Player player = getServer().getPlayer(playerId);
        if (player != null) {
            player.kickPlayer(message);
        }
    }

    private void notifyPlayer(PunishmentInfo punishment) {
        Player player = getServer().getPlayer(punishment.playerId());
        if (player == null) {
            return;
        }
        switch (punishment.type()) {
            case MUTE -> player.sendMessage(messages.get("mute.notice", messages.reasons(punishment),
                    messages.expiry(punishment)));
            case WARN -> player.sendMessage(messages.get("warn.notice", messages.reasons(punishment)));
            default -> {
                // Bans and kicks are handled by whoever checks logins.
            }
        }
    }

    private void notifyRevoked(PunishmentInfo punishment) {
        Player player = getServer().getPlayer(punishment.playerId());
        if (player != null && punishment.type() == PunishmentType.MUTE
                && punishments.mute(player.getUniqueId(), System.currentTimeMillis()).isEmpty()) {
            player.sendMessage(messages.get("mute.lifted"));
        }
    }
}
