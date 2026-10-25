package dev.argos.agent.anticheat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Where every player's hitbox was in the last two seconds of server ticks, so a hit can be judged against the
 * positions the attacker's client could have shown. Written by the main thread, read by packet threads.
 */
public final class TargetHistory {

    private static final int TICKS = 40;

    /** A hitbox in world coordinates. */
    public record Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {

        Box grow(double amount) {
            return new Box(minX - amount, minY - amount, minZ - amount, maxX + amount, maxY + amount, maxZ + amount);
        }
    }

    private final long[] ticks = new long[TICKS];
    @SuppressWarnings("unchecked")
    private final Map<Integer, Box>[] boxes = new Map[TICKS];

    public TargetHistory() {
        java.util.Arrays.fill(ticks, -1);
    }

    /** @param boxes by entity id */
    public synchronized void record(long tick, Map<Integer, Box> boxes) {
        int slot = (int) Math.floorMod(tick, TICKS);
        ticks[slot] = tick;
        this.boxes[slot] = new HashMap<>(boxes);
    }

    /** The entity's hitboxes from these ticks, both included; empty if it was not tracked. */
    public synchronized List<Box> between(int entityId, long fromTick, long toTick) {
        List<Box> found = new ArrayList<>();
        for (long tick = Math.max(0, fromTick); tick <= toTick; tick++) {
            int slot = (int) Math.floorMod(tick, TICKS);
            if (ticks[slot] == tick && boxes[slot] != null) {
                Box box = boxes[slot].get(entityId);
                if (box != null) {
                    found.add(box);
                }
            }
        }
        return found;
    }
}
