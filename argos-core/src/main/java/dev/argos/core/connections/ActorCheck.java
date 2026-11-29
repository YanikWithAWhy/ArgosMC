package dev.argos.core.connections;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.players.KnownPlayer;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.staff.Permission;
import dev.argos.core.staff.StaffAlerts;
import dev.argos.protocol.rpc.ErrorCodes;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * A game server speaks only for players who are on it. Requests name the player behind them, a staff member's
 * {@code actor} or a {@code reporter}, and a compromised game server holds a valid token: without this check it could
 * punish, revoke or confirm logins in anyone's name. Where players are comes from the proxy, which sees every switch,
 * so a game server cannot place anyone on itself; the proxy and a standalone server check logins and are trusted for
 * their own players.
 *
 * <p>Game servers are matched by name: a game server has to be registered in Argos under the name the proxy gives it.
 * The proxy reports a switch within about a second, so a command typed right after switching waits briefly for it.
 */
@Component
public class ActorCheck {

    private static final Logger log = LoggerFactory.getLogger(ActorCheck.class);
    /** The fields of a request that name the player it is for. */
    private static final List<String> FIELDS = List.of("actor", "reporter");
    /** How long a request waits for the proxy to report a switch that may still be on its way. */
    static final Duration CATCH_UP = Duration.ofSeconds(3);
    private static final Duration POLL = Duration.ofMillis(100);
    /** Managers hear about a server at most this often, however many requests it sends. */
    private static final Duration ALERT_EVERY = Duration.ofMinutes(10);

    private final OnlinePlayers online;
    private final PlayerDirectory players;
    private final AuditLog audit;
    private final StaffAlerts alerts;
    private final Map<String, Instant> lastAlert = new ConcurrentHashMap<>();

    ActorCheck(OnlinePlayers online, PlayerDirectory players, AuditLog audit, StaffAlerts alerts) {
        this.online = online;
        this.players = players;
        this.audit = audit;
        this.alerts = alerts;
    }

    /** @throws RequestException when the request names a player the server may not speak for */
    void verify(Connection connection, String action, JsonObject payload) {
        if (payload == null) {
            return;
        }
        for (String field : FIELDS) {
            JsonElement value = payload.get(field);
            if (value == null || !value.isJsonPrimitive()) {
                continue;
            }
            UUID player;
            try {
                player = UUID.fromString(value.getAsString());
            } catch (IllegalArgumentException e) {
                throw new RequestException(ErrorCodes.INVALID_REQUEST, "'" + field + "' is not a player id");
            }
            check(connection, action, field, player);
        }
    }

    private void check(Connection connection, String action, String field, UUID player) {
        if (connection.hello().handlesLogins()) {
            if (!awaitUntil(() -> online.isOnline(player))) {
                throw new RequestException(ErrorCodes.UNAVAILABLE, "Argos does not see you online yet. Try again in "
                        + "a moment.");
            }
            return;
        }
        String here = connection.server().name();
        if (awaitUntil(() -> online.serverOf(player).filter(here::equalsIgnoreCase).isPresent())) {
            return;
        }
        Optional<String> there = online.serverOf(player);
        if (there.isEmpty()) {
            throw new RequestException(ErrorCodes.UNAVAILABLE, "Argos does not know yet which server you are on. Try "
                    + "again in a moment.");
        }
        refuse(connection, action, field, player, here, there.get());
    }

    /** A game server spoke for someone the proxy sees elsewhere: a wrong server name, or a server that lies. */
    private void refuse(Connection connection, String action, String field, UUID player, String here, String there) {
        String name = players.find(player).map(KnownPlayer::name).orElse(player.toString());
        log.warn("Refused {} from the server '{}' for {}, whom the proxy sees on '{}'", action, here, name, there);
        JsonObject details = new JsonObject();
        details.addProperty("server", here);
        details.addProperty("action", action);
        details.addProperty("field", field);
        details.addProperty("seenOn", there);
        audit.record(null, "server_actor_refused", player, details);
        Instant now = Instant.now();
        Instant last = lastAlert.get(here);
        if (last == null || last.isBefore(now.minus(ALERT_EVERY))) {
            lastAlert.put(here, now);
            alerts.send(Permission.STAFF_MANAGE, "alert.actor-refused", List.of(here, name, there), null);
        }
        throw new RequestException(ErrorCodes.NO_PERMISSION, "Argos sees you on the server '" + there + "', not on '"
                + here + "'. If they are the same server, its name in Argos has to be the one the proxy gives it.");
    }

    private static boolean awaitUntil(BooleanSupplier condition) {
        long deadline = System.nanoTime() + CATCH_UP.toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                return false;
            }
            try {
                Thread.sleep(POLL);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return condition.getAsBoolean();
            }
        }
        return true;
    }
}
