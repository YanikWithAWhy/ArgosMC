package dev.argos.core.console.api;

import com.google.gson.JsonObject;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.auth.ConsoleAuth.ConsoleUser;
import dev.argos.core.staff.Permission;
import dev.argos.protocol.rpc.ErrorCodes;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * What happened on a server around a moment: everyone's chat, commands, joins, deaths, flags and reports. It puts a
 * report or a flag into its context, so staff see who started an argument or who else was there.
 */
@RestController
@RequestMapping("/api/context")
class ContextController {

    static final int MAX_MINUTES = 30;

    private final ActivityQueries activity;
    private final AuditLog audit;
    private final Access access;

    ContextController(ActivityQueries activity, AuditLog audit, Access access) {
        this.activity = activity;
        this.audit = audit;
        this.access = access;
    }

    /**
     * @param minutes how far before and after; 5 if left out, at most {@value #MAX_MINUTES}
     * @param player whose entry the context was opened from, for the audit log
     */
    @GetMapping
    Views.Context context(ConsoleUser user, @RequestParam String server, @RequestParam Instant at,
            @RequestParam(required = false) Integer minutes, @RequestParam(required = false) UUID player) {
        access.require(user, Permission.PLAYERS_MOMENT);
        long serverId = activity.serverId(server)
                .orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "There is no server called " + server));
        Duration window = Duration.ofMinutes(Math.clamp(minutes == null ? 5 : minutes, 1, MAX_MINUTES));
        JsonObject details = new JsonObject();
        details.addProperty("server", server);
        details.addProperty("at", at.toString());
        audit.record(user.id(), "view_context", player, details);
        Views.Context context = activity.context(serverId, server, at, at.minus(window), at.plus(window));
        if (Readable.flags(user)) {
            return context;
        }
        return new Views.Context(context.server(), context.at(), context.from(), context.to(), context.present(),
                context.entries().stream().filter(entry -> !entry.kind().equals("flag")).toList(), context.truncated());
    }
}
