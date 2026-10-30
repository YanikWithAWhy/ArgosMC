package dev.argos.agent.anticheat;

import java.util.Locale;

/**
 * Velocity: after the server knocks a player back, their movements must carry them along the push. Knockback
 * slows down with the ground's friction, so a push of v blocks per tick moves a player about 2v blocks in all;
 * holding against it takes some of that away, but never most of it. A player who moved less than a quarter of it
 * along the push, by the time their client must have had it, ignored it.
 *
 * <p>Pushes too weak to judge, and players beside a wall, in liquid, or exempt from the movement checks, are left
 * alone. Packet thread only.
 */
final class VelocityCheck {

    /** Horizontal speed of a push, in blocks per tick, below which it is not judged. */
    static final double MIN_PUSH = 0.25;
    /** How far a push carries a player on the ground, in multiples of its speed. */
    static final double CARRY = 2.0;
    static final double MIN_SHARE = 0.25;
    /** On top of the player's ping, how long the client has to move with the push. */
    static final long WINDOW_MILLIS = 600;
    static final int MIN_PACKETS = 5;

    private final Flagger flagger;
    private final CheckConfig config;
    private boolean pending;
    private double directionX;
    private double directionZ;
    private double push;
    private double startX;
    private double startZ;
    private long deadline;
    private double furthest;
    private int packets;

    VelocityCheck(Flagger flagger, CheckConfig config) {
        this.flagger = flagger;
        this.config = config;
    }

    /**
     * The server pushes the player.
     *
     * @param ping milliseconds, negative if unknown; the push is only judged once the client must have seen it
     */
    void pushed(double velocityX, double velocityZ, double x, double z, int ping, long now) {
        double horizontal = Math.hypot(velocityX, velocityZ);
        if (horizontal < MIN_PUSH || ping < 0 || !config.active(Check.VELOCITY)) {
            pending = false;
            return;
        }
        pending = true;
        directionX = velocityX / horizontal;
        directionZ = velocityZ / horizontal;
        push = horizontal;
        startX = x;
        startZ = z;
        deadline = now + ping + WINDOW_MILLIS;
        furthest = 0;
        packets = 0;
    }

    void moved(double x, double z, MovementChecks.State state, long now) {
        if (!pending) {
            return;
        }
        if (state.exempt() || state.walled() || state.liquid()) {
            pending = false;
            return;
        }
        furthest = Math.max(furthest, (x - startX) * directionX + (z - startZ) * directionZ);
        packets++;
        if (now < deadline) {
            return;
        }
        pending = false;
        double expected = push * CARRY;
        double share = config.settings(Check.VELOCITY).option("min-share", MIN_SHARE);
        if (packets >= MIN_PACKETS && furthest < expected * share) {
            double moved = furthest;
            flagger.flag(Check.VELOCITY, 1, () -> String.format(Locale.ROOT,
                    "moved %.2f blocks along a push that carries about %.2f", Math.max(0, moved), expected));
        }
    }
}
