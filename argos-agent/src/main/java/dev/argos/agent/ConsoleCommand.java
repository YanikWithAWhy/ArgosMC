package dev.argos.agent;

import dev.argos.common.CoreClient;
import dev.argos.common.Messages;
import dev.argos.common.TimeFormat;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.ConsoleConfirmPrompt;
import dev.argos.protocol.rpc.ConsoleConfirmRequest;
import dev.argos.protocol.rpc.ConsoleConfirmResult;
import dev.argos.protocol.rpc.ConsoleSetupRequest;
import dev.argos.protocol.rpc.ConsoleSetupResult;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.Topics;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

/**
 * {@code /console setup} gives a staff member the one-time link for their Console account. {@code /console confirm
 * <number>} confirms a Console login with the number the Console shows, {@code /console deny} cancels it.
 */
final class ConsoleCommand implements CommandExecutor, TabCompleter {

    static final String NAME = "console";
    static final String PERMISSION = "argos.console.access";

    private final ArgosAgentPlugin plugin;
    private final Messages messages;
    /** The login each player on this server was last asked to confirm, by its challenge. */
    private final Map<UUID, String> prompts = new ConcurrentHashMap<>();

    ConsoleCommand(ArgosAgentPlugin plugin) {
        this.plugin = plugin;
        this.messages = plugin.messages();
    }

    void bind(CoreClient client) {
        client.onPush(Topics.CONSOLE_CONFIRM_PROMPT, json -> {
            ConsoleConfirmPrompt prompt = Payloads.fromJson(json, ConsoleConfirmPrompt.class);
            plugin.sync(() -> show(prompt));
        });
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(messages.get("command.players-only"));
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("setup")) {
            setup(player);
        } else if (args.length == 2 && args[0].equalsIgnoreCase("confirm")) {
            answer(player, args[1]);
        } else if (args.length == 1 && args[0].equalsIgnoreCase("deny")) {
            answer(player, null);
        } else {
            player.sendMessage(messages.get("command.usage.console"));
        }
        return true;
    }

    private void setup(Player player) {
        if (!player.hasPermission(PERMISSION)) {
            player.sendMessage(messages.get("console.no-permission"));
            return;
        }
        plugin.client().request(Actions.CONSOLE_SETUP, new ConsoleSetupRequest(player.getUniqueId(), player.getName()),
                ConsoleSetupResult.class).whenComplete((result, error) -> plugin.sync(() -> {
                    if (error != null) {
                        player.sendMessage(messages.error(error));
                        return;
                    }
                    BaseComponent link = TextComponent.fromLegacy(messages.get("console.setup-button"));
                    link.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, result.url()));
                    link.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                            new Text(messages.get("console.setup-hover"))));
                    player.spigot().sendMessage(TextComponent.fromLegacy(messages.get("console.setup-link")), link);
                    player.sendMessage(messages.get("console.setup-expires", TimeFormat.dateTime(result.expiresAt())));
                }));
    }

    /** Main thread only. */
    private void show(ConsoleConfirmPrompt prompt) {
        Player player = plugin.getServer().getPlayer(prompt.playerId());
        if (player == null) {
            return;
        }
        prompts.put(player.getUniqueId(), prompt.challenge());
        player.sendMessage(messages.get("console.confirm-prompt"));
        BaseComponent type = TextComponent.fromLegacy(messages.get("console.confirm-type"));
        type.setClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/" + NAME + " confirm "));
        type.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(messages.get("console.confirm-type-hover"))));
        BaseComponent deny = TextComponent.fromLegacy(messages.get("console.confirm-deny"));
        deny.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/" + NAME + " deny"));
        deny.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(messages.get("console.confirm-deny-hover"))));
        player.spigot().sendMessage(type, new TextComponent("  "), deny);
        player.sendMessage(messages.get("console.confirm-warning"));
    }

    /** @param number what the player typed, or {@code null} for "not me", which cancels the login */
    private void answer(Player player, String number) {
        String challenge = prompts.remove(player.getUniqueId());
        if (challenge == null) {
            player.sendMessage(messages.get("console.confirm-none"));
            return;
        }
        int value;
        try {
            value = number == null ? 0 : Integer.parseInt(number.strip());
        } catch (NumberFormatException e) {
            // Anything but the number is a wrong answer; the login is cancelled like for any wrong number.
            value = -1;
        }
        boolean denied = number == null;
        plugin.client().request(Actions.CONSOLE_CONFIRM, new ConsoleConfirmRequest(player.getUniqueId(), challenge,
                value), ConsoleConfirmResult.class).whenComplete((result, error) -> plugin.sync(() -> {
                    if (error != null) {
                        player.sendMessage(messages.error(error));
                    } else if (denied) {
                        player.sendMessage(messages.get("console.confirm-denied"));
                    } else {
                        player.sendMessage(messages.get(result.confirmed() ? "console.confirmed" : "console.confirm-wrong"));
                    }
                }));
    }

    void forget(UUID playerId) {
        prompts.remove(playerId);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        String typed = args[0].toLowerCase(Locale.ROOT);
        return java.util.stream.Stream.of("setup", "confirm", "deny").filter(option -> option.startsWith(typed)).toList();
    }
}
