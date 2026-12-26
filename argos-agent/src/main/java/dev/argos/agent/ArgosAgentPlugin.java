package dev.argos.agent;

import com.google.gson.JsonObject;
import dev.argos.agent.anticheat.AnticheatEngine;
import dev.argos.agent.panoptes.RuleEngine;
import dev.argos.agent.replay.Replays;
import dev.argos.api.ArgosApi;
import dev.argos.common.CoreClient;
import dev.argos.common.Events;
import dev.argos.common.JulLogger;
import dev.argos.common.LoginGuard;
import dev.argos.common.Messages;
import dev.argos.common.PunishmentCache;
import dev.argos.common.RoleNodeChecker;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.Hello;
import dev.argos.protocol.ProtocolVersion;
import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.BlackboxReplay;
import dev.argos.protocol.rpc.BlackboxReplayStart;
import dev.argos.protocol.rpc.PanoptesPlayer;
import dev.argos.protocol.rpc.PanoptesRules;
import dev.argos.protocol.rpc.PanoptesTrigger;
import dev.argos.protocol.rpc.KickPlayer;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.PlayerNotice;
import dev.argos.protocol.rpc.PresenceReport;
import dev.argos.protocol.rpc.PresenceResult;
import dev.argos.protocol.rpc.PunishmentInfo;
import dev.argos.protocol.rpc.StaffAlert;
import dev.argos.protocol.rpc.Topics;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

public final class ArgosAgentPlugin extends JavaPlugin {

    private static final long FLAG_FLUSH_TICKS = 100;
    private static final long DROP_FLUSH_TICKS = 40;
    private static final long ROLE_CHECK_TICKS = 20 * 60;

    private AgentConfig config;
    private CoreClient client;
    private Messages messages;
    private PunishmentCache punishments;
    private StaffRoster roster;
    private LoginGuard loginGuard;
    private RoleNodeChecker roleNodes;
    private FlagCollector flags;
    private DropCollector drops;
    private Blackbox blackbox;
    private Replays replays;
    private ConsoleCommand consoleCommand;
    private final ChatHistory chatHistory = new ChatHistory();
    private volatile String serverName = "?";
    private final RuleEngine panoptes = new RuleEngine(() -> serverName, java.time.ZoneId.systemDefault());
    private PanoptesListener panoptesListener;
    private boolean packetsLoaded;
    private AnticheatEngine anticheat;

    @Override
    public void onLoad() {
        try {
            AnticheatEngine.load(this);
            packetsLoaded = true;
        } catch (RuntimeException | LinkageError e) {
            getLogger().log(java.util.logging.Level.WARNING,
                    "PacketEvents did not load on this server; the own anticheat checks stay off", e);
        }
    }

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
        messages = Messages.load(dataDirectory, logger).withAppeal(config.appeal());
        // Behind a proxy only the proxy's config can allow /punish in game; the Core ignores it from here.
        Hello hello = new Hello(ProtocolVersion.CURRENT, ServerRole.AGENT, config.standalone(),
                config.standalone() && config.inGamePunishments(), getServer().getName(),
                getServer().getBukkitVersion(), getDescription().getVersion());
        client = new CoreClient(config.connection(), hello, logger, dataDirectory.resolve("event-buffer.json"));
        client.onWelcome(welcome -> {
            serverName = welcome.serverName();
            messages.useAppealPage(welcome.appealUrl());
            if (config.standalone()) {
                // Without a proxy, this server says who is on it, so the Core knows after its own restart too.
                sync(this::reportPresence);
            }
        });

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
        client.onPush(Topics.PLAYER_NOTICE, json -> {
            PlayerNotice notice = Payloads.fromJson(json, PlayerNotice.class);
            sync(() -> showNotice(notice));
        });

        if (config.standalone()) {
            // Without a proxy, this server checks logins and carries out kicks itself.
            loginGuard = new LoginGuard(punishments, messages, config.allowWhenCoreUnknown());
            loginGuard.bind(client, logger);
            punishments.onAdded(punishment -> sync(() -> loginGuard.playersToKick(punishment)
                    .forEach(playerId -> kick(playerId, loginGuard.denial(playerId, punishment)))));
            client.onPush(Topics.KICK_PLAYER, json -> {
                KickPlayer kick = Payloads.fromJson(json, KickPlayer.class);
                sync(() -> kick(kick.playerId(), messages.get("kick.message", messages.reasons(kick.punishment()))));
            });
            // Without a proxy, this server also tells the Core which role nodes its players have.
            roleNodes = new RoleNodeChecker(client, new BukkitRoleNodes(this), logger);
            roleNodes.bind();
            roleNodes.connectLuckPerms();
            getServer().getScheduler().runTaskTimer(this, roleNodes::tick, ROLE_CHECK_TICKS, ROLE_CHECK_TICKS);
        }

        flags = new FlagCollector(client::send);
        drops = new DropCollector(client::send);
        consoleCommand = new ConsoleCommand(this);
        consoleCommand.bind(client);
        panoptesListener = new PanoptesListener(this, panoptes);
        flags.onFirstFlag((playerId, source, check) -> panoptesListener.flagged(playerId, check));
        punishments.onAdded(punishment -> sync(() -> panoptesListener.punished(punishment)));
        punishments.onRevoked(punishment -> sync(() -> panoptesListener.lifted(punishment)));
        if (config.recording().blackbox()) {
            blackbox = new Blackbox(this, config.recording().blackboxEntities());
            flags.onAnyFirstFlag(blackbox::flagged);
        }
        client.onPush(Topics.PANOPTES_RULES, json -> panoptes.update(Payloads.fromJson(json, PanoptesRules.class)));
        client.onPush(Topics.PANOPTES_PLAYER, json -> {
            PanoptesPlayer player = Payloads.fromJson(json, PanoptesPlayer.class);
            // Only for players who are here; the others get theirs when they join.
            if (getServer().getPlayer(player.player()) != null) {
                panoptes.learn(player, System.currentTimeMillis());
                if (player.facts() != null) {
                    sync(() -> panoptesListener.known(player.player()));
                }
            }
        });
        client.onPush(Topics.PANOPTES_TRIGGER, json -> {
            PanoptesTrigger trigger = Payloads.fromJson(json, PanoptesTrigger.class);
            sync(() -> panoptesListener.triggered(trigger.player(), trigger.trigger(), trigger.detail()));
        });
        replays = new Replays(this, messages, packetsLoaded, client::send);
        client.onPush(Topics.BLACKBOX_REPLAY, json -> replays.prepare(Payloads.fromJson(json, BlackboxReplay.class)));
        client.onPush(Topics.BLACKBOX_REPLAY_START,
                json -> replays.start(Payloads.fromJson(json, BlackboxReplayStart.class)));

        client.start();
        JsonObject data = new JsonObject();
        data.addProperty("platform", getServer().getName());
        data.addProperty("version", getServer().getVersion());
        client.send(Events.server(EventTypes.SERVER_START, data));

        getServer().getPluginManager().registerEvents(new PlayerListener(this), this);
        getServer().getPluginManager().registerEvents(new ChatListener(this), this);
        getServer().getPluginManager().registerEvents(panoptesListener, this);
        getServer().getPluginManager().registerEvents(new GameListener(this, drops), this);
        getServer().getPluginManager().registerEvents(new ReportMenu.Listener(this), this);
        getServer().getPluginManager().registerEvents(replays, this);
        replays.start();
        if (blackbox != null) {
            getServer().getPluginManager().registerEvents(blackbox, this);
            getServer().getPluginManager().registerEvents(blackbox.blocks(), this);
            getServer().getScheduler().runTaskTimer(this, blackbox::tick, Blackbox.TICKS, Blackbox.TICKS);
        }
        register("report", new ReportCommand(this));
        register("appeal", new AppealCommand(this));
        register(ConsoleCommand.NAME, consoleCommand);
        connectAnticheats();
        if (packetsLoaded) {
            anticheat = new AnticheatEngine(this, new AnticheatLink(this));
            try {
                anticheat.start();
            } catch (RuntimeException | LinkageError e) {
                getLogger().log(java.util.logging.Level.WARNING, "The own anticheat checks did not start", e);
            }
        }
        getServer().getServicesManager().register(ArgosApi.class, new AgentApi(this, flags), this, ServicePriority.Normal);
        getServer().getScheduler().runTaskTimerAsynchronously(this,
                () -> flags.flushDue(System.currentTimeMillis()), FLAG_FLUSH_TICKS, FLAG_FLUSH_TICKS);
        getServer().getScheduler().runTaskTimerAsynchronously(this,
                () -> drops.flushDue(System.currentTimeMillis()), DROP_FLUSH_TICKS, DROP_FLUSH_TICKS);
        StaffCommands staffCommands = new StaffCommands(this);
        for (String command : StaffCommands.NAMES) {
            register(command, staffCommands);
        }
    }

    @Override
    public void onDisable() {
        if (anticheat != null) {
            anticheat.stop();
            anticheat = null;
        }
        if (flags != null) {
            flags.flushAll();
        }
        if (drops != null) {
            drops.flushAll();
        }
        if (replays != null) {
            replays.close();
            replays = null;
        }
        if (blackbox != null) {
            blackbox.close();
        }
        if (roleNodes != null) {
            roleNodes.close();
            roleNodes = null;
        }
        if (client != null) {
            client.close();
            client = null;
        }
    }

    /** Everyone on this standalone server, for the Core's check that a server speaks only for its own players. */
    private void reportPresence() {
        var present = getServer().getOnlinePlayers().stream()
                .map(player -> new PresenceReport.Present(player.getUniqueId(), player.getName(), null))
                .toList();
        CoreClient connected = client;
        if (connected == null) {
            return;
        }
        connected.request(Actions.PRESENCE, new PresenceReport(present), PresenceResult.class).exceptionally(error -> {
            getLogger().warning("Could not tell the Argos Core who is online: " + error.getMessage());
            return null;
        });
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

    /** Only used when standalone. */
    RoleNodeChecker roleNodes() {
        return roleNodes;
    }

    RuleEngine panoptes() {
        return panoptes;
    }

    ChatHistory chatHistory() {
        return chatHistory;
    }

    String serverName() {
        return serverName;
    }

    DropCollector drops() {
        return drops;
    }

    /** {@code null} when the blackbox is switched off in the config. */
    Blackbox blackbox() {
        return blackbox;
    }

    /** Whether PacketEvents runs here: the own checks, skins and replays need it. */
    boolean packetsLoaded() {
        return packetsLoaded;
    }

    FlagCollector flags() {
        return flags;
    }

    ConsoleCommand consoleCommand() {
        return consoleCommand;
    }

    /** Grim and Vulcan are optional; their bridges are only loaded when the plugin is there. */
    private void connectAnticheats() {
        if (getServer().getPluginManager().getPlugin(GrimBridge.PLUGIN_NAME) != null) {
            try {
                GrimBridge.register(this, flags);
            } catch (LinkageError e) {
                getLogger().warning("This Grim version has a different API than Argos expects; its flags are not "
                        + "read (" + e + ")");
            }
        }
        VulcanBridge.register(this, flags);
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

    /** Main thread only. A player who left in the meantime does not see it. */
    private void showNotice(PlayerNotice notice) {
        Player player = getServer().getPlayer(notice.player());
        if (player != null) {
            List<String> args = notice.args() == null ? List.of() : notice.args();
            player.sendMessage(messages.get(notice.key(), args.toArray()));
        }
    }

    private void notifyPlayer(PunishmentInfo punishment) {
        Player player = getServer().getPlayer(punishment.playerId());
        if (player == null) {
            return;
        }
        switch (punishment.type()) {
            case MUTE -> {
                player.sendMessage(messages.get("mute.notice", messages.reasons(punishment),
                        messages.expiry(punishment)));
                if (messages.appealsOn()) {
                    player.sendMessage(messages.get("mute.appeal"));
                }
            }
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
