package dev.argos.core.console.api;

import com.fasterxml.jackson.annotation.JsonRawValue;
import com.google.gson.JsonObject;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.blackbox.BlackboxStore;
import dev.argos.core.blackbox.ReplayStatus;
import dev.argos.core.connections.ConnectionRegistry;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.staff.Permission;
import dev.argos.protocol.ServerRole;
import dev.argos.protocol.rpc.BlackboxReplay;
import dev.argos.protocol.rpc.BlackboxReplayStart;
import dev.argos.protocol.rpc.ErrorCodes;
import dev.argos.protocol.rpc.Topics;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Blackbox recordings: the minute before a flag or a report, for the case and the player file. */
@RestController
@RequestMapping("/api")
class BlackboxController {

    private final BlackboxStore blackbox;
    private final Access access;
    private final OnlinePlayers online;
    private final ConnectionRegistry connections;
    private final AuditLog audit;
    private final ReplayStatus replayStatus;

    BlackboxController(BlackboxStore blackbox, Access access, OnlinePlayers online, ConnectionRegistry connections,
            AuditLog audit, ReplayStatus replayStatus) {
        this.blackbox = blackbox;
        this.access = access;
        this.online = online;
        this.connections = connections;
        this.audit = audit;
        this.replayStatus = replayStatus;
    }

    record RecordingView(long id, Views.PlayerRef player, Instant at, String server, String trigger, String detail,
            @JsonRawValue String data) {
    }

    /** @param from oldest recording to list; two weeks back if left out */
    @GetMapping("/players/{id}/blackbox")
    List<BlackboxStore.Summary> list(ConsoleUser user, @PathVariable UUID id, @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        access.require(user, Permission.CASES_VIEW);
        Instant end = to == null ? Instant.now() : to;
        return blackbox.of(id, from == null ? end.minus(Duration.ofDays(14)) : from, end).stream()
                .map(summary -> Readable.recording(user, summary)).toList();
    }

    @GetMapping("/blackbox/{id}")
    RecordingView recording(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.CASES_VIEW);
        BlackboxStore.Recording recording = blackbox.find(id).orElseThrow(() -> new RequestException(
                ErrorCodes.NOT_FOUND, "There is no such recording"));
        if ("flag".equals(recording.trigger())) {
            // Its hits name the checks that flagged.
            access.require(user, Permission.FLAGS_VIEW);
        }
        return new RecordingView(recording.id(), new Views.PlayerRef(recording.player(), recording.playerName()),
                recording.at(), recording.server(), recording.trigger(), recording.detail(), recording.data());
    }

    /** What the Console shows next to the button: none, preparing with its progress, ready, watching or failed. */
    record ReplayView(String state, double progress, String server, String message) {

        static ReplayView of(ReplayStatus.Status status) {
            return new ReplayView(status.state(), status.progress(), status.server(), status.message());
        }
    }

    /**
     * Sends the recording to the server the staff member is on, which prepares it: unpacks it, makes the replay
     * world and the terrain around the start. {@link #status} tells how far it is; {@link #watch} starts it.
     */
    @PostMapping("/blackbox/{id}/prepare")
    ReplayView prepare(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.BLACKBOX_WATCH);
        BlackboxStore.Replay replay = blackbox.replay(id).orElseThrow(() -> new RequestException(
                ErrorCodes.NOT_FOUND, "This recording cannot be watched in game"));
        String server = serverOf(user);
        connections.push(connection -> agentOf(connection, server), Topics.BLACKBOX_REPLAY,
                new BlackboxReplay(user.id(), replay.id(), replay.player(), replay.playerName(), replay.trigger(),
                        replay.detail(), replay.at().toEpochMilli(), replay.server(),
                        Base64.getEncoder().encodeToString(replay.packed())));
        replayStatus.requested(user.id(), replay.id(), server);
        return ReplayView.of(replayStatus.of(user.id(), replay.id()).orElseThrow());
    }

    @GetMapping("/blackbox/{id}/replay")
    ReplayView status(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.CASES_VIEW);
        return replayStatus.of(user.id(), id).map(ReplayView::of).orElse(new ReplayView("none", 0, null, null));
    }

    /** Takes the staff member into the prepared replay, on the server it was prepared on. */
    @PostMapping("/blackbox/{id}/watch")
    ReplayView watch(ConsoleUser user, @PathVariable long id) {
        access.require(user, Permission.BLACKBOX_WATCH);
        ReplayStatus.Status status = replayStatus.of(user.id(), id)
                .filter(found -> found.state().equals(ReplayStatus.READY) || found.state().equals(ReplayStatus.WATCHING))
                .orElseThrow(() -> new RequestException(ErrorCodes.INVALID_REQUEST,
                        "Prepare the replay first, then watch it"));
        String server = serverOf(user);
        if (!server.equals(status.server())) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "The replay was prepared on " + status.server()
                    + ", but you are on " + server + " now. Go back there, or prepare it again here.");
        }
        connections.push(connection -> agentOf(connection, server), Topics.BLACKBOX_REPLAY_START,
                new BlackboxReplayStart(user.id(), id));
        replayStatus.watching(user.id());
        BlackboxStore.Recording recording = blackbox.find(id).orElseThrow(() -> new RequestException(
                ErrorCodes.NOT_FOUND, "There is no such recording"));
        JsonObject details = new JsonObject();
        details.addProperty("recording", id);
        details.addProperty("server", server);
        audit.record(user.id(), "blackbox_watched", recording.player(), details);
        return ReplayView.of(replayStatus.of(user.id(), id).orElseThrow());
    }

    /** The server the staff member is on, where Argos must be connected. */
    private String serverOf(ConsoleUser user) {
        String server = online.serverOf(user.id()).orElseThrow(() -> new RequestException(
                ErrorCodes.UNAVAILABLE, "You are not on the network. Join it in game, then try again."));
        if (connections.open().stream().noneMatch(connection -> agentOf(connection, server))) {
            throw new RequestException(ErrorCodes.UNAVAILABLE, "Argos is not connected on " + server
                    + ", where you are. Go to another server of the network, then try again.");
        }
        return server;
    }

    private static boolean agentOf(dev.argos.core.connections.Connection connection, String server) {
        return connection.hello().role() == ServerRole.AGENT && connection.server().name().equals(server);
    }
}
