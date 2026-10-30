package dev.argos.agent.anticheat;

import java.util.Locale;

/**
 * Fly, Speed, NoFall, Jesus, Step, NoSlow and Criticals, from the positions the client reports, with plain limits instead of a simulation
 * of the game's physics. The limits are generous and anything unusual exempts the player for a while: flying
 * allowed, elytra, riptide, vehicles, levitation, climbing, liquids, cobwebs, slime, ice, knockback, teleports.
 * They catch the blatant cheats; Grim's simulation covers the subtle ones, and the category is off while Grim or
 * Vulcan is installed.
 *
 * <ul>
 *   <li>Fly: more than one and a half seconds in the air, more than one and a half blocks above any ground, without
 *       falling.</li>
 *   <li>Speed: over the last second, faster on average than sprint-jumping, adjusted for speed effects.</li>
 *   <li>NoFall: says it stands on the ground in three movements in a row while falling with no ground below.</li>
 *   <li>Jesus: says it stands on the ground in ten movements in a row while only liquid is below.</li>
 *   <li>Step: on the ground before and after a movement that rose higher than the player's step height.</li>
 *   <li>NoSlow: over half a second on the ground while using an item, faster on average than walking allows.</li>
 *   <li>Criticals: attacks in the air after rising only a few hundredths of a block, within a few movements of
 *       leaving the ground: a hop no jump makes, sent only so the hit counts as critical.</li>
 * </ul>
 *
 * <p>Movement is confined to the player's packet thread; the {@link State} comes from the main thread each tick.
 */
final class MovementChecks {

    /** Sprint-jumping averages about 0.36 blocks per tick on flat ground. */
    static final double SPEED_LIMIT = 0.45;
    static final int SPEED_WINDOW = 20;
    /** Ice and soul speed let a player go much faster for a while after leaving them. */
    static final double SLIPPERY_FACTOR = 2.6;
    static final long SLIPPERY_MILLIS = 2_000;
    static final long BOUNCE_MILLIS = 4_000;
    static final long LIQUID_MILLIS = 1_000;
    static final long FLY_MILLIS = 1_500;
    static final int FLY_PACKETS = 3;
    /** Falling slower than this counts as not falling. */
    static final double HOVER_SPEED = -0.02;
    static final double FALLING_SPEED = -0.3;
    static final int NO_FALL_PACKETS = 3;
    static final int JESUS_PACKETS = 10;
    /** On top of the step height, for rounding. */
    static final double STEP_LEEWAY = 0.05;
    static final int NO_SLOW_WINDOW = 10;
    /** Using an item slows walking to about 0.05 blocks per tick; NoSlow keeps 0.2 or more. */
    static final double NO_SLOW_LIMIT = 0.16;
    /** A real jump rises 0.42 in its first movement; even under a two-block ceiling it rises 0.2. */
    static final double CRITICAL_RISE = 0.15;
    static final int CRITICAL_PACKETS = 3;

    /**
     * What the server sees around a player, once per tick.
     *
     * @param exempt flying allowed, gliding, riptide, in a vehicle, levitating, slow falling, climbing, in a
     *     cobweb, powder snow, bubble column or scaffolding, or dead
     * @param ground something to stand on within one and a half blocks below the feet
     * @param liquid in water or lava
     * @param onLiquid liquid right below the feet and nothing to stand on
     * @param slippery ice, or soul speed on soul sand, right below
     * @param bouncy slime or a bed within a few blocks below
     * @param jumpBoost under a jump boost effect, which keeps players in the air longer
     * @param speedFactor how much faster than normal the player may move, e.g. 1.4 with Speed II
     * @param usingItem eating, drinking, blocking with a shield, drawing a bow or the like
     * @param walled a block beside the player at feet or head height, which can stop knockback
     * @param stepHeight how high the player steps up without jumping; 0.6 unless changed
     */
    record State(boolean exempt, boolean ground, boolean liquid, boolean onLiquid, boolean slippery, boolean bouncy,
            boolean jumpBoost, double speedFactor, boolean usingItem, boolean walled, double stepHeight) {

        /** Before the main thread has looked: exempt, so nothing is judged on a guess. */
        static final State UNKNOWN = new State(true, true, false, false, false, false, false, 1);

        State(boolean exempt, boolean ground, boolean liquid, boolean onLiquid, boolean slippery, boolean bouncy,
                boolean jumpBoost, double speedFactor) {
            this(exempt, ground, liquid, onLiquid, slippery, bouncy, jumpBoost, speedFactor, false, false, 0.6);
        }
    }

    private final Flagger flagger;
    private final CheckConfig config;
    private boolean hasLast;
    private double lastX;
    private double lastY;
    private double lastZ;
    private long graceUntil;
    private long slipperyUntil;
    private long bounceUntil;
    private long liquidUntil;

    private final double[] horizontal = new double[SPEED_WINDOW];
    private int speedSamples;
    private int speedIndex;
    private double speedSum;

    private long hoverSince = -1;
    private int hoverPackets;
    private int spoofedGround;
    private int onLiquid;

    private boolean lastOnGround;
    private boolean judgedAir;
    private double groundY;
    private double rise;
    private int airPackets;
    private int usingSamples;
    private double usingSum;

    MovementChecks(Flagger flagger, CheckConfig config) {
        this.flagger = flagger;
        this.config = config;
    }

    /** The server moved the player, gave it velocity, or respawned it: start over after a short while. */
    void grace(long now, long millis) {
        graceUntil = Math.max(graceUntil, now + millis);
        hasLast = false;
        reset();
    }

    void moved(double x, double y, double z, boolean onGround, State state, long now) {
        if (state.exempt() || now < graceUntil || !hasLast) {
            reset();
            remember(x, y, z);
            air(y, onGround, false);
            return;
        }
        double dx = x - lastX;
        double dy = y - lastY;
        double dz = z - lastZ;
        remember(x, y, z);
        if (state.slippery()) {
            slipperyUntil = now + SLIPPERY_MILLIS;
        }
        if (state.bouncy()) {
            bounceUntil = now + BOUNCE_MILLIS;
        }
        if (state.liquid()) {
            liquidUntil = now + LIQUID_MILLIS;
        }
        boolean inLiquid = now < liquidUntil;
        double distance = Math.sqrt(dx * dx + dz * dz);
        step(dy, onGround, state, inLiquid, now);
        noSlow(distance, onGround, state, inLiquid, now);
        air(y, onGround, !inLiquid && now >= bounceUntil);
        speed(distance, state, inLiquid, now);
        fly(dy, onGround, state, inLiquid, now);
        noFall(dy, onGround, state, inLiquid);
        jesus(dy, onGround, state);
    }

    private void speed(double distance, State state, boolean inLiquid, long now) {
        if (inLiquid) {
            clearSpeed();
            return;
        }
        speedSum += distance - horizontal[speedIndex];
        horizontal[speedIndex] = distance;
        speedIndex = (speedIndex + 1) % SPEED_WINDOW;
        speedSamples = Math.min(SPEED_WINDOW, speedSamples + 1);
        if (speedSamples < SPEED_WINDOW || !config.active(Check.SPEED)) {
            return;
        }
        double limit = config.settings(Check.SPEED).option("limit", SPEED_LIMIT) * Math.max(1, state.speedFactor())
                * (now < slipperyUntil ? SLIPPERY_FACTOR : 1);
        double average = speedSum / SPEED_WINDOW;
        if (average > limit) {
            clearSpeed();
            flagger.flag(Check.SPEED, 1, () -> String.format(Locale.ROOT, "%.2f blocks per tick, limit %.2f",
                    average, limit));
        }
    }

    private void fly(double dy, boolean onGround, State state, boolean inLiquid, long now) {
        boolean airborne = !onGround && !state.ground() && !inLiquid && !state.jumpBoost() && now >= bounceUntil;
        if (!airborne || dy < HOVER_SPEED) {
            hoverSince = -1;
            hoverPackets = 0;
            return;
        }
        if (hoverSince < 0) {
            hoverSince = now;
        }
        hoverPackets++;
        long air = now - hoverSince;
        if (air >= config.settings(Check.FLY).option("max-air-millis", FLY_MILLIS) && hoverPackets >= FLY_PACKETS) {
            hoverSince = -1;
            hoverPackets = 0;
            if (config.active(Check.FLY)) {
                flagger.flag(Check.FLY, 1, () -> air + " ms in the air without falling");
            }
        }
    }

    private void noFall(double dy, boolean onGround, State state, boolean inLiquid) {
        if (onGround && !state.ground() && !inLiquid && dy < FALLING_SPEED) {
            spoofedGround++;
            if (spoofedGround >= NO_FALL_PACKETS) {
                double speed = -dy;
                spoofedGround = 0;
                if (config.active(Check.NO_FALL)) {
                    flagger.flag(Check.NO_FALL, 1, () -> String.format(Locale.ROOT,
                            "on the ground while falling %.2f blocks per tick", speed));
                }
            }
        } else {
            spoofedGround = 0;
        }
    }

    private void jesus(double dy, boolean onGround, State state) {
        if (onGround && state.onLiquid() && !state.liquid() && Math.abs(dy) < 0.01) {
            onLiquid++;
            if (onLiquid >= JESUS_PACKETS) {
                onLiquid = 0;
                if (config.active(Check.JESUS)) {
                    flagger.flag(Check.JESUS, 1, () -> "stood on liquid for " + JESUS_PACKETS + " movements");
                }
            }
        } else {
            onLiquid = 0;
        }
    }

    private void step(double dy, boolean onGround, State state, boolean inLiquid, long now) {
        boolean wasOnGround = lastOnGround;
        lastOnGround = onGround;
        if (!wasOnGround || !onGround || inLiquid || state.jumpBoost() || now < bounceUntil || !config.active(Check.STEP)) {
            return;
        }
        double limit = state.stepHeight() + config.settings(Check.STEP).option("leeway", STEP_LEEWAY);
        if (dy > limit) {
            flagger.flag(Check.STEP, 1, () -> String.format(Locale.ROOT, "stepped up %.2f blocks, the game allows %.2f",
                    dy, state.stepHeight()));
        }
    }

    private void noSlow(double distance, boolean onGround, State state, boolean inLiquid, long now) {
        if (!state.usingItem() || !onGround || inLiquid || now < slipperyUntil) {
            usingSamples = 0;
            usingSum = 0;
            return;
        }
        usingSum += distance;
        usingSamples++;
        if (usingSamples < NO_SLOW_WINDOW) {
            return;
        }
        double average = usingSum / usingSamples;
        usingSamples = 0;
        usingSum = 0;
        double limit = config.settings(Check.NO_SLOW).option("limit", NO_SLOW_LIMIT) * Math.max(1, state.speedFactor());
        if (average > limit && config.active(Check.NO_SLOW)) {
            flagger.flag(Check.NO_SLOW, 1, () -> String.format(Locale.ROOT,
                    "%.2f blocks per tick while using an item, limit %.2f", average, limit));
        }
    }

    /** Keeps track of how far the player rose since leaving the ground, for Criticals. */
    private void air(double y, boolean onGround, boolean judged) {
        if (onGround) {
            groundY = y;
            rise = 0;
            airPackets = 0;
            judgedAir = judged;
            return;
        }
        airPackets++;
        rise = Math.max(rise, y - groundY);
        judgedAir &= judged;
    }

    /** The player attacks: a hit in the air right after a hop no jump makes is a faked critical. */
    void attacked(State state) {
        if (lastOnGround || !judgedAir || state.exempt() || state.liquid() || state.jumpBoost()
                || !config.active(Check.CRITICALS)) {
            return;
        }
        double limit = config.settings(Check.CRITICALS).option("max-rise", CRITICAL_RISE);
        if (rise > 0.001 && rise < limit && airPackets <= CRITICAL_PACKETS) {
            double hop = rise;
            int packets = airPackets;
            flagger.flag(Check.CRITICALS, 1, () -> String.format(Locale.ROOT,
                    "attacked in the air after rising %.3f blocks in %d movements", hop, packets));
        }
    }

    private void remember(double x, double y, double z) {
        lastX = x;
        lastY = y;
        lastZ = z;
        hasLast = true;
    }

    private void reset() {
        clearSpeed();
        hoverSince = -1;
        hoverPackets = 0;
        spoofedGround = 0;
        onLiquid = 0;
        lastOnGround = false;
        usingSamples = 0;
        usingSum = 0;
    }

    private void clearSpeed() {
        java.util.Arrays.fill(horizontal, 0);
        speedSamples = 0;
        speedIndex = 0;
        speedSum = 0;
    }
}
