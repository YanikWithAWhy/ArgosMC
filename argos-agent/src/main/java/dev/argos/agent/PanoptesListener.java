package dev.argos.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.agent.panoptes.RuleEngine;
import dev.argos.common.Events;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.rpc.PanoptesRules;
import dev.argos.protocol.rpc.PanoptesRules.Action;
import dev.argos.protocol.rpc.Payloads;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import dev.argos.protocol.rpc.PunishmentInfo;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerEditBookEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.meta.BookMeta;

/**
 * Runs Panoptes' rules on this server: on chat, private messages, other commands, signs and books before anyone
 * sees them, and when a player joins, is flagged or reported, kills or dies, changes game mode, is teleported, or gets
 * or loses a punishment. Carries out what the rules decided here, and reports every rule that did something to the
 * Core, which notifies staff, opens cases, punishes, kicks and mutes.
 */
final class PanoptesListener implements Listener {

    /** Kept short in the evidence; the Console shows it, nobody needs more. */
    private static final int MAX_TEXT = 256;
    /** How long a join waits for what the Core knows about the player, at most. */
    private static final long JOIN_WAIT_TICKS = 100;
    private static final Pattern COLOR_CODE = Pattern.compile("&([0-9a-fk-orA-FK-OR])");
    /** Teleports someone did on purpose, or that took a player to another world; not those of pearls or beds. */
    private static final Set<TeleportCause> TELEPORTS = Set.of(TeleportCause.COMMAND, TeleportCause.PLUGIN,
            TeleportCause.SPECTATE, TeleportCause.NETHER_PORTAL, TeleportCause.END_PORTAL, TeleportCause.END_GATEWAY);

    private final ArgosAgentPlugin plugin;
    private final RuleEngine rules;
    /** Players who joined and wait for the Core's facts before the join rules run. */
    private final Set<UUID> joining = ConcurrentHashMap.newKeySet();

    PanoptesListener(ArgosAgentPlugin plugin, RuleEngine rules) {
        this.plugin = plugin;
        this.rules = rules;
    }

    // After mutes: a muted player's message is gone already and needs no rule.
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        if (slowed(player)) {
            event.setCancelled(true);
            return;
        }
        RuleEngine.Outcome outcome = run(player, PanoptesRules.CHAT, event.getMessage(), null);
        if (PanoptesRules.SHADOW.equals(outcome.textAction())) {
            // Only the writer sees it, formatted as usual, so nothing gives the block away.
            event.getRecipients().clear();
            event.getRecipients().add(player);
        } else if (outcome.stopped()) {
            event.setCancelled(true);
        } else if (PanoptesRules.CENSOR.equals(outcome.textAction())) {
            event.setMessage(rules.censor(outcome.decidedBy().rule(), event.getMessage()));
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        String line = event.getMessage();
        String label = ChatListener.label(line);
        boolean message = plugin.config().mutedCommands().contains(label);
        int space = line.indexOf(' ');
        if (message) {
            if (space < 0) {
                return;
            }
            if (slowed(event.getPlayer())) {
                event.setCancelled(true);
                return;
            }
            RuleEngine.Outcome outcome = run(event.getPlayer(), PanoptesRules.PRIVATE, line.substring(space + 1), label);
            if (outcome.stopped()) {
                event.setCancelled(true);
            } else if (PanoptesRules.CENSOR.equals(outcome.textAction())) {
                event.setMessage(line.substring(0, space + 1)
                        + rules.censor(outcome.decidedBy().rule(), line.substring(space + 1)));
            }
            return;
        }
        if (!rules.watches(PanoptesRules.COMMAND)) {
            return;
        }
        String text = line.startsWith("/") ? line.substring(1) : line;
        RuleEngine.Outcome outcome = run(event.getPlayer(), PanoptesRules.COMMAND, text, label);
        if (outcome.stopped()) {
            event.setCancelled(true);
        } else if (PanoptesRules.CENSOR.equals(outcome.textAction())) {
            event.setMessage("/" + rules.censor(outcome.decidedBy().rule(), text));
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSign(SignChangeEvent event) {
        String text = java.util.Arrays.stream(event.getLines()).filter(Objects::nonNull)
                .collect(Collectors.joining(" "));
        RuleEngine.Outcome outcome = run(event.getPlayer(), PanoptesRules.SIGN, text, null);
        if (outcome.stopped()) {
            event.setCancelled(true);
        } else if (PanoptesRules.CENSOR.equals(outcome.textAction())) {
            for (int line = 0; line < event.getLines().length; line++) {
                if (event.getLine(line) != null) {
                    event.setLine(line, rules.censor(outcome.decidedBy().rule(), event.getLine(line)));
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBook(PlayerEditBookEvent event) {
        BookMeta book = event.getNewBookMeta();
        String text = (book.hasTitle() ? book.getTitle() + " " : "") + String.join(" ", book.getPages());
        RuleEngine.Outcome outcome = run(event.getPlayer(), PanoptesRules.BOOK, text, null);
        if (outcome.stopped()) {
            event.setCancelled(true);
        } else if (PanoptesRules.CENSOR.equals(outcome.textAction())) {
            PanoptesRules.Rule rule = outcome.decidedBy().rule();
            List<String> pages = new ArrayList<>();
            book.getPages().forEach(page -> pages.add(rules.censor(rule, page)));
            book.setPages(pages);
            if (book.hasTitle()) {
                book.setTitle(rules.censor(rule, book.getTitle()));
            }
            event.setNewBookMeta(book);
        }
    }

    /** The join rules run once the Core told what it knows about the player, or after a few seconds without. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!rules.watches(PanoptesRules.JOIN)) {
            return;
        }
        joining.add(player.getUniqueId());
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> joined(player.getUniqueId()), JOIN_WAIT_TICKS);
    }

    /** The Core told what it knows about the player; called on the server's thread. */
    void known(UUID playerId) {
        joined(playerId);
    }

    private void joined(UUID playerId) {
        Player player = plugin.getServer().getPlayer(playerId);
        if (joining.remove(playerId) && player != null) {
            run(player, PanoptesRules.JOIN, null, null);
        }
    }

    /** A kill for the killer, with the victim as detail, and a death for the victim, with killer or cause. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        if (killer != null && !killer.equals(victim) && rules.watches(PanoptesRules.KILL)) {
            run(killer, PanoptesRules.KILL, null, victim.getName());
        }
        if (rules.watches(PanoptesRules.DEATH)) {
            EntityDamageEvent damage = victim.getLastDamageCause();
            String cause = killer != null ? killer.getName()
                    : damage == null ? "unknown" : damage.getCause().name().toLowerCase(Locale.ROOT);
            run(victim, PanoptesRules.DEATH, null, cause);
        }
    }

    /** Runs once the new game mode is set, so the game mode condition sees it. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameMode(PlayerGameModeChangeEvent event) {
        if (!rules.watches(PanoptesRules.GAMEMODE)) {
            return;
        }
        UUID playerId = event.getPlayer().getUniqueId();
        String mode = event.getNewGameMode().name().toLowerCase(Locale.ROOT);
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            Player player = plugin.getServer().getPlayer(playerId);
            if (player != null) {
                run(player, PanoptesRules.GAMEMODE, null, mode);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (TELEPORTS.contains(event.getCause()) && rules.watches(PanoptesRules.TELEPORT)) {
            run(event.getPlayer(), PanoptesRules.TELEPORT, null, event.getCause().name().toLowerCase(Locale.ROOT));
        }
    }

    /** The player got a punishment, if they are here; called on the server's thread. */
    void punished(PunishmentInfo punishment) {
        onPlayer(punishment, PanoptesRules.PUNISHED);
    }

    /** A ban or mute of the player was taken back, if they are here; called on the server's thread. */
    void lifted(PunishmentInfo punishment) {
        onPlayer(punishment, PanoptesRules.LIFTED);
    }

    private void onPlayer(PunishmentInfo punishment, String trigger) {
        Player player = plugin.getServer().getPlayer(punishment.playerId());
        if (player != null && rules.watches(trigger)) {
            run(player, trigger, null, punishment.type().name().toLowerCase(Locale.ROOT));
        }
    }

    /** A check flagged the player, the first time in a while. */
    void flagged(UUID playerId, String check) {
        Player player = plugin.getServer().getPlayer(playerId);
        if (player != null && rules.watches(PanoptesRules.FLAG)) {
            run(player, PanoptesRules.FLAG, null, check);
        }
    }

    /** Something in the Core happened to a player who may be here; called on the server's thread. */
    void triggered(UUID playerId, String trigger, String detail) {
        Player player = plugin.getServer().getPlayer(playerId);
        if (player != null && rules.watches(trigger)) {
            run(player, trigger, null, detail);
        }
    }

    private boolean slowed(Player player) {
        long wait = rules.waitSeconds(player.getUniqueId(), System.currentTimeMillis());
        if (wait > 0) {
            player.sendMessage(plugin.messages().get("panoptes.slowed", String.valueOf(wait)));
            return true;
        }
        return false;
    }

    /** Runs the rules of the trigger, reports what they did and carries out what is done on this server. */
    private RuleEngine.Outcome run(Player player, String trigger, String text, String detail) {
        RuleEngine.Outcome outcome = rules.run(new RuleEngine.Context(trigger, player.getUniqueId(), text, detail,
                player.getWorld().getName(), player.getGameMode().name().toLowerCase(Locale.ROOT),
                player::hasPermission, System.currentTimeMillis(),
                plugin.roster().memberOf(player.getUniqueId()).isPresent()));
        for (RuleEngine.Fired fired : outcome.fired()) {
            report(player, trigger, text, detail, fired);
        }
        if (outcome.decidedBy() != null) {
            Action decided = outcome.decidedBy().actions().stream()
                    .filter(action -> action.type().equals(outcome.textAction())).findFirst().orElseThrow();
            switch (outcome.textAction()) {
                case PanoptesRules.WARN -> player.sendMessage(custom(decided, player, outcome.decidedBy())
                        .orElseGet(() -> plugin.messages().get("panoptes.warned", reason(outcome.decidedBy()))));
                case PanoptesRules.BLOCK -> player.sendMessage(custom(decided, player, outcome.decidedBy())
                        .orElseGet(() -> plugin.messages().get("panoptes.blocked", reason(outcome.decidedBy()))));
                default -> {
                }
            }
        }
        for (RuleEngine.Fired fired : outcome.fired()) {
            if (fired.rule().testMode()) {
                continue;
            }
            for (Action action : fired.actions()) {
                switch (action.type()) {
                    case PanoptesRules.MESSAGE -> custom(action, player, fired).ifPresent(player::sendMessage);
                    case PanoptesRules.SLOW -> rules.slow(player.getUniqueId(),
                            action.seconds() == null ? 5 : action.seconds(),
                            action.minutes() == null ? 5 : action.minutes(), System.currentTimeMillis());
                    case PanoptesRules.COMMAND_ACTION -> command(action, player, fired);
                    case PanoptesRules.RECORD -> {
                        Blackbox blackbox = plugin.blackbox();
                        if (blackbox != null) {
                            blackbox.requested(player.getUniqueId(), fired.rule().name());
                        }
                    }
                    default -> {
                    }
                }
            }
        }
        return outcome;
    }

    private void command(Action action, Player player, RuleEngine.Fired fired) {
        if (action.text() == null || action.text().isBlank()) {
            return;
        }
        String line = fill(action.text().strip(), player, fired);
        String command = line.startsWith("/") ? line.substring(1) : line;
        plugin.sync(() -> plugin.getServer().dispatchCommand(plugin.getServer().getConsoleSender(), command));
    }

    /** The action's own text for the player, with colour codes and placeholders; empty if it has none. */
    private java.util.Optional<String> custom(Action action, Player player, RuleEngine.Fired fired) {
        if (action.text() == null || action.text().isBlank()) {
            return java.util.Optional.empty();
        }
        String text = COLOR_CODE.matcher(fill(action.text().strip(), player, fired)).replaceAll("§$1");
        return java.util.Optional.of(plugin.messages().get("panoptes.custom", text));
    }

    private String fill(String text, Player player, RuleEngine.Fired fired) {
        return text.replace("%player%", player.getName())
                .replace("%uuid%", player.getUniqueId().toString())
                .replace("%server%", String.valueOf(plugin.serverName()))
                .replace("%rule%", fired.rule().name());
    }

    private String reason(RuleEngine.Fired fired) {
        String kind = "contains".equals(fired.reason()) ? "words" : fired.reason();
        String key = "panoptes.reason." + kind;
        return kind != null && plugin.messages().has(key) ? plugin.messages().get(key)
                : plugin.messages().get("panoptes.reason.rule", fired.rule().name());
    }

    private void report(Player player, String trigger, String text, String detail, RuleEngine.Fired fired) {
        PanoptesRules.Rule rule = fired.rule();
        JsonObject data = new JsonObject();
        data.addProperty("rule", rule.id());
        data.addProperty("ruleName", rule.name());
        data.addProperty("trigger", trigger);
        if (text != null) {
            data.addProperty("text", text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text);
        }
        if (detail != null) {
            data.addProperty("detail", detail);
        }
        JsonArray actions = new JsonArray();
        fired.actions().forEach(action -> actions.add(Payloads.toJson(action)));
        data.add("actions", actions);
        data.addProperty("counted", fired.counted());
        data.addProperty("reset", fired.reset());
        data.addProperty("testMode", rule.testMode());
        plugin.client().send(Events.player(EventTypes.PANOPTES, player.getUniqueId(), player.getName(), data));
    }
}
