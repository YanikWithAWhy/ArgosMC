package dev.argos.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.common.Events;
import dev.argos.protocol.Event;
import dev.argos.protocol.EventTypes;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Folds the items a player drops over a few seconds into one event, so emptying an inventory is one line in the
 * timeline, not forty.
 */
final class DropCollector {

    static final long WINDOW_MILLIS = 5_000;
    /** Item types per event; whatever comes after is only counted. */
    static final int MAX_TYPES = 16;

    private static final class Drops {
        final String playerName;
        final long firstAt;
        final Map<String, Integer> items = new TreeMap<>();
        String world;
        int x;
        int y;
        int z;

        Drops(String playerName, long firstAt) {
            this.playerName = playerName;
            this.firstAt = firstAt;
        }
    }

    private final Map<UUID, Drops> drops = new ConcurrentHashMap<>();
    private final Consumer<Event> sink;

    DropCollector(Consumer<Event> sink) {
        this.sink = sink;
    }

    /** @param item the material, e.g. {@code diamond_sword} */
    void record(UUID playerId, String playerName, String item, int amount, String world, int x, int y, int z, long now) {
        if (playerId == null || item == null || amount <= 0) {
            return;
        }
        drops.compute(playerId, (ignored, current) -> {
            Drops pending = current == null ? new Drops(playerName, now) : current;
            pending.items.merge(item, amount, Integer::sum);
            pending.world = world;
            pending.x = x;
            pending.y = y;
            pending.z = z;
            return pending;
        });
    }

    /** Sends what was collected for longer than the window. */
    void flushDue(long now) {
        for (UUID playerId : drops.keySet()) {
            Drops pending = drops.get(playerId);
            if (pending != null && now - pending.firstAt >= WINDOW_MILLIS) {
                flush(playerId);
            }
        }
    }

    void flush(UUID playerId) {
        Drops pending = drops.remove(playerId);
        if (pending == null) {
            return;
        }
        JsonArray items = new JsonArray();
        int total = 0;
        for (Map.Entry<String, Integer> entry : pending.items.entrySet()) {
            total += entry.getValue();
            if (items.size() < MAX_TYPES) {
                JsonObject item = new JsonObject();
                item.addProperty("type", entry.getKey());
                item.addProperty("amount", entry.getValue());
                items.add(item);
            }
        }
        JsonObject data = new JsonObject();
        data.add("items", items);
        data.addProperty("total", total);
        if (pending.world != null) {
            data.addProperty("world", pending.world);
            data.addProperty("x", pending.x);
            data.addProperty("y", pending.y);
            data.addProperty("z", pending.z);
        }
        sink.accept(Events.player(EventTypes.ITEM_DROP, pending.firstAt, playerId, pending.playerName, data));
    }

    void flushAll() {
        drops.keySet().forEach(this::flush);
    }
}
