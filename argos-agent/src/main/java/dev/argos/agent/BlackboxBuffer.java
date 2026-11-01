package dev.argos.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.UUID;

/**
 * The last minute of one player, in memory only: where they were and looked twenty times a second with their ping,
 * their swings, what they held and wore, and the hits they gave and took. A ring of fixed size, so it never grows;
 * another world starts it over. Safe to use from any thread.
 */
final class BlackboxBuffer {

    static final long WINDOW_MILLIS = 60_000;
    /** A little more than twenty samples a second for a minute, for ticks that come late. */
    static final int CAPACITY = 1_300;
    private static final int MAX_HITS = 300;
    private static final int MAX_SWINGS = 1_200;
    private static final int MAX_GEAR_CHANGES = 200;

    static final int ON_GROUND = 1;
    static final int SPRINTING = 2;
    static final int SNEAKING = 4;
    static final int FLYING = 8;
    static final int GLIDING = 16;
    static final int IN_VEHICLE = 32;
    static final int SWIMMING = 64;
    /** Not in this world from this moment on, e.g. after leaving the server. */
    static final int ABSENT = 128;

    private final long[] at = new long[CAPACITY];
    private final double[] x = new double[CAPACITY];
    private final double[] y = new double[CAPACITY];
    private final double[] z = new double[CAPACITY];
    private final float[] yaw = new float[CAPACITY];
    private final float[] pitch = new float[CAPACITY];
    private final byte[] state = new byte[CAPACITY];
    private final short[] ping = new short[CAPACITY];
    private final Deque<JsonObject> hits = new ArrayDeque<>();
    private final Deque<JsonObject> hurt = new ArrayDeque<>();
    private final Deque<Long> swings = new ArrayDeque<>();
    private final Deque<Long> flinches = new ArrayDeque<>();
    private final Deque<Gear> gear = new ArrayDeque<>();
    private int next;
    private int size;
    private String world;
    private volatile String name;
    private volatile String[] skin;

    /** @param items main hand, off hand, head, chest, legs and feet, as item keys or {@code null} */
    private record Gear(long at, String[] items) {
    }

    String name() {
        return name;
    }

    String world() {
        return world;
    }

    /** The signed skin texture as the game sends it, {@code value} and {@code signature}. */
    void skin(String[] texture) {
        skin = texture;
    }

    boolean hasSkin() {
        return skin != null;
    }

    synchronized void sample(long now, String playerName, String worldName, double px, double py, double pz,
            float pyaw, float ppitch, int flags, int pingMillis) {
        name = playerName;
        if (!worldName.equals(world)) {
            // Positions in another world mean nothing next to these.
            size = 0;
            next = 0;
            hits.clear();
            hurt.clear();
            swings.clear();
            flinches.clear();
            world = worldName;
        }
        at[next] = now;
        x[next] = px;
        y[next] = py;
        z[next] = pz;
        yaw[next] = pyaw;
        pitch[next] = ppitch;
        state[next] = (byte) flags;
        ping[next] = (short) Math.clamp(pingMillis, 0, Short.MAX_VALUE);
        next = (next + 1) % CAPACITY;
        size = Math.min(size + 1, CAPACITY);
    }

    /** The player left; they vanish from a replay at this moment. */
    synchronized void absent(long now) {
        if (size == 0) {
            return;
        }
        int last = (next - 1 + CAPACITY) % CAPACITY;
        sample(now, name, world, x[last], y[last], z[last], yaw[last], pitch[last], ABSENT, 0);
    }

    synchronized long lastSample() {
        return size == 0 ? 0 : at[(next - 1 + CAPACITY) % CAPACITY];
    }

    synchronized void swing(long now) {
        addTime(swings, now);
    }

    /** The player took damage of any kind; the replay shows them flinch. */
    synchronized void flinch(long now) {
        addTime(flinches, now);
    }

    private static void addTime(Deque<Long> times, long now) {
        times.addLast(now);
        while (times.size() > MAX_SWINGS || (!times.isEmpty() && times.peekFirst() < now - WINDOW_MILLIS)) {
            times.removeFirst();
        }
    }

    /** What the player holds and wears, kept only when it changed. */
    synchronized void gear(long now, String[] items) {
        Gear last = gear.peekLast();
        if (last != null && Arrays.equals(last.items(), items)) {
            return;
        }
        gear.addLast(new Gear(now, items));
        // The newest change before the window says what they started with, so keep one older than a minute.
        while (gear.size() > MAX_GEAR_CHANGES || (gear.size() > 1 && second(gear).at() < now - WINDOW_MILLIS)) {
            gear.removeFirst();
        }
    }

    private static Gear second(Deque<Gear> list) {
        var items = list.iterator();
        items.next();
        return items.next();
    }

    /** The player hit something. */
    synchronized void hit(long now, String other, String entity, double distance, double damage) {
        add(hits, now, other, entity, distance, damage);
    }

    /** Something hit the player. */
    synchronized void hurt(long now, String other, String entity, double distance, double damage) {
        add(hurt, now, other, entity, distance, damage);
    }

    synchronized boolean isEmpty() {
        return size == 0;
    }

    /**
     * What the Core keeps outside the replay, for the case: the hits given and taken.
     *
     * @param start the moment times count from, a minute before {@code now}
     */
    synchronized JsonObject snapshot(long now, long start) {
        JsonObject snapshot = new JsonObject();
        snapshot.addProperty("world", world);
        snapshot.addProperty("start", start);
        snapshot.addProperty("end", now);
        snapshot.add("hits", relative(hits, start, now));
        snapshot.add("hurt", relative(hurt, start, now));
        return snapshot;
    }

    /** Where the player was between the two moments, as rows of time, x, y and z; their absence left out. */
    synchronized double[][] path(long from, long to) {
        double[][] path = new double[size][];
        int count = 0;
        for (int i = 0; i < size; i++) {
            int slot = (next - size + i + CAPACITY) % CAPACITY;
            if (at[slot] >= from && at[slot] <= to && (state[slot] & ABSENT) == 0) {
                path[count++] = new double[] {at[slot], x[slot], y[slot], z[slot]};
            }
        }
        return Arrays.copyOf(path, count);
    }

    /** The player's part of a replay; times are milliseconds since {@code start}. */
    synchronized JsonObject replay(UUID id, long start, long end) {
        JsonObject player = new JsonObject();
        player.addProperty("id", id.toString());
        player.addProperty("name", name);
        String[] texture = skin;
        if (texture != null) {
            JsonObject skinJson = new JsonObject();
            skinJson.addProperty("value", texture[0]);
            skinJson.addProperty("signature", texture[1]);
            player.add("skin", skinJson);
        }
        JsonArray samples = new JsonArray();
        for (int i = 0; i < size; i++) {
            int slot = (next - size + i + CAPACITY) % CAPACITY;
            if (at[slot] < start || at[slot] > end) {
                continue;
            }
            JsonArray sample = new JsonArray();
            sample.add(at[slot] - start);
            sample.add(round(x[slot], 1000));
            sample.add(round(y[slot], 1000));
            sample.add(round(z[slot], 1000));
            sample.add(round(yaw[slot], 10));
            sample.add(round(pitch[slot], 10));
            sample.add(state[slot] & 0xFF);
            sample.add(ping[slot]);
            samples.add(sample);
        }
        player.add("samples", samples);
        player.add("swings", times(swings, start, end));
        // What they held when the minute began, then what changed in it.
        Gear initial = null;
        for (Gear change : gear) {
            if (change.at() <= start) {
                initial = change;
            }
        }
        JsonArray gearChanges = new JsonArray();
        for (Gear change : gear) {
            if (change.at() > end || (change.at() < start && change != initial)) {
                continue;
            }
            JsonArray row = new JsonArray();
            row.add(Math.max(0, change.at() - start));
            for (String item : change.items()) {
                row.add(item);
            }
            gearChanges.add(row);
        }
        player.add("gear", gearChanges);
        player.add("hurt", times(flinches, start, end));
        return player;
    }

    private static JsonArray times(Deque<Long> times, long start, long end) {
        JsonArray result = new JsonArray();
        for (long time : times) {
            if (time >= start && time <= end) {
                result.add(time - start);
            }
        }
        return result;
    }

    private static void add(Deque<JsonObject> list, long now, String other, String entity, double distance,
            double damage) {
        JsonObject hit = new JsonObject();
        hit.addProperty("at", now);
        if (other != null) {
            hit.addProperty("other", other);
        }
        hit.addProperty("entity", entity);
        hit.addProperty("distance", round(distance, 100));
        hit.addProperty("damage", round(damage, 10));
        list.addLast(hit);
        while (list.size() > MAX_HITS
                || (!list.isEmpty() && list.peekFirst().get("at").getAsLong() < now - WINDOW_MILLIS)) {
            list.removeFirst();
        }
    }

    private static JsonArray relative(Deque<JsonObject> list, long start, long end) {
        JsonArray result = new JsonArray();
        for (JsonObject hit : list) {
            long when = hit.get("at").getAsLong();
            if (when < start || when > end) {
                continue;
            }
            JsonObject copy = hit.deepCopy();
            copy.remove("at");
            copy.addProperty("t", when - start);
            result.add(copy);
        }
        return result;
    }

    static double round(double value, int factor) {
        return Math.round(value * factor) / (double) factor;
    }
}
