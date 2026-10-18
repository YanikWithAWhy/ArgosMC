package dev.argos.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The last chat lines of every player online, kept in memory as evidence for reports. */
final class ChatHistory {

    private static final int LINES_PER_PLAYER = 15;

    private final Map<UUID, Deque<JsonObject>> lines = new ConcurrentHashMap<>();

    void add(UUID playerId, String message) {
        JsonObject line = new JsonObject();
        line.addProperty("time", System.currentTimeMillis());
        line.addProperty("message", message);
        Deque<JsonObject> history = lines.computeIfAbsent(playerId, id -> new ArrayDeque<>());
        synchronized (history) {
            history.addLast(line);
            if (history.size() > LINES_PER_PLAYER) {
                history.removeFirst();
            }
        }
    }

    JsonArray recent(UUID playerId) {
        JsonArray result = new JsonArray();
        Deque<JsonObject> history = lines.get(playerId);
        if (history != null) {
            synchronized (history) {
                history.forEach(result::add);
            }
        }
        return result;
    }

    void forget(UUID playerId) {
        lines.remove(playerId);
    }
}
