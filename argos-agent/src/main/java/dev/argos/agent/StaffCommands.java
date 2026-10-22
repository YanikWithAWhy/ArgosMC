package dev.argos.agent;

import dev.argos.common.Messages;
import dev.argos.common.TimeFormat;
import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.CatalogEntry;
import dev.argos.protocol.rpc.CatalogRequest;
import dev.argos.protocol.rpc.CatalogResult;
import dev.argos.protocol.rpc.EmergencyRequest;
import dev.argos.protocol.rpc.EmergencyResult;
import dev.argos.protocol.rpc.GotoRequest;
import dev.argos.protocol.rpc.GotoResult;
import dev.argos.protocol.rpc.HistoryEntry;
import dev.argos.protocol.rpc.HistoryRequest;
import dev.argos.protocol.rpc.HistoryResult;
import dev.argos.protocol.rpc.KickRequest;
import dev.argos.protocol.rpc.PunishRequest;
import dev.argos.protocol.rpc.PunishResult;
import dev.argos.protocol.rpc.PunishmentInfo;
import dev.argos.protocol.rpc.QuickMuteRequest;
import dev.argos.protocol.rpc.RevokeRequest;
import dev.argos.protocol.rpc.SecurityBanRequest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Stream;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

/**
 * The staff commands. They only collect arguments and pass them to the Core, which checks the role of the staff
 * member and every rule. Punishments belong in the Console; {@code /punish} only works in game while the emergency
 * mode is on, or where the proxy's config allows it. Immediate measures always work.
 */
final class StaffCommands implements CommandExecutor, TabCompleter {

    static final List<String> NAMES = List.of("punish", "securityban", "kick", "mute", "unpunish", "history", "argos");

    private static final long CATALOG_MAX_AGE_MILLIS = Duration.ofMinutes(5).toMillis();

    private final ArgosAgentPlugin plugin;
    private final Messages messages;
    private volatile List<CatalogEntry> catalog = List.of();
    private volatile long catalogLoadedAt;

    StaffCommands(ArgosAgentPlugin plugin) {
        this.plugin = plugin;
        this.messages = plugin.messages();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player actor)) {
            sender.sendMessage(messages.get("command.players-only"));
            return true;
        }
        switch (command.getName()) {
            case "punish" -> punish(actor, args);
            case "securityban" -> securityBan(actor, args);
            case "kick" -> kick(actor, args);
            case "mute" -> mute(actor, args);
            case "unpunish" -> unpunish(actor, args);
            case "history" -> history(actor, args);
            case "argos" -> argos(actor, args);
            default -> {
                return false;
            }
        }
        return true;
    }

    /** {@code /punish <player> <reason>[,<reason>...] [-ip] <justification>} */
    private void punish(Player actor, String[] args) {
        boolean ipBan = args.length > 2 && args[2].equalsIgnoreCase("-ip");
        int justificationStart = ipBan ? 3 : 2;
        if (args.length <= justificationStart) {
            actor.sendMessage(messages.get("command.usage.punish"));
            loadCatalog(actor).thenAccept(entries -> plugin.sync(() -> actor.sendMessage(messages.get(
                    "command.reasons", String.join(", ", entries.stream().map(CatalogEntry::code).toList())))));
            return;
        }
        List<String> reasons = Arrays.stream(args[1].split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        PunishRequest request = new PunishRequest(actor.getUniqueId(), args[0], reasons, ipBan,
                join(args, justificationStart));
        send(actor, Actions.PUNISH, request, PunishResult.class, this::punished);
    }

    /** {@code /securityban <player> <justification>} */
    private void securityBan(Player actor, String[] args) {
        if (args.length < 2) {
            actor.sendMessage(messages.get("command.usage.securityban"));
            return;
        }
        send(actor, Actions.SECURITY_BAN, new SecurityBanRequest(actor.getUniqueId(), args[0], join(args, 1)),
                PunishResult.class, this::punished);
    }

    /** {@code /kick <player> <justification>} */
    private void kick(Player actor, String[] args) {
        if (args.length < 2) {
            actor.sendMessage(messages.get("command.usage.kick"));
            return;
        }
        send(actor, Actions.KICK, new KickRequest(actor.getUniqueId(), args[0], join(args, 1)), PunishResult.class,
                result -> List.of(messages.get("command.kicked", result.punishments().getFirst().playerName())));
    }

    /** {@code /mute <player> <minutes> <justification>}, at most an hour. */
    private void mute(Player actor, String[] args) {
        Integer minutes = args.length >= 3 ? parseInt(args[1]) : null;
        if (minutes == null) {
            actor.sendMessage(messages.get("command.usage.mute"));
            return;
        }
        send(actor, Actions.QUICK_MUTE, new QuickMuteRequest(actor.getUniqueId(), args[0], minutes, join(args, 2)),
                PunishResult.class, this::punished);
    }

    /** {@code /unpunish <id> <reason>} */
    private void unpunish(Player actor, String[] args) {
        Long id = args.length >= 2 ? parseLong(args[0].startsWith("#") ? args[0].substring(1) : args[0]) : null;
        if (id == null) {
            actor.sendMessage(messages.get("command.usage.unpunish"));
            return;
        }
        send(actor, Actions.REVOKE, new RevokeRequest(actor.getUniqueId(), id, join(args, 1)), PunishResult.class,
                result -> result.punishments().stream()
                        .map(p -> messages.get("command.revoked", p.type().name(), String.valueOf(p.id()), p.playerName()))
                        .toList());
    }

    /** {@code /history <player>} */
    private void history(Player actor, String[] args) {
        if (args.length != 1) {
            actor.sendMessage(messages.get("command.usage.history"));
            return;
        }
        send(actor, Actions.HISTORY, new HistoryRequest(actor.getUniqueId(), args[0]), HistoryResult.class,
                this::historyLines);
    }

    /** {@code /argos [status|goto <player>|emergency [on <justification>|off]]} */
    private void argos(Player actor, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("status")) {
            actor.sendMessage(plugin.client().isConnected()
                    ? messages.get("status.connected", plugin.serverName())
                    : messages.get("status.disconnected"));
            return;
        }
        if (args[0].equalsIgnoreCase("goto") && args.length == 2) {
            goTo(actor, args[1]);
            return;
        }
        if (args[0].equalsIgnoreCase("emergency")) {
            emergency(actor, args);
            return;
        }
        actor.sendMessage(messages.get("command.usage.argos"));
    }

    /** Staff allowed to switch the emergency mode turn it on for 24 hours, e.g. while the Console is down. */
    private void emergency(Player actor, String[] args) {
        Boolean enable = null;
        String justification = null;
        if (args.length >= 3 && args[1].equalsIgnoreCase("on")) {
            enable = true;
            justification = join(args, 2);
        } else if (args.length == 2 && args[1].equalsIgnoreCase("off")) {
            enable = false;
        } else if (args.length != 1) {
            actor.sendMessage(messages.get("command.usage.emergency"));
            return;
        }
        send(actor, Actions.EMERGENCY, new EmergencyRequest(actor.getUniqueId(), enable, justification),
                EmergencyResult.class, result -> List.of(result.active()
                        ? messages.get("emergency.active", TimeFormat.dateTime(result.until()), result.enabledBy())
                        : messages.get("emergency.inactive")));
    }

    private void goTo(Player actor, String targetName) {
        Player target = plugin.getServer().getPlayerExact(targetName);
        if (target != null) {
            actor.teleport(target);
            actor.sendMessage(messages.get("goto.teleported", target.getName()));
            return;
        }
        send(actor, Actions.GOTO, new GotoRequest(actor.getUniqueId(), targetName), GotoResult.class,
                result -> List.of(messages.get("goto.sending", targetName, result.server())));
    }

    private List<String> punished(PunishResult result) {
        return result.punishments().stream()
                .map(p -> messages.get("command.punished", p.playerName(), p.type().name(), messages.length(p),
                        messages.reasons(p), String.valueOf(p.id())))
                .toList();
    }

    private List<String> historyLines(HistoryResult history) {
        List<String> lines = new ArrayList<>();
        lines.add(messages.get("history.header", history.playerName()));
        lines.add(messages.get("history.summary", TimeFormat.dateTime(history.firstSeen()),
                TimeFormat.dateTime(history.lastSeen()), TimeFormat.duration(Duration.ofSeconds(history.playtimeSeconds())),
                String.valueOf(history.reportCount())));
        if (history.openCaseId() != null) {
            lines.add(messages.get("history.open-case", String.valueOf(history.openCaseId())));
        }
        if (history.punishments().isEmpty()) {
            lines.add(messages.get("history.empty"));
        }
        for (HistoryEntry entry : history.punishments()) {
            lines.add(messages.get("history.entry", String.valueOf(entry.id()), entry.type().name(),
                    entry.reasons().isEmpty() ? "-" : String.join(", ", entry.reasons()),
                    TimeFormat.dateTime(entry.startsAt()), entry.issuedBy() == null ? "-" : entry.issuedBy(), status(entry)));
            lines.add(messages.get("history.justification", entry.justification()));
        }
        return lines;
    }

    private String status(HistoryEntry entry) {
        if (entry.revokedAt() != null) {
            return messages.get("history.status-revoked", entry.revokedBy() == null ? "-" : entry.revokedBy());
        }
        if (entry.type() == PunishmentType.KICK || entry.type() == PunishmentType.WARN) {
            return messages.get("history.status-none");
        }
        if (entry.endsAt() == null) {
            return messages.get("history.status-permanent");
        }
        return entry.endsAt() > System.currentTimeMillis()
                ? messages.get("history.status-active", TimeFormat.dateTime(entry.endsAt()))
                : messages.get("history.status-expired");
    }

    /** Sends the request and answers the staff member on the main thread, with the result or the error. */
    private <T> void send(Player actor, String action, Object request, Class<T> resultType,
            Function<T, List<String>> describe) {
        plugin.client().request(action, request, resultType).whenComplete((result, error) -> {
            List<String> lines = error == null ? describe.apply(result) : List.of(messages.error(error));
            plugin.sync(() -> lines.forEach(actor::sendMessage));
        });
    }

    private CompletableFuture<List<CatalogEntry>> loadCatalog(Player actor) {
        if (!catalog.isEmpty() && System.currentTimeMillis() - catalogLoadedAt < CATALOG_MAX_AGE_MILLIS) {
            return CompletableFuture.completedFuture(catalog);
        }
        return plugin.client().request(Actions.CATALOG, new CatalogRequest(actor.getUniqueId()), CatalogResult.class)
                .thenApply(result -> {
                    catalog = result.reasons();
                    catalogLoadedAt = System.currentTimeMillis();
                    return catalog;
                })
                .exceptionally(error -> catalog);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player actor) || args.length == 0) {
            return List.of();
        }
        String current = args[args.length - 1];
        String name = command.getName();
        if (args.length == 1 && !name.equals("unpunish") && !name.equals("argos")) {
            return matching(onlineNames(), current);
        }
        if (name.equals("argos")) {
            if (args.length == 1) {
                return matching(Stream.of("status", "goto", "emergency"), current);
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("goto")) {
                return matching(onlineNames(), current);
            }
            return args.length == 2 && args[0].equalsIgnoreCase("emergency")
                    ? matching(Stream.of("on", "off"), current) : List.of();
        }
        if (name.equals("punish") && args.length == 2) {
            // Loaded in the background on first use; suggestions appear on the next keystroke.
            loadCatalog(actor);
            int comma = current.lastIndexOf(',');
            String done = current.substring(0, comma + 1);
            String typed = current.substring(comma + 1);
            return matching(catalog.stream().map(CatalogEntry::code), typed).stream().map(code -> done + code).toList();
        }
        if (name.equals("punish") && args.length == 3) {
            return matching(Stream.of("-ip"), current);
        }
        if (name.equals("mute") && args.length == 2) {
            return matching(Stream.of("5", "10", "30", "60"), current);
        }
        return List.of();
    }

    private Stream<String> onlineNames() {
        return plugin.getServer().getOnlinePlayers().stream().map(Player::getName);
    }

    private static List<String> matching(Stream<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return options.filter(option -> option.toLowerCase(Locale.ROOT).startsWith(lower)).toList();
    }

    private static String join(String[] args, int from) {
        return String.join(" ", Arrays.copyOfRange(args, from, args.length));
    }

    private static Integer parseInt(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Long parseLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
