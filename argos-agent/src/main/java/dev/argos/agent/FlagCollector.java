package dev.argos.agent;

import com.google.gson.JsonObject;
import dev.argos.common.Events;
import dev.argos.protocol.Event;
import dev.argos.protocol.EventTypes;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Folds anticheat flags per player and check over a minute, so a burst of hundreds of flags reaches the Core as
 * one event. Thread-safe: anticheats report from their packet threads.
 */
final class FlagCollector {

    static final long WINDOW_MILLIS = 60_000;
    static final int MAX_VERBOSE_LENGTH = 256;
    /** Details are taken from the first flag and then from every n-th, since building them costs the anticheat time. */
    static final int VERBOSE_SAMPLE = 8;
    private static final int MAX_NAME_LENGTH = 64;

    private record Key(UUID playerId, String source, String check) {
    }

    /** Only changed inside the map's compute, and read after remove, which makes it visible to the flushing thread. */
    private static final class Cluster {
        final String playerName;
        final long firstAt;
        int count;
        double violations;
        String verbose;
        Integer ping;
        boolean experimental;
        boolean silent;

        Cluster(String playerName, long firstAt) {
            this.playerName = playerName;
            this.firstAt = firstAt;
        }
    }

    /** Told of the first flag of a check and player in a cluster, from checks not in silent mode. */
    interface FirstFlag {
        void flagged(UUID playerId, String source, String check);
    }

    private final Map<Key, Cluster> clusters = new ConcurrentHashMap<>();
    private final Consumer<Event> sink;
    private volatile FirstFlag firstFlag = (playerId, source, check) -> {
    };
    private volatile FirstFlag anyFirstFlag = (playerId, source, check) -> {
    };

    FlagCollector(Consumer<Event> sink) {
        this.sink = sink;
    }

    void onFirstFlag(FirstFlag listener) {
        firstFlag = listener;
    }

    /** Like {@link #onFirstFlag}, but for silent checks too: their flags are worth a look as well. */
    void onAnyFirstFlag(FirstFlag listener) {
        anyFirstFlag = listener;
    }

    /**
     * @param verbose details of the flag, asked for only when they are kept
     * @param ping milliseconds, {@code null} if unknown
     */
    void record(UUID playerId, String playerName, String source, String check, double violations,
            Supplier<String> verbose, Integer ping, boolean experimental, long now) {
        record(playerId, playerName, source, check, violations, verbose, ping, experimental, false, now);
    }

    /** @param silent from a check in silent mode: stored by the Core, but it counts for nothing yet */
    void record(UUID playerId, String playerName, String source, String check, double violations,
            Supplier<String> verbose, Integer ping, boolean experimental, boolean silent, long now) {
        if (playerId == null || source == null || source.isBlank() || check == null || check.isBlank()) {
            return;
        }
        Key key = new Key(playerId, shorten(source.strip(), MAX_NAME_LENGTH), shorten(check.strip(), MAX_NAME_LENGTH));
        boolean[] first = new boolean[1];
        clusters.compute(key, (ignored, cluster) -> {
            first[0] = cluster == null;
            Cluster current = cluster == null ? new Cluster(playerName, now) : cluster;
            current.count++;
            if (Double.isFinite(violations)) {
                current.violations = Math.max(current.violations, violations);
            }
            if (verbose != null && (current.verbose == null || current.count % VERBOSE_SAMPLE == 0)) {
                String text = verbose.get();
                if (text != null && !text.isBlank()) {
                    current.verbose = shorten(text.strip(), MAX_VERBOSE_LENGTH);
                }
            }
            if (ping != null && ping >= 0) {
                current.ping = ping;
            }
            current.experimental |= experimental;
            current.silent |= silent;
            return current;
        });
        if (first[0]) {
            anyFirstFlag.flagged(playerId, key.source(), key.check());
            if (!silent) {
                firstFlag.flagged(playerId, key.source(), key.check());
            }
        }
    }

    /** Sends every cluster whose minute is over. */
    void flushDue(long now) {
        flush(entry -> now - entry.getValue().firstAt >= WINDOW_MILLIS);
    }

    /** Sends what was collected for the player, e.g. when they leave. */
    void flush(UUID playerId) {
        flush(entry -> entry.getKey().playerId().equals(playerId));
    }

    void flushAll() {
        flush(entry -> true);
    }

    int pending() {
        return clusters.size();
    }

    private void flush(Predicate<Map.Entry<Key, Cluster>> due) {
        for (Map.Entry<Key, Cluster> entry : clusters.entrySet()) {
            if (due.test(entry) && clusters.remove(entry.getKey(), entry.getValue())) {
                sink.accept(event(entry.getKey(), entry.getValue()));
            }
        }
    }

    private static Event event(Key key, Cluster cluster) {
        JsonObject data = new JsonObject();
        data.addProperty("source", key.source());
        data.addProperty("check", key.check());
        data.addProperty("count", cluster.count);
        data.addProperty("violations", cluster.violations);
        if (cluster.verbose != null) {
            data.addProperty("verbose", cluster.verbose);
        }
        if (cluster.ping != null) {
            data.addProperty("ping", cluster.ping);
        }
        if (cluster.experimental) {
            data.addProperty("experimental", true);
        }
        if (cluster.silent) {
            data.addProperty("silent", true);
        }
        return Events.player(EventTypes.FLAG, cluster.firstAt, key.playerId(), cluster.playerName, data);
    }

    private static String shorten(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }
}
