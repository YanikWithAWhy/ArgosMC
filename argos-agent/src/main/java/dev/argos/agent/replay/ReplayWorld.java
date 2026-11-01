package dev.argos.agent.replay;

import dev.argos.protocol.replay.TerrainCodec;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.data.BlockData;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.bukkit.plugin.Plugin;

/**
 * The world replays play in: empty but for the terrain of the recordings being watched, which its generator lays
 * down when a viewer comes near, so even a long Elytra flight costs the server nothing until someone flies along.
 * Each replay gets an area of its own, far from the others. The world is thrown away when the server starts, so
 * nothing of a replay stays.
 */
final class ReplayWorld {

    static final String NAME = "argos_replay";
    private static final String MARKER = "argos-replay-world.txt";
    /** Chunks between the middles of two replays' areas. */
    private static final int SPACING = 4096;
    private static final int MAX_AREAS = 400;
    private static final Method GAME_RULE_BY_NAME = gameRuleLookup();

    private final Plugin plugin;
    private final Map<Long, Placed> columns = new ConcurrentHashMap<>();
    private final Map<String, BlockData> states = new HashMap<>();
    private World world;
    private int nextArea;
    private boolean usable = true;

    /** A column moved to its place in this world, with the blocks of changes put back as they were before. */
    private record Placed(TerrainCodec.Column column, BlockData[] palette, List<Revert> reverts) {
    }

    private record Revert(int x, int y, int z, BlockData before) {
    }

    /**
     * Where one replay lies in this world: original coordinates plus the offset. A change's blocks are resolved
     * once, here.
     */
    final class Area {

        final int offsetX;
        final int offsetZ;
        final BlockData[] before;
        final BlockData[] after;
        private final List<Long> keys;

        private Area(int offsetX, int offsetZ, BlockData[] before, BlockData[] after, List<Long> keys) {
            this.offsetX = offsetX;
            this.offsetZ = offsetZ;
            this.before = before;
            this.after = after;
            this.keys = keys;
        }

        void release() {
            keys.forEach(columns::remove);
        }
    }

    ReplayWorld(Plugin plugin) {
        this.plugin = plugin;
        Path folder = plugin.getServer().getWorldContainer().toPath().resolve(NAME);
        if (Files.exists(folder)) {
            if (Files.exists(folder.resolve(MARKER))) {
                delete(folder);
            } else {
                usable = false;
                plugin.getLogger().warning("There is a world folder '" + NAME + "' that Argos did not make; "
                        + "replays stay off so it is left alone. Move it away to watch replays in game.");
            }
        }
    }

    boolean usable() {
        return usable;
    }

    /** Main thread. */
    World world() {
        if (world == null) {
            world = new WorldCreator(NAME).generator(new Generator()).environment(World.Environment.NORMAL)
                    .generateStructures(false).createWorld();
            if (world == null) {
                throw new IllegalStateException("The replay world could not be made");
            }
            try {
                Files.writeString(world.getWorldFolder().toPath().resolve(MARKER),
                        "Made by Argos for replays. Deleted whenever the server starts.\n");
            } catch (IOException e) {
                plugin.getLogger().warning("Could not mark the replay world: " + e.getMessage());
            }
            world.setAutoSave(false);
            world.setDifficulty(Difficulty.PEACEFUL);
            world.setSpawnFlags(false, false);
            world.setStorm(false);
            world.setThundering(false);
            world.setTime(6_000);
            rule(world, false, "advance_time", "doDaylightCycle");
            rule(world, false, "advance_weather", "doWeatherCycle");
            rule(world, false, "spawn_mobs", "doMobSpawning");
            rule(world, 0, "random_tick_speed", "randomTickSpeed");
            rule(world, false, "show_advancement_messages", "announceAdvancements");
            rule(world, false, "spawn_phantoms", "doInsomnia");
            rule(world, false, "spawn_patrols", "doPatrolSpawning");
            rule(world, false, "spawn_wandering_traders", "doTraderSpawning");
            rule(world, false, "doFireTick");
            rule(world, false, "block_drops", "doTileDrops");
        }
        return world;
    }

    boolean isReplayWorld(World other) {
        return world != null && world.equals(other);
    }

    /** Main thread: places the recording's terrain in an area of its own. */
    Area claim(ReplayData data) {
        if (nextArea >= MAX_AREAS) {
            throw new IllegalStateException("The replay world is full; restart the server to clear it");
        }
        int area = nextArea++;
        ReplayData.Track subject = data.subjectTrack();
        int centerX = (int) Math.floor(subject.x[0]) >> 4;
        int centerZ = (int) Math.floor(subject.z[0]) >> 4;
        int offsetChunkX = (area + 1) * SPACING - centerX;
        int offsetChunkZ = -centerZ;

        BlockData[] before = new BlockData[data.changes.size()];
        BlockData[] after = new BlockData[data.changes.size()];
        Map<Long, List<Revert>> reverts = new HashMap<>();
        for (int i = data.changes.size() - 1; i >= 0; i--) {
            ReplayData.Change change = data.changes.get(i);
            before[i] = state(change.before());
            after[i] = state(change.after());
            long key = key((change.x() >> 4) + offsetChunkX, (change.z() >> 4) + offsetChunkZ);
            reverts.computeIfAbsent(key, ignored -> new ArrayList<>())
                    .add(new Revert(change.x() & 15, change.y(), change.z() & 15, before[i]));
        }
        List<Long> keys = new ArrayList<>();
        for (TerrainCodec.Column column : data.terrain) {
            BlockData[] palette = new BlockData[column.palette().size()];
            for (int i = 0; i < palette.length; i++) {
                palette[i] = state(column.palette().get(i));
            }
            long key = key(column.chunkX() + offsetChunkX, column.chunkZ() + offsetChunkZ);
            columns.put(key, new Placed(column, palette, reverts.getOrDefault(key, List.of())));
            keys.add(key);
        }
        return new Area(offsetChunkX * 16, offsetChunkZ * 16, before, after, keys);
    }

    /** {@code null} for air, and for states this server does not know. */
    private BlockData state(String name) {
        if (states.size() > 50_000) {
            states.clear();
        }
        return states.computeIfAbsent(name, ignored -> {
            try {
                BlockData data = Bukkit.createBlockData(name);
                return data.getMaterial().isAir() ? null : data;
            } catch (IllegalArgumentException e) {
                return null;
            }
        });
    }

    /** Lays down the terrain of the replays; everything else stays empty. Runs on the server's worker threads. */
    private final class Generator extends ChunkGenerator {

        @Override
        public void generateNoise(WorldInfo info, Random random, int chunkX, int chunkZ, ChunkData data) {
            Placed placed = columns.get(key(chunkX, chunkZ));
            if (placed == null) {
                return;
            }
            int min = data.getMinHeight();
            int max = data.getMaxHeight();
            placed.column().forEach((x, y, z, index) -> {
                BlockData block = placed.palette()[index];
                if (block != null && y >= min && y < max) {
                    data.setBlock(x, y, z, block);
                }
            });
            // The terrain was taken at the end of the minute; the replay starts at its beginning.
            for (Revert revert : placed.reverts()) {
                if (revert.y() >= min && revert.y() < max) {
                    if (revert.before() == null) {
                        data.setBlock(revert.x(), revert.y(), revert.z(), org.bukkit.Material.AIR);
                    } else {
                        data.setBlock(revert.x(), revert.y(), revert.z(), revert.before());
                    }
                }
            }
        }

        @Override
        public boolean shouldGenerateNoise() {
            return false;
        }

        @Override
        public boolean shouldGenerateSurface() {
            return false;
        }

        @Override
        public boolean shouldGenerateCaves() {
            return false;
        }

        @Override
        public boolean shouldGenerateDecorations() {
            return false;
        }

        @Override
        public boolean shouldGenerateMobs() {
            return false;
        }

        @Override
        public boolean shouldGenerateStructures() {
            return false;
        }

        @Override
        public Location getFixedSpawnLocation(World spawnWorld, Random random) {
            return new Location(spawnWorld, 0.5, 100, 0.5);
        }
    }

    static long key(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    /**
     * Sets a game rule by any of its names, old ({@code doDaylightCycle}) or new ({@code advance_time}). Through
     * reflection: the Agent is built against Spigot, where {@code GameRule} is a class, while newer Paper made it an
     * interface, so a direct call fails to link there.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void rule(World world, Object value, String... names) {
        if (GAME_RULE_BY_NAME == null) {
            return;
        }
        for (String name : names) {
            for (String candidate : new String[] {name, "minecraft:" + name}) {
                try {
                    Object rule = GAME_RULE_BY_NAME.invoke(null, candidate);
                    if (rule instanceof GameRule gameRule) {
                        world.setGameRule(gameRule, value);
                        return;
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                    // Not this name here; the next one may be.
                }
            }
        }
    }

    private static Method gameRuleLookup() {
        try {
            return GameRule.class.getMethod("getByName", String.class);
        } catch (NoSuchMethodException | LinkageError e) {
            return null;
        }
    }

    private void delete(Path folder) {
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(file);
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Could not clear the old replay world: " + e.getMessage());
        }
    }
}
