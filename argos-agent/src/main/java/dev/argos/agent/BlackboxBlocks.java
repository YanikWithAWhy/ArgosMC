package dev.argos.agent;

import com.google.gson.JsonArray;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.plugin.Plugin;

/**
 * The blocks broken, placed, burnt and blown up in the last minute, and the explosions, so a replay can show the
 * terrain change as it did. Main thread only.
 */
final class BlackboxBlocks implements Listener {

    static final int MAX_CHANGES = 40_000;
    private static final int MAX_EXPLOSIONS = 300;
    private static final String AIR = "minecraft:air";

    record Change(long at, String world, int x, int y, int z, String before, String after) {
    }

    record Explosion(long at, String world, double x, double y, double z, float power) {
    }

    private final Plugin plugin;
    private final Deque<Change> changes = new ArrayDeque<>();
    private final Deque<Explosion> explosions = new ArrayDeque<>();
    /** The same block states over and over; one string for each. */
    private final Map<BlockData, String> names = new HashMap<>();

    BlackboxBlocks(Plugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onBreak(BlockBreakEvent event) {
        add(event.getBlock(), event.getBlock().getBlockData(), AIR);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onPlace(BlockPlaceEvent event) {
        if (event instanceof BlockMultiPlaceEvent multi) {
            for (BlockState replaced : multi.getReplacedBlockStates()) {
                Block block = replaced.getBlock();
                add(block, replaced.getBlockData(), name(block.getBlockData()));
            }
            return;
        }
        Block block = event.getBlockPlaced();
        add(block, event.getBlockReplacedState().getBlockData(), name(block.getBlockData()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onBurn(BlockBurnEvent event) {
        add(event.getBlock(), event.getBlock().getBlockData(), AIR);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onEntityExplode(EntityExplodeEvent event) {
        exploded(event.getLocation(), event.getYield(), event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onBlockExplode(BlockExplodeEvent event) {
        exploded(event.getBlock().getLocation().add(0.5, 0.5, 0.5), event.getYield(), event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onBucketEmpty(PlayerBucketEmptyEvent event) {
        later(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onBucketFill(PlayerBucketFillEvent event) {
        later(event.getBlock());
    }

    /** Changes and explosions at or after {@code start} in this world whose position the filter keeps. */
    List<Change> changes(String world, long start, ChunkFilter keep) {
        return changes.stream().filter(change -> change.at() >= start && change.world().equals(world)
                && keep.test(change.x() >> 4, change.z() >> 4)).toList();
    }

    List<Explosion> explosions(String world, long start) {
        return explosions.stream().filter(explosion -> explosion.at() >= start && explosion.world().equals(world))
                .toList();
    }

    static JsonArray json(List<Change> changes, long start) {
        JsonArray result = new JsonArray();
        for (Change change : changes) {
            JsonArray row = new JsonArray();
            row.add(change.at() - start);
            row.add(change.x());
            row.add(change.y());
            row.add(change.z());
            row.add(change.before());
            row.add(change.after());
            result.add(row);
        }
        return result;
    }

    @FunctionalInterface
    interface ChunkFilter {
        boolean test(int chunkX, int chunkZ);
    }

    private void exploded(Location location, float yield, List<Block> blocks) {
        long now = System.currentTimeMillis();
        if (location.getWorld() == null) {
            return;
        }
        explosions.addLast(new Explosion(now, location.getWorld().getName(), location.getX(), location.getY(),
                location.getZ(), yield));
        while (explosions.size() > MAX_EXPLOSIONS || explosions.peekFirst().at() < now - BlackboxBuffer.WINDOW_MILLIS) {
            explosions.removeFirst();
            if (explosions.isEmpty()) {
                break;
            }
        }
        for (Block block : blocks) {
            add(block, block.getBlockData(), AIR);
        }
    }

    /** A bucket changes the block only after the event; look at it on the next tick. */
    private void later(Block block) {
        String before = name(block.getBlockData());
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            String after = name(block.getBlockData());
            if (!after.equals(before)) {
                add(block, before, after);
            }
        });
    }

    private void add(Block block, BlockData before, String after) {
        add(block, name(before), after);
    }

    private void add(Block block, String before, String after) {
        if (before.equals(after)) {
            return;
        }
        long now = System.currentTimeMillis();
        changes.addLast(new Change(now, block.getWorld().getName(), block.getX(), block.getY(), block.getZ(),
                before, after));
        while (changes.size() > MAX_CHANGES || changes.peekFirst().at() < now - BlackboxBuffer.WINDOW_MILLIS) {
            changes.removeFirst();
            if (changes.isEmpty()) {
                break;
            }
        }
    }

    private String name(BlockData data) {
        if (names.size() > 20_000) {
            names.clear();
        }
        return names.computeIfAbsent(data, BlockData::getAsString);
    }
}
