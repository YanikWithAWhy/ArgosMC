package dev.argos.core.ingest;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.argos.core.blackbox.BlackboxStore;
import dev.argos.core.blackbox.ReplayStatus;
import dev.argos.core.connections.Connection;
import dev.argos.core.console.auth.ConsoleAuth;
import dev.argos.core.flags.AnticheatActions;
import dev.argos.core.flags.FlagIngest;
import dev.argos.core.ip.IpHashKey;
import dev.argos.core.ip.IpHashRepository;
import dev.argos.core.ip.IpInfo;
import dev.argos.core.panoptes.Panoptes;
import dev.argos.core.ip.IpIntelligence;
import dev.argos.core.players.AltLinks;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.players.PlayerNotices;
import dev.argos.core.players.PlayerDirectory;
import dev.argos.core.players.SessionRepository;
import dev.argos.core.risk.RiskQueue;
import dev.argos.core.staff.RoleSync;
import dev.argos.protocol.Event;
import dev.argos.protocol.EventTypes;
import java.net.InetAddress;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores incoming events and keeps players, sessions and IP hashes up to date. This is the only place an IP
 * address passes through: it is hashed and looked up, then dropped before anything is written.
 */
@Service
public class EventIngestor {

    private static final Logger log = LoggerFactory.getLogger(EventIngestor.class);

    private final EventStore store;
    private final PlayerDirectory players;
    private final SessionRepository sessions;
    private final OnlinePlayers online;
    private final IpHashKey ipHashKey;
    private final IpHashRepository ipHashes;
    private final IpIntelligence ipIntelligence;
    private final FlagIngest flags;
    private final RiskQueue risk;
    private final ConsoleAuth console;
    private final AnticheatActions anticheatActions;
    private final BlackboxStore blackbox;
    private final ReplayStatus replayStatus;
    private final RoleSync roleSync;
    private final Panoptes panoptes;
    private final PlayerNotices notices;
    private final AltLinks altLinks;

    EventIngestor(EventStore store, PlayerDirectory players, SessionRepository sessions, OnlinePlayers online,
            IpHashKey ipHashKey, IpHashRepository ipHashes, IpIntelligence ipIntelligence, FlagIngest flags,
            RiskQueue risk, ConsoleAuth console, AnticheatActions anticheatActions, RoleSync roleSync,
            Panoptes panoptes, BlackboxStore blackbox, ReplayStatus replayStatus, PlayerNotices notices,
            AltLinks altLinks) {
        this.notices = notices;
        this.altLinks = altLinks;
        this.blackbox = blackbox;
        this.replayStatus = replayStatus;
        this.roleSync = roleSync;
        this.panoptes = panoptes;
        this.store = store;
        this.players = players;
        this.sessions = sessions;
        this.online = online;
        this.ipHashKey = ipHashKey;
        this.ipHashes = ipHashes;
        this.ipIntelligence = ipIntelligence;
        this.flags = flags;
        this.risk = risk;
        this.console = console;
        this.anticheatActions = anticheatActions;
    }

    @Transactional
    public void ingest(Connection connection, List<Event> events) {
        touchPlayers(events);
        List<Event> stored = new ArrayList<>(events.size());
        for (Event event : events) {
            JsonObject data = event.data() == null ? null : event.data().deepCopy();
            Instant time = Instant.ofEpochMilli(event.timestamp());
            if (event.playerId() != null) {
                apply(connection, event, data, time);
            }
            if (EventTypes.FLAG.equals(event.type()) || EventTypes.PANOPTES.equals(event.type())
                    || EventTypes.BLACKBOX.equals(event.type())
                    || EventTypes.BLACKBOX_REPLAY_STATUS.equals(event.type())) {
                // Flags, Panoptes' hits and blackbox recordings have their own tables; replay progress is not kept.
                continue;
            }
            stored.add(new Event(event.id(), event.type(), event.timestamp(), event.playerId(), event.playerName(),
                    data));
        }
        store.insert(connection.server().id(), stored);
    }

    /**
     * Brings every player of the batch up to date, in the order of their UUIDs. Batches from the proxy and the game
     * servers name the same players at the same time; touching them in the order of the events would let two
     * batches each hold a row the other one waits for.
     */
    private void touchPlayers(List<Event> events) {
        Map<UUID, Event> newest = new TreeMap<>();
        Map<UUID, Event> joined = new TreeMap<>();
        for (Event event : events) {
            if (event.playerId() == null || event.playerName() == null) {
                continue;
            }
            newest.merge(event.playerId(), event, EventIngestor::later);
            if (EventTypes.SESSION_START.equals(event.type()) || EventTypes.PLAYER_JOIN.equals(event.type())) {
                joined.merge(event.playerId(), event, EventIngestor::later);
            }
        }
        newest.values().forEach(event -> players.touch(event.playerId(), event.playerName(),
                Instant.ofEpochMilli(event.timestamp())));
        joined.values().forEach(event -> players.recordName(event.playerId(), event.playerName(),
                Instant.ofEpochMilli(event.timestamp())));
    }

    private static Event later(Event a, Event b) {
        return b.timestamp() >= a.timestamp() ? b : a;
    }

    private void apply(Connection connection, Event event, JsonObject data, Instant time) {
        boolean loginServer = connection.hello().handlesLogins();
        switch (event.type()) {
            case EventTypes.SESSION_START -> {
                // Never keep an address, even from a server that should not have sent one.
                String ip = removeString(data, "ip");
                if (loginServer) {
                    startSession(connection, event, data, ip, time);
                    consoleAccess(event, data, connection.server().name());
                }
            }
            case EventTypes.SESSION_END -> {
                if (loginServer) {
                    sessions.end(event.playerId(), time);
                    online.offline(event.playerId());
                }
            }
            case EventTypes.SERVER_SWITCH -> {
                // Only the proxy knows where players are; a game server could otherwise place anyone on itself.
                if (loginServer && data != null && data.has("to")) {
                    online.at(event.playerId(), data.get("to").getAsString());
                    consoleAccess(event, data, data.get("to").getAsString());
                }
            }
            case EventTypes.PLAYER_JOIN -> {
                if (connection.hello().standalone()) {
                    online.at(event.playerId(), connection.server().name());
                }
                panoptes.joined(event.playerId(), connection);
                notices.joined(event.playerId(), connection);
            }
            case EventTypes.CLIENT_INFO -> {
                if (data != null) {
                    sessions.mergeClientInfo(event.playerId(), data);
                }
            }
            case EventTypes.FLAG -> {
                if (flags.record(event.id(), time, event.playerId(), connection.server().id(), data)) {
                    risk.mark(event.playerId());
                }
            }
            case EventTypes.STAFF_NODES -> {
                // Only the servers that check logins may say which roles a player has.
                if (loginServer && data != null && event.playerName() != null) {
                    roleSync.reported(event.playerId(), event.playerName(), roleIds(data), bool(data, "wildcard"),
                            !data.has("online") || bool(data, "online"), connection.server().name(), time);
                }
            }
            case EventTypes.PANOPTES -> panoptes.hit(event.playerId(), connection.server().id(), time, data);
            case EventTypes.BLACKBOX -> {
                if (data != null) {
                    blackbox.store(event.playerId(), connection.server().id(), time, data);
                }
            }
            case EventTypes.BLACKBOX_REPLAY_STATUS -> {
                if (data != null) {
                    replayStatus.reported(event.playerId(), connection.server().name(), data);
                }
            }
            case EventTypes.ANTICHEAT_ACTION -> {
                if (event.playerName() != null) {
                    anticheatActions.record(event.playerName(), connection.server().name(), data);
                }
            }
            case EventTypes.CONSOLE_ACCESS -> {
                // From a standalone server; a game server behind a proxy could otherwise lock anyone out.
                if (loginServer && data != null && data.has("granted") && data.get("granted").isJsonPrimitive()
                        && !data.get("granted").getAsBoolean()) {
                    console.permissionMissing(event.playerId(), connection.server().name());
                }
            }
            default -> {
                // Stored as it is.
            }
        }
    }

    private static List<Long> roleIds(JsonObject data) {
        List<Long> ids = new ArrayList<>();
        if (data.has("roles") && data.get("roles").isJsonArray()) {
            for (JsonElement id : data.getAsJsonArray("roles")) {
                if (id.isJsonPrimitive() && id.getAsJsonPrimitive().isNumber()) {
                    ids.add(id.getAsLong());
                }
            }
        }
        return ids;
    }

    private static boolean bool(JsonObject data, String key) {
        JsonElement value = data.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsBoolean();
    }

    private void startSession(Connection connection, Event event, JsonObject data, String ip, Instant time) {
        String ipHash = removeString(data, "ipHash");
        String subnetHash = removeString(data, "subnetHash");
        IpInfo info = IpInfo.UNKNOWN;
        if (ip != null) {
            try {
                // Literal only: a host name would make the Core resolve whatever a server sends.
                InetAddress address = InetAddress.ofLiteral(ip);
                ipHash = ipHashKey.hasher().hash(address);
                subnetHash = ipHashKey.hasher().subnetHash(address);
                info = ipIntelligence.lookup(address);
            } catch (IllegalArgumentException e) {
                log.warn("Ignoring invalid address in a session of {}", event.playerName());
            }
        }
        Long ipHashId = ipHash != null && subnetHash != null ? ipHashes.upsert(ipHash, subnetHash, info, time) : null;

        if (data != null && data.has("bedrock") && data.get("bedrock").isJsonObject()) {
            JsonObject bedrock = data.getAsJsonObject("bedrock");
            players.markBedrock(event.playerId(), bedrock.has("xuid") ? bedrock.get("xuid").getAsString() : null);
        }
        String clientVersion = data != null && data.has("protocolVersion") ? data.get("protocolVersion").getAsString() : null;
        sessions.start(event.id(), event.playerId(), time, connection.server().id(), ipHashId, clientVersion, data);
        if (ipHashId != null) {
            // In the session's transaction, so the facts Panoptes sends for this join know the links already.
            altLinks.refresh(event.playerId(), ipHashId);
            if (!altLinks.bannedPartners(event.playerId()).isEmpty()) {
                risk.mark(event.playerId());
            }
        }
        online.online(event.playerId());
        if (connection.hello().standalone()) {
            online.at(event.playerId(), connection.server().name());
        }
    }

    /**
     * The proxy reports with a login or a switch whether the player has {@code argos.console.access}; without it, a
     * staff member's Console account is locked.
     */
    private void consoleAccess(Event event, JsonObject data, String server) {
        if (data != null && data.has("consoleAccess") && data.get("consoleAccess").isJsonPrimitive()
                && !data.get("consoleAccess").getAsBoolean()) {
            console.permissionMissing(event.playerId(), server);
        }
    }

    private static String removeString(JsonObject data, String key) {
        if (data == null) {
            return null;
        }
        JsonElement value = data.remove(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
    }
}
