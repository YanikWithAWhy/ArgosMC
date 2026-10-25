package dev.argos.agent.anticheat;

/**
 * Timer and Blink, from the packet a client sends at the end of each of its ticks.
 *
 * <p>Timer keeps a balance: every client tick adds 50 ms, passing time takes them away. A client running faster than
 * 20 ticks per second builds up a positive balance. A connection that stalls and then delivers a burst of ticks is
 * not a cheat, so the balance may only go as far negative as the answers to our pings prove the client has been
 * cut off: a client that keeps answering pings while it sends no ticks cannot bank that time and spend it later.
 *
 * <p>Blink: a client whose answers to pings keep arriving for more than a second without a single tick in between
 * holds its movement back on purpose; the vanilla client ends a tick at least every 50 ms while it handles pings.
 * Answers that arrive all at once after a stall of the connection are not counted, since they span no time here.
 *
 * <p>Confined to the player's packet thread.
 */
final class TimerCheck {

    static final long TICK_MILLIS = 50;
    /** Up to 10 ticks catch-up after a freeze of the client is normal; above that it is too much. */
    static final long MAX_BALANCE_MILLIS = 600;
    /** Leeway for clock differences and jitter on top of what the pings prove. */
    static final long FLOOR_LEEWAY_MILLIS = 250;
    /** Lets the client run 1 % fast without a flag. */
    static final double CLOCK_TOLERANCE = 1.01;
    static final long BLINK_MILLIS = 1_000;

    private final Flagger flagger;
    private final CheckConfig config;
    private final Transactions transactions;
    private long lastTick = -1;
    private double balance;
    /** When the first answer since the last tick arrived; -1 when there was a tick since. */
    private long firstAnswerWithoutTick = -1;
    private long graceUntil;

    TimerCheck(Flagger flagger, CheckConfig config, Transactions transactions) {
        this.flagger = flagger;
        this.config = config;
        this.transactions = transactions;
    }

    void tickEnd(long now) {
        firstAnswerWithoutTick = -1;
        if (lastTick < 0 || now < graceUntil) {
            lastTick = now;
            balance = 0;
            return;
        }
        balance += TICK_MILLIS - (now - lastTick) * CLOCK_TOLERANCE;
        lastTick = now;
        long proven = transactions.answeredSendTime() == 0 ? 0 : now - transactions.answeredSendTime();
        double floor = -(Math.max(0, proven) + FLOOR_LEEWAY_MILLIS);
        balance = Math.max(balance, floor);
        if (balance > MAX_BALANCE_MILLIS) {
            double ahead = balance;
            balance = 0;
            if (config.active(Check.TIMER)) {
                flagger.flag(Check.TIMER, 1, () -> Math.round(ahead) + " ms ahead");
            }
        }
    }

    /** The client answered one of our pings. */
    void answered(long now) {
        if (lastTick < 0 || now < graceUntil) {
            return;
        }
        if (firstAnswerWithoutTick < 0) {
            firstAnswerWithoutTick = now;
        } else if (now - firstAnswerWithoutTick >= BLINK_MILLIS) {
            long held = now - firstAnswerWithoutTick;
            firstAnswerWithoutTick = -1;
            if (config.active(Check.BLINK)) {
                flagger.flag(Check.BLINK, 1, () -> "no tick for " + held + " ms while answering pings");
            }
        }
    }

    /** Respawns, world changes and teleports reload the world on the client; its ticks are uneven for a moment. */
    void grace(long now, long millis) {
        graceUntil = Math.max(graceUntil, now + millis);
        firstAnswerWithoutTick = -1;
    }
}
