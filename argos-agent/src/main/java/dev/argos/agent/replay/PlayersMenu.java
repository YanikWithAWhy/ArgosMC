package dev.argos.agent.replay;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/** The players of a replay as heads, the recorded one first: left-click goes to them, right-click looks with them. */
final class PlayersMenu implements InventoryHolder {

    private final ReplaySession session;
    private final Inventory inventory;
    private final List<Integer> actors = new ArrayList<>();

    PlayersMenu(ReplaySession session, String title, int count) {
        this.session = session;
        this.inventory = Bukkit.createInventory(this, Math.clamp((count + 8) / 9 * 9, 9, 54), title);
    }

    void add(int actor, ItemStack head) {
        if (actors.size() < inventory.getSize()) {
            inventory.setItem(actors.size(), head);
            actors.add(actor);
        }
    }

    ReplaySession session() {
        return session;
    }

    /** The actor behind a slot, or -1. */
    int actor(int slot) {
        return slot >= 0 && slot < actors.size() ? actors.get(slot) : -1;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
