package dev.argos.agent.anticheat;

import java.util.ArrayList;
import java.util.List;

/**
 * Block placements, judged at the end of the client tick in which they happened. The client aims a placement with
 * the head rotation it reports at the end of that same tick, so only then is it known where the player looked.
 * Confined to the player's packet thread.
 *
 * <ul>
 *   <li>ScaffoldAim: the spot the client says it clicked lies off the line of sight.</li>
 *   <li>HiddenFace: the clicked side of the block faces away from the eyes, so it could not be seen.</li>
 *   <li>FastPlace: more placements per tick or per second than fast clicking allows.</li>
 * </ul>
 */
final class PlaceChecks {

    static final double MAX_AIM_DEGREES = 10;
    /** How far the eyes may be on the wrong side of a face, for rounding and a pose the server got late. */
    static final double FACE_LEEWAY = 0.03;
    static final int MAX_PER_TICK = 4;
    static final int MAX_PER_SECOND = 25;
    private static final int TICKS_PER_SECOND = 20;

    /** The clicked side, as the offset to the block in front of it. */
    record Placement(int x, int y, int z, int faceX, int faceY, int faceZ, float cursorX, float cursorY, float cursorZ,
            double feetX, double feetY, double feetZ) {
    }

    private final Flagger flagger;
    private final CheckConfig config;
    private final List<Placement> pending = new ArrayList<>();
    private final int[] perTick = new int[TICKS_PER_SECOND];
    private int tickIndex;

    PlaceChecks(Flagger flagger, CheckConfig config) {
        this.flagger = flagger;
        this.config = config;
    }

    void placed(Placement placement) {
        pending.add(placement);
    }

    /** @param yaw the head rotation the client reported for this tick */
    void tickEnd(float yaw, float pitch) {
        double[] direction = Geometry.direction(yaw, pitch);
        for (Placement placement : pending) {
            judge(placement, direction);
        }
        int count = pending.size();
        pending.clear();

        perTick[tickIndex] = count;
        tickIndex = (tickIndex + 1) % TICKS_PER_SECOND;
        if (!config.active(Check.FAST_PLACE) || count == 0) {
            return;
        }
        int maxPerTick = (int) config.settings(Check.FAST_PLACE).option("max-per-tick", MAX_PER_TICK);
        int maxPerSecond = (int) config.settings(Check.FAST_PLACE).option("max-per-second", MAX_PER_SECOND);
        int second = 0;
        for (int placed : perTick) {
            second += placed;
        }
        if (count > maxPerTick) {
            flagger.flag(Check.FAST_PLACE, 1, () -> count + " blocks in one tick");
        } else if (second > maxPerSecond) {
            int total = second;
            flagger.flag(Check.FAST_PLACE, 1, () -> total + " blocks in one second");
            java.util.Arrays.fill(perTick, 0);
        }
    }

    private void judge(Placement placement, double[] direction) {
        if (config.active(Check.HIDDEN_FACE) && hiddenFace(placement)) {
            flagger.flag(Check.HIDDEN_FACE, 1, () -> "side " + side(placement) + " of " + placement.x() + " "
                    + placement.y() + " " + placement.z() + " from " + round(placement.feetX()) + " "
                    + round(placement.feetY()) + " " + round(placement.feetZ()));
        }
        if (config.active(Check.SCAFFOLD_AIM)) {
            double angle = aimAngle(placement, direction);
            double max = config.settings(Check.SCAFFOLD_AIM).option("max-degrees", MAX_AIM_DEGREES);
            if (angle > max) {
                flagger.flag(Check.SCAFFOLD_AIM, 1, () -> Math.round(angle) + "° off the line of sight");
            }
        }
    }

    /** Whether the eyes are behind the plane of the clicked side, at every possible eye height. */
    static boolean hiddenFace(Placement p) {
        double eyeLow = p.feetY() + Geometry.LOWEST_EYE;
        double eyeHigh = p.feetY() + Geometry.HIGHEST_EYE;
        if (p.faceY() > 0) {
            return eyeHigh < p.y() + 1 - FACE_LEEWAY;
        }
        if (p.faceY() < 0) {
            return eyeLow > p.y() + FACE_LEEWAY;
        }
        if (p.faceX() > 0) {
            return p.feetX() < p.x() + 1 - FACE_LEEWAY;
        }
        if (p.faceX() < 0) {
            return p.feetX() > p.x() + FACE_LEEWAY;
        }
        if (p.faceZ() > 0) {
            return p.feetZ() < p.z() + 1 - FACE_LEEWAY;
        }
        if (p.faceZ() < 0) {
            return p.feetZ() > p.z() + FACE_LEEWAY;
        }
        return false;
    }

    /** The smallest angle between the line of sight and the clicked spot, over the possible eye heights. */
    static double aimAngle(Placement p, double[] direction) {
        double best = Double.MAX_VALUE;
        for (double eyeHeight : Geometry.EYE_HEIGHTS) {
            best = Math.min(best, Geometry.angleTo(p.feetX(), p.feetY() + eyeHeight, p.feetZ(), direction,
                    p.x() + p.cursorX(), p.y() + p.cursorY(), p.z() + p.cursorZ()));
        }
        return best;
    }

    private static String side(Placement p) {
        if (p.faceY() != 0) {
            return p.faceY() > 0 ? "up" : "down";
        }
        if (p.faceX() != 0) {
            return p.faceX() > 0 ? "east" : "west";
        }
        return p.faceZ() > 0 ? "south" : "north";
    }

    private static String round(double value) {
        return String.valueOf(Math.round(value * 100) / 100.0);
    }
}
