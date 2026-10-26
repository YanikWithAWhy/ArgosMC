package dev.argos.agent.anticheat;

import java.util.ArrayList;
import java.util.List;

/**
 * Reach and Hitbox, judged against the positions the attacker's client could have shown the target at.
 *
 * <p>Once the client has answered the ping that followed a server tick, it has seen the target's position from that
 * tick; it may show it up to three ticks late, because the client glides entities towards new positions, and may
 * already know the next one. Every hitbox from that span counts, and the check takes the most favourable.
 *
 * <ul>
 *   <li>Reach: the closest of these hitboxes is further from the eyes than the attacker's interaction range.</li>
 *   <li>Hitbox: the line of sight at the end of the client tick misses all of them.</li>
 *   <li>AimSnap: at the end of the tick before, the target was far off to the side; at the end of the tick of the
 *       attack the head points right at it. Kill auras turn the head onto the target the moment they hit.</li>
 * </ul>
 *
 * <p>Confined to the player's packet thread.
 */
final class CombatChecks {

    /** Client-side gliding of entity positions takes three ticks. */
    static final int INTERPOLATION_TICKS = 3;
    static final double REACH_LEEWAY = 0.1;
    static final double HITBOX_GROWTH = 0.1;
    /** Degrees the target was off the line of sight a tick before the attack, at least. */
    static final double SNAP_FROM = 75;
    /** Degrees the target is off the line of sight at the end of the attack's tick, at most. */
    static final double SNAP_TO = 6;

    private record PendingHit(int target, List<TargetHistory.Box> boxes, double feetX, double feetY, double feetZ) {
    }

    private final Flagger flagger;
    private final CheckConfig config;
    private final Transactions transactions;
    private final TargetHistory history;
    private final List<PendingHit> pending = new ArrayList<>();
    private float lastYaw;
    private float lastPitch;
    private boolean hasLast;

    CombatChecks(Flagger flagger, CheckConfig config, Transactions transactions, TargetHistory history) {
        this.flagger = flagger;
        this.config = config;
        this.transactions = transactions;
        this.history = history;
    }

    /**
     * @param range the attacker's entity interaction range in blocks
     */
    void attack(int target, double feetX, double feetY, double feetZ, double range) {
        long seen = transactions.answeredTick();
        if (seen < 0) {
            return;
        }
        // A tick's positions go out after the ping of that tick, so the client surely knows those of the tick before.
        List<TargetHistory.Box> boxes = history.between(target, seen - 1 - INTERPOLATION_TICKS, seen + 1);
        if (boxes.isEmpty()) {
            // Not a player, or one that just arrived; nothing to compare with.
            return;
        }
        if (config.active(Check.REACH)) {
            double closest = Double.MAX_VALUE;
            for (TargetHistory.Box box : boxes) {
                closest = Math.min(closest, Geometry.distanceFromEyes(feetX, feetY, feetZ, box));
            }
            double allowed = range + config.settings(Check.REACH).option("leeway", REACH_LEEWAY);
            if (closest > allowed) {
                double distance = closest;
                int ping = transactions.ping();
                flagger.flag(Check.REACH, 1, () -> String.format(java.util.Locale.ROOT,
                        "%.2f blocks, range %.1f, ping %d ms", distance, range, ping));
            }
        }
        pending.add(new PendingHit(target, boxes, feetX, feetY, feetZ));
    }

    /**
     * @param yaw the head rotation the client reported for this tick, which aimed the hits
     * @param forced whether the server turned the head this tick, e.g. with a teleport
     */
    void tickEnd(float yaw, float pitch, double range, boolean forced) {
        float previousYaw = lastYaw;
        float previousPitch = lastPitch;
        boolean hadLast = hasLast && !forced;
        lastYaw = yaw;
        lastPitch = pitch;
        hasLast = true;
        if (pending.isEmpty()) {
            return;
        }
        if (hadLast && config.active(Check.AIM_SNAP)) {
            double from = config.settings(Check.AIM_SNAP).option("min-turn", SNAP_FROM);
            double to = config.settings(Check.AIM_SNAP).option("max-offset", SNAP_TO);
            double[] before = Geometry.direction(previousYaw, previousPitch);
            double[] now = Geometry.direction(yaw, pitch);
            for (PendingHit hit : pending) {
                double offBefore = offset(hit, before);
                double offNow = offset(hit, now);
                if (offBefore >= from && offNow <= to) {
                    flagger.flag(Check.AIM_SNAP, 1, () -> String.format(java.util.Locale.ROOT,
                            "%.0f° off the target, then %.1f° within one tick", offBefore, offNow));
                }
            }
        }
        if (config.active(Check.HITBOX)) {
            double[] direction = Geometry.direction(yaw, pitch);
            for (PendingHit hit : pending) {
                if (!looksAt(hit, direction, range + 1)) {
                    flagger.flag(Check.HITBOX, 1, () -> String.format(java.util.Locale.ROOT,
                            "missed entity %d, yaw %.1f, pitch %.1f", hit.target(), yaw, pitch));
                }
            }
        }
        pending.clear();
    }

    /** How far the target's centre was off this line of sight, from the standing eye height, in degrees. */
    private static double offset(PendingHit hit, double[] direction) {
        TargetHistory.Box box = hit.boxes().getLast();
        return Geometry.angleTo(hit.feetX(), hit.feetY() + Geometry.HIGHEST_EYE, hit.feetZ(), direction,
                (box.minX() + box.maxX()) / 2, (box.minY() + box.maxY()) / 2, (box.minZ() + box.maxZ()) / 2);
    }

    private static boolean looksAt(PendingHit hit, double[] direction, double maxDistance) {
        for (TargetHistory.Box box : hit.boxes()) {
            TargetHistory.Box grown = box.grow(HITBOX_GROWTH);
            for (double eyeHeight : Geometry.EYE_HEIGHTS) {
                if (Geometry.rayHits(hit.feetX(), hit.feetY() + eyeHeight, hit.feetZ(), direction, grown,
                        maxDistance)) {
                    return true;
                }
            }
        }
        return false;
    }
}
