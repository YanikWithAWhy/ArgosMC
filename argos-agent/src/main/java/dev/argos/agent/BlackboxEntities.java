package dev.argos.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;

/**
 * The last minute of the mobs, projectiles, vehicles and items near players, for blackbox replays: where they were ten
 * times a second. A mob that stands still costs one point every two seconds. Main thread only, apart from what
 * {@link #near} hands out.
 */
final class BlackboxEntities {

    /** Every second tick: ten samples a second. */
    static final long TICKS = 2;
    static final int MAX_TRACKED = 3_000;
    /** Chunks around each player whose entities are kept. */
    private static final int CHUNK_RADIUS = 3;
    private static final long STILL_KEYFRAME_MILLIS = 2_000;

    private final Map<UUID, Track> tracks = new HashMap<>();
    private long sweep;

    /** Looks at every entity near a player. */
    void sweep(Collection<? extends Player> players, long now) {
        sweep++;
        Map<World, Set<Long>> chunks = new HashMap<>();
        for (Player player : players) {
            Location location = player.getLocation();
            Set<Long> around = chunks.computeIfAbsent(player.getWorld(), ignored -> new HashSet<>());
            int cx = location.getBlockX() >> 4;
            int cz = location.getBlockZ() >> 4;
            for (int dx = -CHUNK_RADIUS; dx <= CHUNK_RADIUS; dx++) {
                for (int dz = -CHUNK_RADIUS; dz <= CHUNK_RADIUS; dz++) {
                    around.add(key(cx + dx, cz + dz));
                }
            }
        }
        for (Map.Entry<World, Set<Long>> world : chunks.entrySet()) {
            String worldName = world.getKey().getName();
            for (Entity entity : world.getKey().getEntities()) {
                if (!kept(entity)) {
                    continue;
                }
                Location location = entity.getLocation();
                if (!world.getValue().contains(key(location.getBlockX() >> 4, location.getBlockZ() >> 4))) {
                    continue;
                }
                Track track = tracks.get(entity.getUniqueId());
                if (track == null || !track.world.equals(worldName)) {
                    if (tracks.size() >= MAX_TRACKED) {
                        continue;
                    }
                    track = new Track(worldName, entity);
                    tracks.put(entity.getUniqueId(), track);
                }
                track.seen = sweep;
                track.sample(now, location);
            }
        }
        for (Iterator<Track> all = tracks.values().iterator(); all.hasNext(); ) {
            Track track = all.next();
            if (track.seen != sweep) {
                track.absent(now);
            }
            track.prune(now - BlackboxBuffer.WINDOW_MILLIS);
            if (track.size == 0) {
                all.remove();
            }
        }
    }

    /** The entity took damage; its replay shows it flinch. */
    /** A player picked up an item; its replay shows it fly to them. */
    void pickedUp(Entity item, String by, long now) {
        Track track = tracks.get(item.getUniqueId());
        if (track != null) {
            track.pickedAt = now;
            track.pickedBy = by;
        }
    }

    void hurt(Entity entity, long now) {
        Track track = tracks.get(entity.getUniqueId());
        if (track != null) {
            track.hurt.add(now);
        }
    }

    /**
     * The entities that came within the range of the path, closest first.
     *
     * @param path rows of time, x, y and z, as {@link BlackboxBuffer#path} gives them
     * @param start the moment times in the result count from
     */
    JsonArray near(String world, double[][] path, long start, long end, double range, int max) {
        record Candidate(Track track, double distance) {
        }
        List<Candidate> candidates = new ArrayList<>();
        for (Track track : tracks.values()) {
            if (!track.world.equals(world)) {
                continue;
            }
            double distance = track.closest(path, start, end);
            if (distance <= range) {
                candidates.add(new Candidate(track, distance));
            }
        }
        candidates.sort((a, b) -> Double.compare(a.distance(), b.distance()));
        JsonArray result = new JsonArray();
        for (Candidate candidate : candidates.subList(0, Math.min(max, candidates.size()))) {
            JsonObject json = candidate.track().replay(start, end);
            if (json != null) {
                result.add(json);
            }
        }
        return result;
    }

    int tracked() {
        return tracks.size();
    }

    private static boolean kept(Entity entity) {
        return !(entity instanceof Player) && (entity instanceof LivingEntity || entity instanceof Projectile
                || entity instanceof TNTPrimed || entity instanceof FallingBlock || entity instanceof Boat
                || entity instanceof Minecart || entity instanceof Item);
    }

    private static long key(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    /** One entity's keyframes, oldest first; a NaN x marks the moment it was gone. */
    private static final class Track {

        final String world;
        final String type;
        final String name;
        final boolean baby;
        final String block;
        /** For items lying around: what lies there, and how many. */
        final String item;
        final int amount;
        long pickedAt;
        String pickedBy;
        final List<Long> hurt = new ArrayList<>();
        long seen;
        long[] at = new long[8];
        double[] x = new double[8];
        double[] y = new double[8];
        double[] z = new double[8];
        float[] yaw = new float[8];
        float[] pitch = new float[8];
        int size;

        Track(String world, Entity entity) {
            this.world = world;
            this.type = entity.getType().getKey().toString();
            this.name = entity.getCustomName();
            this.baby = entity instanceof Ageable ageable && !ageable.isAdult();
            this.block = entity instanceof FallingBlock falling ? falling.getBlockData().getAsString() : null;
            this.item = entity instanceof Item dropped ? dropped.getItemStack().getType().getKey().toString() : null;
            this.amount = entity instanceof Item dropped ? dropped.getItemStack().getAmount() : 0;
        }

        void sample(long now, Location location) {
            if (size > 0) {
                int last = size - 1;
                boolean still = !Double.isNaN(x[last]) && Math.abs(x[last] - location.getX()) < 0.02
                        && Math.abs(y[last] - location.getY()) < 0.02 && Math.abs(z[last] - location.getZ()) < 0.02
                        && Math.abs(yaw[last] - location.getYaw()) < 2
                        && Math.abs(pitch[last] - location.getPitch()) < 2;
                if (still && now - at[last] < STILL_KEYFRAME_MILLIS) {
                    return;
                }
            }
            add(now, location.getX(), location.getY(), location.getZ(), location.getYaw(), location.getPitch());
        }

        void absent(long now) {
            if (size > 0 && !Double.isNaN(x[size - 1])) {
                add(now, Double.NaN, 0, 0, 0, 0);
            }
        }

        private void add(long now, double px, double py, double pz, float pyaw, float ppitch) {
            if (size == at.length) {
                int capacity = at.length * 2;
                at = Arrays.copyOf(at, capacity);
                x = Arrays.copyOf(x, capacity);
                y = Arrays.copyOf(y, capacity);
                z = Arrays.copyOf(z, capacity);
                yaw = Arrays.copyOf(yaw, capacity);
                pitch = Arrays.copyOf(pitch, capacity);
            }
            at[size] = now;
            x[size] = px;
            y[size] = py;
            z[size] = pz;
            yaw[size] = pyaw;
            pitch[size] = ppitch;
            size++;
        }

        /** Drops what is older than the cutoff, but keeps the last point before it: where the entity started. */
        void prune(long cutoff) {
            int first = 0;
            while (first + 1 < size && at[first + 1] <= cutoff) {
                first++;
            }
            if (first > 0) {
                int remaining = size - first;
                System.arraycopy(at, first, at, 0, remaining);
                System.arraycopy(x, first, x, 0, remaining);
                System.arraycopy(y, first, y, 0, remaining);
                System.arraycopy(z, first, z, 0, remaining);
                System.arraycopy(yaw, first, yaw, 0, remaining);
                System.arraycopy(pitch, first, pitch, 0, remaining);
                size = remaining;
            }
            if (size == 1 && Double.isNaN(x[0]) && at[0] <= cutoff) {
                size = 0;
            }
            hurt.removeIf(time -> time < cutoff);
        }

        /** The smallest distance to the path at about the same moment. */
        double closest(double[][] path, long start, long end) {
            double best = Double.MAX_VALUE;
            int p = 0;
            for (int i = 0; i < size; i++) {
                if (Double.isNaN(x[i]) || at[i] > end || (i + 1 < size && at[i + 1] < start)) {
                    continue;
                }
                while (p + 1 < path.length && path[p + 1][0] <= at[i]) {
                    p++;
                }
                if (path.length == 0) {
                    break;
                }
                double dx = path[p][1] - x[i];
                double dy = path[p][2] - y[i];
                double dz = path[p][3] - z[i];
                best = Math.min(best, Math.sqrt(dx * dx + dy * dy + dz * dz));
            }
            return best;
        }

        JsonObject replay(long start, long end) {
            JsonArray samples = new JsonArray();
            for (int i = 0; i < size; i++) {
                if (at[i] > end) {
                    break;
                }
                boolean before = at[i] < start;
                if (before && i + 1 < size && at[i + 1] <= start) {
                    continue;
                }
                JsonArray sample = new JsonArray();
                sample.add(Math.max(0, at[i] - start));
                if (Double.isNaN(x[i])) {
                    // Gone from here on.
                    samples.add(sample);
                    continue;
                }
                sample.add(BlackboxBuffer.round(x[i], 1000));
                sample.add(BlackboxBuffer.round(y[i], 1000));
                sample.add(BlackboxBuffer.round(z[i], 1000));
                sample.add(BlackboxBuffer.round(yaw[i], 10));
                sample.add(BlackboxBuffer.round(pitch[i], 10));
                samples.add(sample);
            }
            if (samples.isEmpty()) {
                return null;
            }
            JsonObject json = new JsonObject();
            json.addProperty("type", type);
            if (name != null) {
                json.addProperty("name", name.length() > 64 ? name.substring(0, 64) : name);
            }
            if (baby) {
                json.addProperty("baby", true);
            }
            if (block != null) {
                json.addProperty("block", block);
            }
            if (item != null) {
                json.addProperty("item", item);
                json.addProperty("amount", amount);
                if (pickedBy != null && pickedAt >= start && pickedAt <= end) {
                    JsonArray picked = new JsonArray();
                    picked.add(pickedAt - start);
                    picked.add(pickedBy);
                    json.add("picked", picked);
                }
            }
            json.add("samples", samples);
            JsonArray hurtTimes = new JsonArray();
            for (long time : hurt) {
                if (time >= start && time <= end) {
                    hurtTimes.add(time - start);
                }
            }
            json.add("hurt", hurtTimes);
            return json;
        }
    }
}
