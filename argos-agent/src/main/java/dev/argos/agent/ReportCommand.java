package dev.argos.agent;

import com.google.gson.JsonObject;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.ReportRequest;
import dev.argos.protocol.rpc.ReportResult;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

/**
 * {@code /report <player>}: opens the report book, then sends the report with a snapshot of evidence. The buttons of
 * the book come back here as {@code /report #<action>}.
 */
final class ReportCommand implements CommandExecutor, TabCompleter {

    private static final Map<UUID, Long> LAST_REPORT = new ConcurrentHashMap<>();

    private final ArgosAgentPlugin plugin;

    ReportCommand(ArgosAgentPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player reporter)) {
            sender.sendMessage(plugin.messages().get("command.players-only"));
            return true;
        }
        if (args.length >= 1 && args[0].startsWith(ReportMenu.ACTION_PREFIX)) {
            ReportMenu.click(plugin, reporter, args[0].substring(ReportMenu.ACTION_PREFIX.length()),
                    args.length > 1 ? args[1] : null);
            return true;
        }
        if (args.length != 1) {
            reporter.sendMessage(plugin.messages().get("command.usage.report"));
            return true;
        }
        if (args[0].equalsIgnoreCase(reporter.getName())) {
            reporter.sendMessage(plugin.messages().get("report.self"));
            return true;
        }
        Duration wait = remainingCooldown(reporter);
        if (!wait.isZero()) {
            reporter.sendMessage(plugin.messages().get("report.cooldown", (wait.toSeconds() + 1) + "s"));
            return true;
        }
        ReportMenu.open(plugin, reporter, args[0]);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        String prefix = args[0].toLowerCase(Locale.ROOT);
        return plugin.getServer().getOnlinePlayers().stream()
                .map(Player::getName)
                .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix) && !name.equals(sender.getName()))
                .toList();
    }

    /** @param description the reporter's own words, or {@code null} */
    static void submit(ArgosAgentPlugin plugin, Player reporter, String target, String category, String description) {
        LAST_REPORT.put(reporter.getUniqueId(), System.currentTimeMillis());
        Player reported = plugin.getServer().getPlayerExact(target);
        if (reported != null && plugin.blackbox() != null) {
            plugin.blackbox().reported(reported.getUniqueId(), category);
        }
        ReportRequest request = new ReportRequest(reporter.getUniqueId(), reporter.getName(), target, category, description,
                evidence(plugin, reporter, target));
        plugin.client().request(Actions.REPORT, request, ReportResult.class).whenComplete((result, error) -> {
            String message = error == null
                    ? plugin.messages().get("report.sent", target)
                    : plugin.messages().error(error);
            plugin.sync(() -> reporter.sendMessage(message));
        });
    }

    private Duration remainingCooldown(Player reporter) {
        Long last = LAST_REPORT.get(reporter.getUniqueId());
        if (last == null) {
            return Duration.ZERO;
        }
        Duration left = plugin.config().reportCooldown().minusMillis(System.currentTimeMillis() - last);
        return left.isNegative() ? Duration.ZERO : left;
    }

    /** Where both players were and what they last wrote, at the moment of the report. */
    private static JsonObject evidence(ArgosAgentPlugin plugin, Player reporter, String target) {
        JsonObject evidence = new JsonObject();
        evidence.addProperty("server", plugin.serverName());
        evidence.add("reporter", snapshot(plugin, reporter));
        Player targetPlayer = plugin.getServer().getPlayerExact(target);
        if (targetPlayer != null) {
            evidence.add("target", snapshot(plugin, targetPlayer));
        }
        return evidence;
    }

    private static JsonObject snapshot(ArgosAgentPlugin plugin, Player player) {
        Location location = player.getLocation();
        JsonObject snapshot = new JsonObject();
        snapshot.addProperty("name", player.getName());
        if (location.getWorld() != null) {
            snapshot.addProperty("world", location.getWorld().getName());
        }
        snapshot.addProperty("x", Math.round(location.getX() * 10) / 10.0);
        snapshot.addProperty("y", Math.round(location.getY() * 10) / 10.0);
        snapshot.addProperty("z", Math.round(location.getZ() * 10) / 10.0);
        snapshot.addProperty("ping", player.getPing());
        snapshot.add("chat", plugin.chatHistory().recent(player.getUniqueId()));
        return snapshot;
    }
}
