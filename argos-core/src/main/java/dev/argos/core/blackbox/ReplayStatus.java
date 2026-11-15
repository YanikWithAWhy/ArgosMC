package dev.argos.core.blackbox;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * How far the replay a staff member asked for got on their server: preparing with its progress, ready to watch,
 * being watched, or failed with the reason. One replay per staff member, in memory only; the Console asks for it
 * while it shows a progress bar.
 */
@Component
public class ReplayStatus {

    public static final String PREPARING = "preparing";
    public static final String READY = "ready";
    public static final String WATCHING = "watching";
    public static final String FAILED = "failed";
    private static final Set<String> STATES = Set.of(PREPARING, READY, WATCHING, FAILED);
    /** A server that says nothing for this long while preparing is taken to have given up. */
    static final Duration SILENCE = Duration.ofSeconds(90);

    /** @param progress 0 to 1 while preparing */
    public record Status(long recording, String server, String state, double progress, String message,
            Instant updated) {
    }

    private final Map<UUID, Status> byViewer = new ConcurrentHashMap<>();

    /** The Core sent the recording to the viewer's server. */
    public void requested(UUID viewer, long recording, String server) {
        byViewer.put(viewer, new Status(recording, server, PREPARING, 0, null, Instant.now()));
    }

    public void watching(UUID viewer) {
        byViewer.computeIfPresent(viewer, (ignored, status) -> new Status(status.recording(), status.server(),
                WATCHING, 1, null, Instant.now()));
    }

    /** What the Agent of {@code server} says; only about the replay that was sent to it. */
    public void reported(UUID viewer, String server, JsonObject data) {
        JsonElement recording = data.get("recording");
        JsonElement state = data.get("state");
        if (recording == null || !recording.isJsonPrimitive() || state == null || !state.isJsonPrimitive()
                || !STATES.contains(state.getAsString())) {
            return;
        }
        double progress = data.has("progress") && data.get("progress").isJsonPrimitive()
                ? Math.clamp(data.get("progress").getAsDouble(), 0, 1) : 0;
        String message = data.has("message") && data.get("message").isJsonPrimitive()
                ? limit(data.get("message").getAsString()) : null;
        byViewer.computeIfPresent(viewer, (ignored, status) -> status.server().equals(server)
                && status.recording() == recording.getAsLong()
                ? new Status(status.recording(), server, state.getAsString(), progress, message, Instant.now())
                : status);
    }

    /** The viewer's replay of this recording, if they asked for one. */
    public Optional<Status> of(UUID viewer, long recording) {
        Status status = byViewer.get(viewer);
        if (status == null || status.recording() != recording) {
            return Optional.empty();
        }
        if (status.state().equals(PREPARING) && status.updated().isBefore(Instant.now().minus(SILENCE))) {
            return Optional.of(new Status(recording, status.server(), FAILED, 0,
                    status.server() + " did not answer. Try again.", status.updated()));
        }
        return Optional.of(status);
    }

    private static String limit(String message) {
        return message.length() > 200 ? message.substring(0, 200) : message;
    }
}
