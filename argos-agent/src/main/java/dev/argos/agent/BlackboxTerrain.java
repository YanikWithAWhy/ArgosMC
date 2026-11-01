package dev.argos.agent;

import dev.argos.protocol.replay.TerrainCodec;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Level;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;

/**
 * Takes the terrain along a recorded path for its replay: a corridor of chunks around everywhere the player was,
 * each only from below the ground to above the highest point anyone reached there. Snapshots are taken on the main
 * thread, a few each tick, and turned into columns on the encoder's threads. Chunks the server unloaded since are
 * loaded again (in the background on Paper) but never generated.
 */
final class BlackboxTerrain {

    static final int MAX_CHUNKS = 1_600;
    /** Chunks to each side of the path. */
    static final int CHUNK_RADIUS = 3;
    private static final int SNAPSHOTS_PER_TICK = 8;
    private static final int MAX_LOADING = 16;
    private static final int MAX_ENCODING = 64;
    private static final long TIME_LIMIT_MILLIS = 30_000;
    private static final int BELOW_GROUND = 6;
    private static final int ABOVE_PATH = 4;
    private static final Method GET_CHUNK_AT_ASYNC = asyncChunkLoading();

    private final Plugin plugin;
    private final ExecutorService encoder;

    BlackboxTerrain(Plugin plugin, ExecutorService encoder) {
        this.plugin = plugin;
        this.encoder = encoder;
    }

    /** The chunks along a path and the heights reached in each of them. */
    static final class Corridor {

        private final Map<Long, int[]> heights = new HashMap<>();

        void add(double x, double y, double z) {
            int cx = (int) Math.floor(x) >> 4;
            int cz = (int) Math.floor(z) >> 4;
            int height = (int) Math.floor(y);
            for (int dx = -CHUNK_RADIUS; dx <= CHUNK_RADIUS; dx++) {
                for (int dz = -CHUNK_RADIUS; dz <= CHUNK_RADIUS; dz++) {
                    int[] range = heights.computeIfAbsent(key(cx + dx, cz + dz),
                            ignored -> new int[] {Integer.MAX_VALUE, Integer.MIN_VALUE});
                    range[0] = Math.min(range[0], height);
                    range[1] = Math.max(range[1], height);
                }
            }
        }

        boolean contains(int chunkX, int chunkZ) {
            return heights.containsKey(key(chunkX, chunkZ));
        }

        boolean isEmpty() {
            return heights.isEmpty();
        }

        /** The chunks, those closest to the given point first, at most {@link #MAX_CHUNKS}. */
        List<Long> ordered(double x, double z) {
            int cx = (int) Math.floor(x) >> 4;
            int cz = (int) Math.floor(z) >> 4;
            List<Long> keys = new ArrayList<>(heights.keySet());
            keys.sort((a, b) -> Long.compare(distance(a, cx, cz), distance(b, cx, cz)));
            return keys.subList(0, Math.min(MAX_CHUNKS, keys.size()));
        }

        int[] range(long key) {
            return heights.get(key);
        }

        private static long distance(long key, int cx, int cz) {
            long dx = chunkX(key) - cx;
            long dz = chunkZ(key) - cz;
            return dx * dx + dz * dz;
        }
    }

    /**
     * Gathers the corridor and hands the columns, closest to the point first, to {@code done} on an encoder thread.
     * What is not ready after half a minute is left out.
     */
    void capture(World world, Corridor corridor, double x, double z, Consumer<List<TerrainCodec.Column>> done) {
        new Job(world, corridor, corridor.ordered(x, z), done).runTaskTimer(plugin, 1, 1);
    }

    private final class Job extends BukkitRunnable {

        private final World world;
        private final Corridor corridor;
        private final Deque<Long> waiting;
        private final Consumer<List<TerrainCodec.Column>> done;
        private final List<Future<TerrainCodec.Column>> columns = Collections.synchronizedList(new ArrayList<>());
        private final AtomicInteger encoding = new AtomicInteger();
        private final long deadline = System.currentTimeMillis() + TIME_LIMIT_MILLIS;
        private final int minHeight;
        private final int maxHeight;
        private int loading;
        private boolean finished;

        Job(World world, Corridor corridor, List<Long> chunks, Consumer<List<TerrainCodec.Column>> done) {
            this.world = world;
            this.corridor = corridor;
            this.waiting = new ArrayDeque<>(chunks);
            this.done = done;
            this.minHeight = world.getMinHeight();
            this.maxHeight = world.getMaxHeight();
        }

        @Override
        public void run() {
            if (System.currentTimeMillis() > deadline) {
                finish();
                return;
            }
            int taken = 0;
            boolean loadedOne = false;
            while (!waiting.isEmpty() && taken < SNAPSHOTS_PER_TICK && encoding.get() < MAX_ENCODING) {
                long key = waiting.peekFirst();
                int cx = chunkX(key);
                int cz = chunkZ(key);
                if (world.isChunkLoaded(cx, cz)) {
                    waiting.removeFirst();
                    snapshot(key, world.getChunkAt(cx, cz));
                    taken++;
                } else if (GET_CHUNK_AT_ASYNC != null) {
                    if (loading >= MAX_LOADING) {
                        break;
                    }
                    waiting.removeFirst();
                    loadInBackground(key);
                } else {
                    // Spigot loads on the main thread: one a tick, and only chunks that exist.
                    if (loadedOne) {
                        break;
                    }
                    waiting.removeFirst();
                    if (world.isChunkGenerated(cx, cz) && world.loadChunk(cx, cz, false)) {
                        snapshot(key, world.getChunkAt(cx, cz));
                        world.unloadChunkRequest(cx, cz);
                        taken++;
                    }
                    loadedOne = true;
                }
            }
            if (waiting.isEmpty() && loading == 0) {
                finish();
            }
        }

        @SuppressWarnings("unchecked")
        private void loadInBackground(long key) {
            loading++;
            CompletableFuture<Chunk> future;
            try {
                future = (CompletableFuture<Chunk>) GET_CHUNK_AT_ASYNC.invoke(world, chunkX(key), chunkZ(key), false);
            } catch (ReflectiveOperationException | RuntimeException e) {
                loading--;
                return;
            }
            future.whenComplete((chunk, error) -> {
                Runnable then = () -> {
                    loading--;
                    if (chunk != null && !finished) {
                        snapshot(key, chunk);
                    }
                };
                if (plugin.getServer().isPrimaryThread()) {
                    then.run();
                } else if (plugin.isEnabled()) {
                    plugin.getServer().getScheduler().runTask(plugin, then);
                }
            });
        }

        private void snapshot(long key, Chunk chunk) {
            ChunkSnapshot snapshot = chunk.getChunkSnapshot(true, false, false);
            int[] range = corridor.range(key);
            encoding.incrementAndGet();
            columns.add(encoder.submit(() -> {
                try {
                    return column(snapshot, chunkX(key), chunkZ(key), range[0], range[1], minHeight, maxHeight);
                } finally {
                    encoding.decrementAndGet();
                }
            }));
        }

        private void finish() {
            if (finished) {
                return;
            }
            finished = true;
            cancel();
            List<Future<TerrainCodec.Column>> pending;
            synchronized (columns) {
                pending = new ArrayList<>(columns);
            }
            encoder.execute(() -> {
                List<TerrainCodec.Column> result = new ArrayList<>(pending.size());
                for (Future<TerrainCodec.Column> column : pending) {
                    try {
                        result.add(column.get());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    } catch (ExecutionException e) {
                        plugin.getLogger().log(Level.FINE, "A chunk of a blackbox recording could not be read", e);
                    }
                }
                done.accept(result);
            });
        }
    }

    /** One chunk from below its lowest ground, or the lowest point reached, to above everything. */
    static TerrainCodec.Column column(ChunkSnapshot snapshot, int chunkX, int chunkZ, int pathLow, int pathHigh,
            int minHeight, int maxHeight) {
        int groundLow = Integer.MAX_VALUE;
        int groundHigh = Integer.MIN_VALUE;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int top = snapshot.getHighestBlockYAt(x, z);
                groundLow = Math.min(groundLow, top);
                groundHigh = Math.max(groundHigh, top);
            }
        }
        int low = Math.max(minHeight, Math.min(groundLow, pathLow) - BELOW_GROUND);
        int high = Math.min(maxHeight - 1, Math.max(groundHigh, pathHigh + ABOVE_PATH));
        if (high < low) {
            high = low;
        }
        TerrainCodec.ColumnBuilder builder = new TerrainCodec.ColumnBuilder(chunkX, chunkZ, low, high - low + 1);
        Map<BlockData, Integer> indexes = new HashMap<>();
        List<String> palette = new ArrayList<>();
        for (int y = low; y <= high; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    BlockData data = snapshot.getBlockData(x, y, z);
                    Integer index = indexes.get(data);
                    if (index == null) {
                        index = palette.size();
                        indexes.put(data, index);
                        palette.add(data.getAsString());
                    }
                    builder.next(index);
                }
            }
        }
        return builder.build(palette);
    }

    static long key(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    static int chunkX(long key) {
        return (int) (key >> 32);
    }

    static int chunkZ(long key) {
        return (int) key;
    }

    private static Method asyncChunkLoading() {
        try {
            return World.class.getMethod("getChunkAtAsync", int.class, int.class, boolean.class);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }
}
