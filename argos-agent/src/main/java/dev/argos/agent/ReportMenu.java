package dev.argos.agent;

import dev.argos.common.Messages;
import dev.argos.protocol.rpc.ReportCategories;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/** The chest menu of {@code /report}: one item per category. */
public final class ReportMenu implements InventoryHolder {

    private static final int FIRST_SLOT = 2;
    private static final List<Material> ICONS = List.of(Material.DIAMOND_SWORD, Material.WRITABLE_BOOK,
            Material.REDSTONE, Material.NAME_TAG, Material.PAPER);

    private final String target;
    private final Inventory inventory;

    private ReportMenu(String target, Messages messages, ArgosAgentPlugin plugin) {
        this.target = target;
        this.inventory = plugin.getServer().createInventory(this, 9, messages.get("report.menu-title", target));
        for (int i = 0; i < ReportCategories.ALL.size(); i++) {
            ItemStack icon = new ItemStack(ICONS.get(i));
            ItemMeta meta = icon.getItemMeta();
            if (meta != null) {
                meta.setDisplayName("§f" + messages.get("report.category." + ReportCategories.ALL.get(i)));
                icon.setItemMeta(meta);
            }
            inventory.setItem(FIRST_SLOT + i, icon);
        }
    }

    static void open(ArgosAgentPlugin plugin, Player reporter, String target) {
        reporter.openInventory(new ReportMenu(target, plugin.messages(), plugin).getInventory());
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public static final class Listener implements org.bukkit.event.Listener {

        private final ArgosAgentPlugin plugin;

        Listener(ArgosAgentPlugin plugin) {
            this.plugin = plugin;
        }

        @EventHandler
        public void onClick(InventoryClickEvent event) {
            if (!(event.getInventory().getHolder() instanceof ReportMenu menu)) {
                return;
            }
            event.setCancelled(true);
            int category = event.getRawSlot() - FIRST_SLOT;
            if (category < 0 || category >= ReportCategories.ALL.size() || !(event.getWhoClicked() instanceof Player reporter)) {
                return;
            }
            reporter.closeInventory();
            ReportCommand.submit(plugin, reporter, menu.target, ReportCategories.ALL.get(category));
        }

        @EventHandler
        public void onDrag(InventoryDragEvent event) {
            if (event.getInventory().getHolder() instanceof ReportMenu) {
                event.setCancelled(true);
            }
        }
    }
}
