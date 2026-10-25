package dev.argos.agent.anticheat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Simulates a client and a server: the server pings every 50 ms, the client ticks at its own rate and answers the
 * pings it has received. {@code latency} is the one-way delay.
 */
class TimerCheckTest {

    private final Recorder flags = new Recorder();
    private final Transactions transactions = new Transactions();
    private final TimerCheck timer = new TimerCheck(flags, CheckConfig.defaults(), transactions);

    /** Ping sent at this time; the client answers it with its next tick. */
    private void ping(long sentAt, long answeredAt) {
        int id = transactions.next(sentAt, sentAt / 50);
        transactions.encoded(id);
        transactions.answered(id, answeredAt);
        timer.answered(answeredAt);
    }

    /** A normal client: 20 ticks per second, each tick answering the ping of 50 ms before plus latency. */
    private long play(long from, long millis, long tickMillis, long latency) {
        long now = from;
        for (; now < from + millis; now += tickMillis) {
            ping(now - latency, now);
            timer.tickEnd(now);
        }
        return now;
    }

    @Test
    void aNormalClientIsNotFlagged() {
        play(0, 60_000, 50, 40);

        assertTrue(flags.checks.isEmpty(), flags.details.toString());
    }

    @Test
    void aClientRunningTenPercentFastIsFlagged() {
        long now = play(0, 5_000, 50, 40);
        play(now, 30_000, 45, 40);

        assertTrue(flags.count(Check.TIMER) >= 1);
    }

    @Test
    void aStalledConnectionDeliveringABurstIsNotFlagged() {
        long now = play(0, 5_000, 50, 40);
        // Nothing arrives for 3 seconds, then all 60 ticks and their answers arrive within 30 ms.
        long burst = now + 3_000;
        for (int i = 0; i < 60; i++) {
            ping(now + i * 50L, burst + i / 2);
            timer.tickEnd(burst + i / 2);
        }
        play(burst + 50, 5_000, 50, 40);

        assertTrue(flags.checks.isEmpty(), flags.details.toString());
    }

    @Test
    void aFrozenClientCatchingUpTenTicksIsNotFlagged() {
        long now = play(0, 5_000, 50, 40);
        // The client freezes for 2 seconds, answers all pings at once, then runs 10 ticks in a row.
        long after = now + 2_000;
        for (long sent = now; sent < after; sent += 50) {
            ping(sent, after);
        }
        for (int i = 0; i < 10; i++) {
            timer.tickEnd(after + i);
        }
        play(after + 50, 5_000, 50, 40);

        assertTrue(flags.checks.isEmpty(), flags.details.toString());
    }

    @Test
    void holdingMovementWhileAnsweringIsBlink() {
        long now = play(0, 5_000, 50, 40);
        // Answers keep coming for 1.5 s, ticks do not; then the held ticks arrive at once.
        for (long t = now; t < now + 1_500; t += 50) {
            ping(t - 40, t);
        }
        for (int i = 0; i < 30; i++) {
            timer.tickEnd(now + 1_500 + i);
        }

        assertEquals(1, flags.count(Check.BLINK));
        assertTrue(flags.count(Check.TIMER) >= 1, "the released ticks are more than the time allows");
    }

    @Test
    void aRespawnGivesGrace() {
        long now = play(0, 5_000, 50, 40);
        timer.grace(now, 5_000);
        for (int i = 0; i < 40; i++) {
            timer.tickEnd(now + i);
        }

        assertTrue(flags.checks.isEmpty());
    }
}
