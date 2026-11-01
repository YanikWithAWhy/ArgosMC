package dev.argos.agent.replay;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * What a viewer had before a replay: where they stood, their inventory and game mode. It is written to disk before
 * anything is touched and stays there until it is given back, so leaving the server, a crash or a restart in the
 * middle of a replay loses nothing.
 */
final class ViewerState {

    private final Path folder;

    ViewerState(Path folder) {
        this.folder = folder;
    }

    boolean has(UUID viewer) {
        return Files.exists(file(viewer));
    }

    /** @throws IOException if it could not be written; then nothing about the viewer may change */
    void save(Player viewer, boolean nightVisionAdded) throws IOException {
        Location location = viewer.getLocation();
        YamlConfiguration state = new YamlConfiguration();
        state.set("world", location.getWorld() == null ? null : location.getWorld().getName());
        state.set("x", location.getX());
        state.set("y", location.getY());
        state.set("z", location.getZ());
        state.set("yaw", (double) location.getYaw());
        state.set("pitch", (double) location.getPitch());
        state.set("game-mode", viewer.getGameMode().name());
        state.set("allow-flight", viewer.getAllowFlight());
        state.set("flying", viewer.isFlying());
        state.set("invulnerable", viewer.isInvulnerable());
        state.set("night-vision-added", nightVisionAdded);
        state.set("inventory", Arrays.asList(viewer.getInventory().getContents()));
        state.set("items-back", false);
        Files.createDirectories(folder);
        Path temporary = folder.resolve(viewer.getUniqueId() + ".tmp");
        Files.writeString(temporary, state.saveToString());
        Files.move(temporary, file(viewer.getUniqueId()), StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE);
    }

    /** Gives back inventory, game mode and flight; the place follows with {@link #returnToPlace}. */
    void giveBack(Player viewer) {
        YamlConfiguration state = load(viewer.getUniqueId());
        if (state == null || state.getBoolean("items-back")) {
            return;
        }
        List<?> inventory = state.getList("inventory");
        ItemStack[] contents = new ItemStack[viewer.getInventory().getContents().length];
        if (inventory != null) {
            for (int i = 0; i < contents.length && i < inventory.size(); i++) {
                contents[i] = inventory.get(i) instanceof ItemStack item ? item : null;
            }
        }
        viewer.getInventory().setContents(contents);
        viewer.updateInventory();
        try {
            viewer.setGameMode(GameMode.valueOf(state.getString("game-mode", "SURVIVAL")));
        } catch (IllegalArgumentException e) {
            viewer.setGameMode(GameMode.SURVIVAL);
        }
        viewer.setAllowFlight(state.getBoolean("allow-flight"));
        viewer.setFlying(viewer.getAllowFlight() && state.getBoolean("flying"));
        viewer.setInvulnerable(state.getBoolean("invulnerable"));
        if (state.getBoolean("night-vision-added")) {
            viewer.removePotionEffect(PotionEffectType.NIGHT_VISION);
        }
        viewer.setFallDistance(0);
        state.set("items-back", true);
        try {
            Files.writeString(file(viewer.getUniqueId()), state.saveToString());
        } catch (IOException e) {
            // Better to lose the way back than to hand out the inventory a second time on the next join.
            forget(viewer.getUniqueId());
        }
    }

    /** Takes the viewer back where they stood, and forgets the rest. */
    void returnToPlace(Player viewer) {
        YamlConfiguration state = load(viewer.getUniqueId());
        if (state == null) {
            return;
        }
        World world = state.getString("world") == null ? null : viewer.getServer().getWorld(state.getString("world"));
        if (world == null) {
            world = viewer.getServer().getWorlds().getFirst();
            viewer.teleport(world.getSpawnLocation());
        } else {
            viewer.teleport(new Location(world, state.getDouble("x"), state.getDouble("y"), state.getDouble("z"),
                    (float) state.getDouble("yaw"), (float) state.getDouble("pitch")));
        }
        forget(viewer.getUniqueId());
    }

    void forget(UUID viewer) {
        try {
            Files.deleteIfExists(file(viewer));
        } catch (IOException e) {
            // Deleted on the next return.
        }
    }

    static PotionEffect nightVision() {
        return new PotionEffect(PotionEffectType.NIGHT_VISION, PotionEffect.INFINITE_DURATION, 0, false, false, false);
    }

    private YamlConfiguration load(UUID viewer) {
        Path file = file(viewer);
        if (!Files.exists(file)) {
            return null;
        }
        YamlConfiguration state = new YamlConfiguration();
        try {
            state.loadFromString(Files.readString(file));
            return state;
        } catch (IOException | InvalidConfigurationException e) {
            return null;
        }
    }

    private Path file(UUID viewer) {
        return folder.resolve(viewer + ".yml");
    }
}
