package dev.argos.agent.anticheat;

/**
 * Lag compensation: the server sends a ping with every tick and the client answers in order. Once the answer to a
 * ping arrives, the client has seen everything the server sent before that ping. Checks use this to judge a player
 * by the world as their client knew it, not as the server knows it now.
 *
 * <p>Pings carry ids from a range of their own, so answers to pings of the server or of other plugins pass
 * untouched. Thread-safe: pings are sent from the main thread, answers arrive on the player's packet thread.
 */
public final class Transactions {

    /** "AR" in the high bits; Grim and the server use small or negative ids. */
    static final int ID_BASE = 0x4152_0000;
    private static final int SLOTS = 1 << 12;

    private final long[] sendTimes = new long[SLOTS];
    private final long[] ticks = new long[SLOTS];
    private final long[] sequences = new long[SLOTS];
    private long nextSequence = 1;
    private long encodedSequence;
    private long ackedSequence;
    private long ackedSendTime;
    private long ackedTick = -1;
    private int ping = -1;

    /**
     * Registers the next ping; send it right away.
     *
     * @param tick the server tick whose world state the ping follows
     * @return its id
     */
    public synchronized int next(long now, long tick) {
        long sequence = nextSequence++;
        int slot = (int) (sequence & (SLOTS - 1));
        sendTimes[slot] = now;
        ticks[slot] = tick;
        sequences[slot] = sequence;
        return ID_BASE + slot;
    }

    public static boolean isOurs(int id) {
        return id >= ID_BASE && id < ID_BASE + SLOTS;
    }

    /** One of our pings left the server, in the order the client will see it. */
    public synchronized void encoded(int id) {
        if (isOurs(id)) {
            encodedSequence = Math.max(encodedSequence, sequences[id - ID_BASE]);
        }
    }

    /** The client answered one of our pings. */
    public synchronized void answered(int id, long now) {
        if (!isOurs(id)) {
            return;
        }
        int slot = id - ID_BASE;
        long sequence = sequences[slot];
        if (sequence <= ackedSequence) {
            return;
        }
        ackedSequence = sequence;
        ackedSendTime = sendTimes[slot];
        ackedTick = ticks[slot];
        ping = (int) Math.max(0, now - sendTimes[slot]);
    }

    /**
     * The ping that will be sent next in the client's order; once it is answered, the client has seen what the server
     * sent until now.
     */
    public synchronized long nextEncoded() {
        return encodedSequence + 1;
    }

    /** Whether the client has answered the ping with this sequence number, or a later one. */
    public synchronized boolean answeredSince(long sequence) {
        return ackedSequence >= sequence;
    }

    /** When the latest answered ping was sent; 0 before the first answer. */
    public synchronized long answeredSendTime() {
        return ackedSendTime;
    }

    /** The server tick of the latest answered ping; -1 before the first answer. */
    public synchronized long answeredTick() {
        return ackedTick;
    }

    /** Round trip of the latest answered ping in milliseconds; -1 before the first answer. */
    public synchronized int ping() {
        return ping;
    }
}
