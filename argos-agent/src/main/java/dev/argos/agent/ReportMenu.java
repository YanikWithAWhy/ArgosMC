package dev.argos.agent;

import dev.argos.common.Messages;
import dev.argos.protocol.rpc.ReportCategories;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MenuType;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.view.AnvilView;

/**
 * The book of {@code /report}: the first page lists the categories, the second shows the chosen one with an optional
 * description and the button to send. A book cannot take text, so the description is typed into an anvil.
 *
 * <p>The buttons of the book run {@code /report #<action>}; player names never start with {@code #}.
 */
final class ReportMenu {

    static final String ACTION_PREFIX = "#";
    private static final int ANVIL_INPUT_SLOT = 0;
    private static final int ANVIL_RESULT_SLOT = 2;

    /** The report each player is putting together, until it is sent or cancelled. */
    private static final Map<UUID, Draft> DRAFTS = new ConcurrentHashMap<>();

    private ReportMenu() {
    }

    private static final class Draft {
        final String target;
        String category;
        String description;
        /** The anvil while the player types the description, otherwise {@code null}. */
        InventoryView anvil;

        Draft(String target) {
            this.target = target;
        }
    }

    static void open(ArgosAgentPlugin plugin, Player reporter, String target) {
        DRAFTS.put(reporter.getUniqueId(), new Draft(target));
        reporter.openBook(categoryBook(plugin.messages(), target));
    }

    /** A click on a button of the book; {@code action} is the argument after {@code #}. */
    static void click(ArgosAgentPlugin plugin, Player reporter, String action, String argument) {
        Draft draft = DRAFTS.get(reporter.getUniqueId());
        if (draft == null) {
            return;
        }
        Messages messages = plugin.messages();
        switch (action) {
            case "pick" -> {
                if (ReportCategories.ALL.contains(argument)) {
                    draft.category = argument;
                    reporter.openBook(confirmBook(messages, draft));
                }
            }
            case "change" -> reporter.openBook(categoryBook(messages, draft.target));
            case "describe" -> {
                if (draft.category != null) {
                    openAnvil(messages, reporter, draft);
                }
            }
            case "send" -> {
                if (draft.category != null) {
                    DRAFTS.remove(reporter.getUniqueId());
                    ReportCommand.submit(plugin, reporter, draft.target, draft.category, draft.description);
                }
            }
            case "cancel" -> {
                DRAFTS.remove(reporter.getUniqueId());
                reporter.sendMessage(messages.get("report.cancelled"));
            }
            default -> {
            }
        }
    }

    private static ItemStack categoryBook(Messages messages, String target) {
        List<BaseComponent> page = new ArrayList<>();
        line(page, messages.get("report.book.header", target));
        line(page, messages.get("report.book.question", target));
        line(page, "");
        for (String category : ReportCategories.ALL) {
            BaseComponent button = button(messages.get("report.book.category", categoryName(messages, category)),
                    "pick " + category,
                    messages.get("report.category." + category + ".lore") + "\n\n" + messages.get("report.choose"));
            page.add(button);
            line(page, "");
        }
        line(page, "");
        page.add(button(messages.get("report.book.cancel"), "cancel", messages.get("report.book.cancel-hover")));
        return book(page);
    }

    private static ItemStack confirmBook(Messages messages, Draft draft) {
        List<BaseComponent> page = new ArrayList<>();
        line(page, messages.get("report.book.header", draft.target));
        line(page, "");
        line(page, messages.get("report.book.reason"));
        page.add(TextComponent.fromLegacy(messages.get("report.book.chosen", categoryName(messages, draft.category)) + " "));
        page.add(button(messages.get("report.book.change"), "change", messages.get("report.book.change-hover")));
        line(page, "");
        line(page, "");
        line(page, messages.get("report.book.description"));
        if (draft.description == null) {
            line(page, messages.get("report.book.no-description"));
            page.add(button(messages.get("report.book.add"), "describe", messages.get("report.book.describe-hover")));
        } else {
            // The player's own words: shown as plain text, never parsed for colour codes.
            TextComponent text = new TextComponent("\"" + draft.description + "\"");
            text.setColor(ChatColor.DARK_GRAY);
            text.setItalic(true);
            page.add(text);
            line(page, "");
            page.add(button(messages.get("report.book.edit"), "describe", messages.get("report.book.describe-hover")));
        }
        line(page, "");
        line(page, "");
        page.add(button(messages.get("report.book.send"), "send",
                messages.get("report.send-lore", draft.target, categoryName(messages, draft.category))));
        line(page, "");
        page.add(button(messages.get("report.book.cancel"), "cancel", messages.get("report.book.cancel-hover")));
        return book(page);
    }

    private static void openAnvil(Messages messages, Player reporter, Draft draft) {
        AnvilView anvil = MenuType.ANVIL.create(reporter, messages.get("report.describe-title"));
        // The text field starts with the name of this item: the description so far, or nothing.
        anvil.getTopInventory().setItem(ANVIL_INPUT_SLOT,
                item(Material.PAPER, draft.description == null ? "" : draft.description, List.of()));
        draft.anvil = anvil;
        reporter.openInventory(anvil);
    }

    private static String categoryName(Messages messages, String category) {
        return messages.get("report.category." + category);
    }

    private static void line(List<BaseComponent> page, String legacyText) {
        page.add(TextComponent.fromLegacy(legacyText + "\n"));
    }

    private static BaseComponent button(String legacyText, String action, String hover) {
        BaseComponent button = TextComponent.fromLegacy(legacyText);
        button.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/report " + ACTION_PREFIX + action));
        button.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(hover)));
        return button;
    }

    private static ItemStack book(List<BaseComponent> page) {
        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        if (book.getItemMeta() instanceof BookMeta meta) {
            meta.setTitle("Report");
            meta.setAuthor("Argos");
            meta.spigot().addPage(page.toArray(BaseComponent[]::new));
            book.setItemMeta(meta);
        }
        return book;
    }

    private static ItemStack item(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            meta.setLore(lore.isEmpty() ? null : lore);
            item.setItemMeta(meta);
        }
        return item;
    }

    public static final class Listener implements org.bukkit.event.Listener {

        private final ArgosAgentPlugin plugin;

        Listener(ArgosAgentPlugin plugin) {
            this.plugin = plugin;
        }

        /** The draft whose anvil this is, if it is one of ours. */
        private static Draft draftOf(InventoryView view) {
            Draft draft = DRAFTS.get(view.getPlayer().getUniqueId());
            return draft != null && draft.anvil == view ? draft : null;
        }

        @EventHandler
        public void onPrepare(PrepareAnvilEvent event) {
            if (draftOf(event.getView()) == null) {
                return;
            }
            event.getView().setRepairCost(0);
            Messages messages = plugin.messages();
            event.setResult(item(Material.PAPER, messages.get("report.describe-save"),
                    List.of(messages.get("report.describe-save-lore"))));
        }

        @EventHandler
        public void onClick(InventoryClickEvent event) {
            Draft draft = draftOf(event.getView());
            if (draft == null) {
                return;
            }
            event.setCancelled(true);
            if (event.getRawSlot() == ANVIL_RESULT_SLOT && event.getView() instanceof AnvilView anvil) {
                draft.description = clean(anvil.getRenameText());
                event.getWhoClicked().closeInventory();
            }
        }

        @EventHandler
        public void onDrag(InventoryDragEvent event) {
            if (draftOf(event.getView()) != null) {
                event.setCancelled(true);
            }
        }

        /** Saved or not, closing the anvil leads back to the book. */
        @EventHandler
        public void onClose(InventoryCloseEvent event) {
            Draft draft = draftOf(event.getView());
            if (draft == null) {
                return;
            }
            // Empty it first, or the anvil hands the paper to the player.
            event.getView().getTopInventory().clear();
            draft.anvil = null;
            if (event.getPlayer() instanceof Player reporter) {
                plugin.sync(() -> {
                    if (reporter.isOnline() && DRAFTS.get(reporter.getUniqueId()) == draft) {
                        reporter.openBook(confirmBook(plugin.messages(), draft));
                    }
                });
            }
        }

        @EventHandler
        public void onQuit(PlayerQuitEvent event) {
            DRAFTS.remove(event.getPlayer().getUniqueId());
        }

        /** @return {@code null} for an empty description */
        private static String clean(String text) {
            if (text == null) {
                return null;
            }
            String cleaned = text.replace("§", "").strip();
            return cleaned.isEmpty() ? null : cleaned;
        }
    }
}
