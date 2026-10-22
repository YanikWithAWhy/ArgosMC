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
 * {@code /console setup} gives a staff member the one-time link for their Console account. {@code /console
 * confirm} is what the number buttons run when someone confirms a Console login in game.
 */
final class ConsoleCommand implements CommandExecutor, TabCompleter {

    static final String NAME = "console";
    static final String PERMISSION = "argos.console.access";

    private final ArgosAgentPlugin plugin;
    private final Messages messages;
    /** Prompts shown on this server, so a click only answers a prompt its player actually got. */
    private final Map<String, UUID> prompts = new ConcurrentHashMap<>();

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
        } else if (args.length == 3 && args[0].equalsIgnoreCase("confirm")) {
            confirm(player, args[1], args[2]);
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
        prompts.put(prompt.challenge(), player.getUniqueId());
        player.sendMessage(messages.get("console.confirm-prompt"));
        List<BaseComponent> buttons = prompt.options().stream().map(option -> {
            BaseComponent button = TextComponent.fromLegacy(messages.get("console.confirm-button", option));
            button.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
                    "/" + NAME + " confirm " + prompt.challenge() + " " + option));
            button.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                    new Text(messages.get("console.confirm-hover", option))));
            return button;
        }).toList();
        player.spigot().sendMessage(buttons.toArray(BaseComponent[]::new));
        player.sendMessage(messages.get("console.confirm-warning"));
    }

    private void confirm(Player player, String challenge, String number) {
        if (!player.getUniqueId().equals(prompts.remove(challenge))) {
            player.sendMessage(messages.get("console.confirm-expired"));
            return;
        }
        int value;
        try {
            value = Integer.parseInt(number);
        } catch (NumberFormatException e) {
            player.sendMessage(messages.get("console.confirm-expired"));
            return;
        }
        plugin.client().request(Actions.CONSOLE_CONFIRM, new ConsoleConfirmRequest(player.getUniqueId(), challenge,
                value), ConsoleConfirmResult.class).whenComplete((result, error) -> plugin.sync(() -> {
                    if (error != null) {
                        player.sendMessage(messages.error(error));
                    } else {
                        player.sendMessage(messages.get(result.confirmed() ? "console.confirmed" : "console.confirm-wrong"));
                    }
                }));
    }

    void forget(UUID playerId) {
        prompts.values().removeIf(playerId::equals);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        return args.length == 1 && "setup".startsWith(args[0].toLowerCase(Locale.ROOT))
                ? List.of("setup") : List.of();
    }
}
