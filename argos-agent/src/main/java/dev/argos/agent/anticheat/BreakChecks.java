package dev.argos.agent.anticheat;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Block breaking of one player, from the server's block events. Main thread only.
 *
 * <ul>
 *   <li>FastBreak: a block broken in clearly less time than its tool, effects and surroundings need. The server
 *       works out that time itself and allows up to 30 % less; this check catches clients that keep shaving off
 *       less than that.</li>
 *   <li>Nuker: more than two blocks broken in one server tick, or a block far out of reach.</li>
 *   <li>XRay: hidden veins of rare ores found with far too little digging in between, over the last half hour. A
 *       vein counts as hidden when its first ore had no open side except those the player dug free; ores along
 *       caves and ravines are not counted.</li>
 * </ul>
 */
final class BreakChecks {

    static final double FAST_BREAK_RATIO = 0.8;
    static final long FAST_BREAK_LEEWAY_MILLIS = 100;
    static final int MAX_PER_TICK = 2;
    static final double REACH_LEEWAY = 1.5;
    static final long XRAY_WINDOW_MILLIS = 30 * 60_000L;
    static final int XRAY_MIN_VEINS = 4;
    static final double XRAY_MAX_DIGGING_PER_VEIN = 40;
    /** An ore this close to one broken in the last minute belongs to the same vein. */
    static final int VEIN_DISTANCE = 3;
    static final long VEIN_MILLIS = 60_000;
    private static final int MAX_BROKEN_LATELY = 4_096;
    private static final long BROKEN_LATELY_MILLIS = 10 * 60_000L;

    private record Dig(int x, int y, int z, long at) {
    }

    private record Ore(String group, int x, int y, int z, long at) {
    }

    private record Position(int x, int y, int z) {
    }

    private final Flagger flagger;
    private final CheckConfig config;
    private Dig dig;
    private long tick = -1;
    private int breaksThisTick;

    private final Deque<Ore> recentOres = new ArrayDeque<>();
    private final Deque<Long> hiddenVeins = new ArrayDeque<>();
    private final Deque<Long> digging = new ArrayDeque<>();
    /** Blocks the player broke lately, oldest first, to tell ores they dug free from ores in the open. */
    private final Map<Position, Long> brokenLately = new LinkedHashMap<>();

    BreakChecks(Flagger flagger, CheckConfig config) {
        this.flagger = flagger;
        this.config = config;
    }

    /** The player started to break a block. */
    void started(int x, int y, int z, long now) {
        dig = new Dig(x, y, z, now);
    }

    /**
     * @param breakSpeed the share of the block broken per tick with the player's tool and effects, as the server
     *     works it out; 1 or more breaks it at once
     * @param distance from the player's eyes to the block's centre
     * @param range the player's block interaction range
     */
    void broke(int x, int y, int z, float breakSpeed, double distance, double range, long serverTick, long now) {
        if (serverTick != tick) {
            tick = serverTick;
            breaksThisTick = 0;
        }
        breaksThisTick++;
        prune(now);
        brokenLately.remove(new Position(x, y, z));
        brokenLately.put(new Position(x, y, z), now);
        if (config.active(Check.NUKER)) {
            if (breaksThisTick == MAX_PER_TICK + 1) {
                flagger.flag(Check.NUKER, 1, () -> (MAX_PER_TICK + 1) + " blocks in one tick");
            }
            if (distance > range + REACH_LEEWAY) {
                flagger.flag(Check.NUKER, 1, () -> String.format(Locale.ROOT, "%.1f blocks away, range %.1f",
                        distance, range));
            }
        }
        if (breakSpeed > 0 && breakSpeed < 1 && config.active(Check.FAST_BREAK)) {
            long needed = (long) Math.ceil(1 / breakSpeed) * 50;
            Dig started = dig;
            if (started != null && started.x() == x && started.y() == y && started.z() == z) {
                long took = now - started.at();
                double ratio = config.settings(Check.FAST_BREAK).option("ratio", FAST_BREAK_RATIO);
                if (took < needed * ratio - FAST_BREAK_LEEWAY_MILLIS) {
                    flagger.flag(Check.FAST_BREAK, 1, () -> "took " + took + " ms, needs " + needed + " ms");
                }
            }
        }
        dig = null;
    }

    /** A block counted as digging for XRay: stone, deepslate, netherrack and the like. */
    void dug(long now) {
        digging.addLast(now);
        prune(now);
    }

    /**
     * @param group the kind of ore, e.g. {@code diamond}
     * @param openSides the neighbours one can see the ore through, as {@code {x, y, z}}
     */
    void brokeOre(String group, int x, int y, int z, List<int[]> openSides, long now) {
        prune(now);
        boolean hidden = openSides.stream()
                .allMatch(side -> brokenLately.containsKey(new Position(side[0], side[1], side[2])));
        boolean sameVein = recentOres.stream().anyMatch(ore -> ore.group().equals(group)
                && Math.abs(ore.x() - x) <= VEIN_DISTANCE && Math.abs(ore.y() - y) <= VEIN_DISTANCE
                && Math.abs(ore.z() - z) <= VEIN_DISTANCE);
        recentOres.addLast(new Ore(group, x, y, z, now));
        if (sameVein || !hidden) {
            return;
        }
        hiddenVeins.addLast(now);
        int veins = hiddenVeins.size();
        int minVeins = (int) config.settings(Check.X_RAY).option("min-veins", XRAY_MIN_VEINS);
        double maxDigging = config.settings(Check.X_RAY).option("max-digging-per-vein", XRAY_MAX_DIGGING_PER_VEIN);
        if (veins >= minVeins && digging.size() < veins * maxDigging && config.active(Check.X_RAY)) {
            int dug = digging.size();
            flagger.flag(Check.X_RAY, 1, () -> veins + " hidden veins with " + dug + " blocks dug in 30 min, last "
                    + group + " at " + x + " " + y + " " + z);
            // Each vein counts towards one flag only.
            hiddenVeins.clear();
        }
    }

    private void prune(long now) {
        while (!recentOres.isEmpty() && now - recentOres.peekFirst().at() > VEIN_MILLIS) {
            recentOres.removeFirst();
        }
        while (!hiddenVeins.isEmpty() && now - hiddenVeins.peekFirst() > XRAY_WINDOW_MILLIS) {
            hiddenVeins.removeFirst();
        }
        while (!digging.isEmpty() && now - digging.peekFirst() > XRAY_WINDOW_MILLIS) {
            digging.removeFirst();
        }
        Iterator<Long> times = brokenLately.values().iterator();
        while (times.hasNext()) {
            long at = times.next();
            if (brokenLately.size() <= MAX_BROKEN_LATELY && now - at <= BROKEN_LATELY_MILLIS) {
                break;
            }
            times.remove();
        }
    }
}
