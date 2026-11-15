package dev.argos.core.status;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * How many events each server sent, per minute over the last hour, for the status page. Kept in memory only; a
 * restart of the Core starts over. Prometheus gets the running total per server as {@code argos_events_received}.
 */
@Component
public class EventStats {

    public static final int MINUTES = 60;

    /** One server's counts: a ring of minutes, each slot remembering which minute it holds. */
    private static final class Counts {
        final long[] minute = new long[MINUTES];
        final int[] count = new int[MINUTES];
        volatile Instant lastAt;

        synchronized void add(long now, int events) {
            int slot = (int) (now % MINUTES);
            if (minute[slot] != now) {
                minute[slot] = now;
                count[slot] = 0;
            }
            count[slot] += events;
        }

        /** Oldest first, ending with the current minute. */
        synchronized int[] lastHour(long now) {
            int[] result = new int[MINUTES];
            for (int back = 0; back < MINUTES; back++) {
                long wanted = now - back;
                int slot = (int) (wanted % MINUTES);
                result[MINUTES - 1 - back] = minute[slot] == wanted ? count[slot] : 0;
            }
            return result;
        }
    }

    private final Map<Long, Counts> servers = new ConcurrentHashMap<>();
    private final Map<String, Counter> counters = new ConcurrentHashMap<>();
    private final MeterRegistry registry;

    EventStats(MeterRegistry registry) {
        this.registry = registry;
    }

    public void received(long serverId, String serverName, int events, Instant at) {
        Counts counts = servers.computeIfAbsent(serverId, ignored -> new Counts());
        counts.add(at.getEpochSecond() / 60, events);
        counts.lastAt = at;
        counters.computeIfAbsent(serverName, name -> Counter.builder("argos.events.received")
                .description("Events the servers sent to the Core")
                .tag("server", name)
                .register(registry))
                .increment(events);
    }

    /** Events per minute over the last hour, oldest first; zeros for a server that sent none. */
    public int[] lastHour(long serverId, Instant now) {
        Counts counts = servers.get(serverId);
        return counts == null ? new int[MINUTES] : counts.lastHour(now.getEpochSecond() / 60);
    }

    /** When the server's last batch arrived since the Core started, or {@code null}. */
    public Instant lastAt(long serverId) {
        Counts counts = servers.get(serverId);
        return counts == null ? null : counts.lastAt;
    }
}
