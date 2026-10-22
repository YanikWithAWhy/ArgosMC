package dev.argos.core.risk;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Players whose score has to be worked out again because something happened: a flag, a report, a punishment.
 * Collected here and scored in one go every few seconds, so a burst of flags costs one calculation.
 */
@Component
public class RiskQueue {

    private final Set<UUID> pending = ConcurrentHashMap.newKeySet();

    public void mark(UUID player) {
        if (player != null) {
            pending.add(player);
        }
    }

    /** Takes all pending players out of the queue. */
    public Set<UUID> drain() {
        Set<UUID> drained = ConcurrentHashMap.newKeySet();
        for (UUID player : pending) {
            if (pending.remove(player)) {
                drained.add(player);
            }
        }
        return drained;
    }
}
