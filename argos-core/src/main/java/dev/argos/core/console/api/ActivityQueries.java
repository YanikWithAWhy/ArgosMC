package dev.argos.core.console.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.argos.core.flags.FlagRepository;
import dev.argos.core.support.Sql;
import dev.argos.protocol.EventTypes;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * What a player did, for following it up: sessions with what happened in each, what went on around them at a given
 * moment, and what the staff did about them.
 */
@Repository
class ActivityQueries {

    static final Set<String> GAME_TYPES = Set.of(EventTypes.DEATH, EventTypes.GAMEMODE, EventTypes.TELEPORT,
            EventTypes.ITEM_DROP);
    private static final String GAME_TYPE_ARRAY = "{" + String.join(",", GAME_TYPES) + "}";
    /** Who was on a server is worked out from joins and quits up to this long before the moment. */
    private static final Duration PRESENCE_LOOKBACK = Duration.ofDays(1);
    static final int CONTEXT_LIMIT = 400;

    private final JdbcClient jdbc;

    ActivityQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Deaths, kills, game mode changes, teleports and dropped items of a player, newest first. */
    List<Views.TimelineEntry> game(UUID player, Instant before, int limit) {
        return jdbc.sql("""
                SELECT e.type, e.occurred_at, e.player_uuid, e.player_name, e.data::text AS data, s.name AS server
                FROM events e JOIN servers s ON s.id = e.server_id
                WHERE ((e.player_uuid = ? AND e.type = ANY(?::text[]))
                       OR (e.type = 'death' AND e.data->>'killer' = ?))
                  AND e.occurred_at < ?
                ORDER BY e.occurred_at DESC LIMIT ?
                """)
                .params(player, GAME_TYPE_ARRAY, player.toString(), Sql.utc(before), limit)
                .query((rs, row) -> gameEntry(rs.getString("type"), Sql.instant(rs, "occurred_at"),
                        rs.getObject("player_uuid", UUID.class), rs.getString("player_name"), json(rs.getString("data")),
                        rs.getString("server"), player))
                .list();
    }

    /** Moves between the game servers of the network, as the proxy saw them. */
    List<Views.TimelineEntry> switches(UUID player, Instant before, int limit) {
        return jdbc.sql("""
                SELECT e.occurred_at, e.data->>'from' AS origin, e.data->>'to' AS target FROM events e
                WHERE e.player_uuid = ? AND e.type = 'server_switch' AND e.occurred_at < ?
                ORDER BY e.occurred_at DESC LIMIT ?
                """)
                .params(player, Sql.utc(before), limit)
                .query((rs, row) -> {
                    String origin = rs.getString("origin");
                    String target = rs.getString("target");
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("server", target);
                    return new Views.TimelineEntry("switch", Sql.instant(rs, "occurred_at"),
                            origin == null ? "Joined " + target : "Moved to " + target,
                            origin == null ? null : "from " + origin, data);
                })
                .list();
    }

    /**
     * One entry of the game kinds, told from the side of {@code perspective}: a death of someone else that the
     * perspective player caused is their kill.
     */
    static Views.TimelineEntry gameEntry(String type, Instant at, UUID player, String playerName, JsonObject data,
            String server, UUID perspective) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("server", server);
        out.put("type", type);
        place(out, data);
        String kind = "game";
        String title;
        String detail = null;
        switch (type) {
            case EventTypes.DEATH -> {
                String killer = text(data, "killer");
                String killerName = text(data, "killerName");
                String weapon = item(text(data, "weapon"));
                boolean theirKill = perspective != null && killer != null && killer.equals(perspective.toString())
                        && !perspective.equals(player);
                if (theirKill) {
                    kind = "kill";
                    title = "Killed " + playerName + (weapon == null ? "" : " with " + weapon);
                    out.put("player", new Views.PlayerRef(player, playerName));
                } else if (killer != null) {
                    title = "Killed by " + killerName + (weapon == null ? "" : " with " + weapon);
                    out.put("player", new Views.PlayerRef(UUID.fromString(killer), killerName));
                } else {
                    String cause = text(data, "cause");
                    title = "Died" + (cause == null ? "" : ": " + cause.replace('_', ' '));
                }
                detail = text(data, "message");
            }
            case EventTypes.GAMEMODE -> title = "Game mode " + text(data, "from") + " → " + text(data, "to");
            case EventTypes.TELEPORT -> {
                String cause = text(data, "cause");
                title = "Teleported" + (cause == null ? "" : " by " + cause.replace('_', ' '));
                detail = "from " + where(object(data, "from")) + " to " + where(object(data, "to"));
            }
            case EventTypes.ITEM_DROP -> {
                int total = data != null && data.has("total") ? data.get("total").getAsInt() : 0;
                title = "Dropped " + total + (total == 1 ? " item" : " items");
                List<String> items = new ArrayList<>();
                if (data != null && data.has("items") && data.get("items").isJsonArray()) {
                    for (JsonElement element : data.getAsJsonArray("items")) {
                        JsonObject entry = element.getAsJsonObject();
                        items.add(item(text(entry, "type")) + " ×" + entry.get("amount").getAsInt());
                    }
                }
                detail = String.join(", ", items);
            }
            default -> title = type.replace('_', ' ');
        }
        return new Views.TimelineEntry(kind, at, title, detail, out);
    }

    // Sessions -------------------------------------------------------------------------------------------------

    /** Sessions newest first, each with where the player went and how much happened. */
    Views.Sessions sessions(UUID player, Instant before, int limit) {
        List<Views.SessionSummary> sessions = jdbc.sql("""
                SELECT s.id, s.started_at, s.ended_at, s.client_brand, s.client_version, g.name AS via,
                       ARRAY(SELECT x.name FROM (SELECT sv.name, min(e.occurred_at) AS first FROM events e
                                                 JOIN servers sv ON sv.id = e.server_id
                                                 WHERE e.player_uuid = s.player_uuid AND e.type = 'player_join'
                                                   AND e.occurred_at >= s.started_at - interval '5 seconds'
                                                   AND e.occurred_at < COALESCE(s.ended_at, now())
                                                 GROUP BY sv.name) x ORDER BY x.first) AS servers,
                       c.chat, c.commands, c.game,
                       (SELECT count(*) FROM flags f WHERE f.player_uuid = s.player_uuid
                          AND f.occurred_at >= s.started_at AND f.occurred_at < COALESCE(s.ended_at, now())) AS flags,
                       (SELECT count(*) FROM reports r WHERE r.target_uuid = s.player_uuid
                          AND r.created_at >= s.started_at AND r.created_at < COALESCE(s.ended_at, now())) AS reports
                FROM sessions s
                LEFT JOIN servers g ON g.id = s.gateway_id
                LEFT JOIN LATERAL (
                    SELECT count(*) FILTER (WHERE e.type = 'chat') AS chat,
                           count(*) FILTER (WHERE e.type = 'command') AS commands,
                           count(*) FILTER (WHERE e.type = ANY(?::text[])) AS game
                    FROM events e
                    WHERE e.player_uuid = s.player_uuid AND e.occurred_at >= s.started_at
                      AND e.occurred_at < COALESCE(s.ended_at, now())
                ) c ON true
                WHERE s.player_uuid = ? AND s.started_at < ?
                ORDER BY s.started_at DESC LIMIT ?
                """)
                .params(GAME_TYPE_ARRAY, player, Sql.utc(before), limit)
                .query((rs, row) -> new Views.SessionSummary(Sql.instant(rs, "started_at"),
                        Sql.instant(rs, "ended_at"), rs.getString("via"), rs.getString("client_brand"),
                        rs.getString("client_version"), List.of((String[]) rs.getArray("servers").getArray()),
                        rs.getInt("chat"), rs.getInt("commands"), rs.getInt("game"), rs.getInt("flags"),
                        rs.getInt("reports")))
                .list();
        Instant next = sessions.size() == limit ? sessions.getLast().startedAt() : null;
        return new Views.Sessions(sessions, next);
    }

    // Around a moment ------------------------------------------------------------------------------------------

    Optional<Long> serverId(String name) {
        return jdbc.sql("SELECT id FROM servers WHERE name = ?").param(name).query(Long.class).optional();
    }

    /** What every player on one server said and did from {@code from} to {@code to}, oldest first. */
    Views.Context context(long serverId, String server, Instant at, Instant from, Instant to) {
        List<Views.ContextEntry> entries = new ArrayList<>(jdbc.sql("""
                SELECT e.type, e.occurred_at, e.player_uuid, e.player_name, e.data::text AS data FROM events e
                WHERE e.server_id = ? AND e.occurred_at >= ? AND e.occurred_at <= ?
                  AND e.type IN ('chat', 'command', 'player_join', 'player_quit', 'death', 'gamemode', 'teleport',
                                 'item_drop', 'anticheat_action')
                ORDER BY e.occurred_at LIMIT ?
                """)
                .params(serverId, Sql.utc(from), Sql.utc(to), CONTEXT_LIMIT + 1)
                .query((rs, row) -> contextEntry(rs.getString("type"), Sql.instant(rs, "occurred_at"),
                        rs.getObject("player_uuid", UUID.class), rs.getString("player_name"),
                        json(rs.getString("data")), server))
                .list());
        entries.addAll(jdbc.sql("""
                SELECT f.occurred_at, f.player_uuid, p.name, f.source, f.check_name, f.flag_count,
                       """ + FlagRepository.SILENT + """
                        AS silent
                FROM flags f JOIN players p ON p.uuid = f.player_uuid
                WHERE f.server_id = ? AND f.occurred_at >= ? AND f.occurred_at <= ?
                ORDER BY f.occurred_at LIMIT ?
                """)
                .params(serverId, Sql.utc(from), Sql.utc(to), CONTEXT_LIMIT)
                .query((rs, row) -> {
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("silent", rs.getBoolean("silent"));
                    return new Views.ContextEntry(Sql.instant(rs, "occurred_at"), "flag",
                            new Views.PlayerRef(rs.getObject("player_uuid", UUID.class), rs.getString("name")),
                            rs.getString("source") + " " + rs.getString("check_name") + " ×" + rs.getInt("flag_count"),
                            null, data);
                })
                .list());
        entries.addAll(jdbc.sql("""
                SELECT r.created_at, r.category, r.comment, r.case_id, rp.uuid AS reporter, rp.name AS reporter_name,
                       tp.uuid AS target, tp.name AS target_name
                FROM reports r JOIN players rp ON rp.uuid = r.reporter_uuid JOIN players tp ON tp.uuid = r.target_uuid
                WHERE r.server_id = ? AND r.created_at >= ? AND r.created_at <= ?
                ORDER BY r.created_at LIMIT ?
                """)
                .params(serverId, Sql.utc(from), Sql.utc(to), CONTEXT_LIMIT)
                .query((rs, row) -> {
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("caseId", rs.getObject("case_id", Long.class));
                    data.put("other", new Views.PlayerRef(rs.getObject("target", UUID.class),
                            rs.getString("target_name")));
                    return new Views.ContextEntry(Sql.instant(rs, "created_at"), "report",
                            new Views.PlayerRef(rs.getObject("reporter", UUID.class), rs.getString("reporter_name")),
                            "Reported " + rs.getString("target_name") + " for " + rs.getString("category"),
                            rs.getString("comment"), data);
                })
                .list());
        entries.sort(Comparator.comparing(Views.ContextEntry::at));
        boolean truncated = entries.size() > CONTEXT_LIMIT;
        List<Views.ContextEntry> shown = truncated ? List.copyOf(entries.subList(0, CONTEXT_LIMIT)) : entries;
        return new Views.Context(server, at, from, to, present(serverId, at), shown, truncated);
    }

    /** Who was on the server at that moment: their last join or quit there before it was a join. */
    private List<Views.PlayerRef> present(long serverId, Instant at) {
        return jdbc.sql("""
                SELECT x.player_uuid, p.name FROM (
                    SELECT DISTINCT ON (e.player_uuid) e.player_uuid, e.type FROM events e
                    WHERE e.server_id = ? AND e.type IN ('player_join', 'player_quit')
                      AND e.occurred_at <= ? AND e.occurred_at > ?
                    ORDER BY e.player_uuid, e.occurred_at DESC
                ) x JOIN players p ON p.uuid = x.player_uuid
                WHERE x.type = 'player_join'
                ORDER BY lower(p.name)
                """)
                .params(serverId, Sql.utc(at), Sql.utc(at.minus(PRESENCE_LOOKBACK)))
                .query((rs, row) -> new Views.PlayerRef(rs.getObject("player_uuid", UUID.class), rs.getString("name")))
                .list();
    }

    private static Views.ContextEntry contextEntry(String type, Instant at, UUID player, String name, JsonObject data,
            String server) {
        Views.PlayerRef who = player == null ? null : new Views.PlayerRef(player, name);
        return switch (type) {
            case EventTypes.CHAT -> new Views.ContextEntry(at, "chat", who, null, text(data, "message"), Map.of());
            case EventTypes.COMMAND -> new Views.ContextEntry(at, "command", who, null, text(data, "command"), Map.of());
            case EventTypes.PLAYER_JOIN -> new Views.ContextEntry(at, "join", who, "Joined " + server, null, Map.of());
            case EventTypes.PLAYER_QUIT -> new Views.ContextEntry(at, "quit", who, "Left " + server, null, Map.of());
            case EventTypes.ANTICHEAT_ACTION -> new Views.ContextEntry(at, "flag", who,
                    "Anticheat " + text(data, "action") + " after " + text(data, "check"), null, Map.of());
            default -> {
                Views.TimelineEntry entry = gameEntry(type, at, player, name, data, server, player);
                yield new Views.ContextEntry(at, "game", who, entry.title(), entry.detail(), entry.data());
            }
        };
    }

    // Staff activity -------------------------------------------------------------------------------------------

    /** Actions on their own Console account are left out; so are looks at the file unless {@code views}. */
    Views.AuditPage staffActivity(UUID player, boolean views, Long before) {
        List<Object> params = new ArrayList<>(List.of(player));
        String where = "l.target_uuid = ? AND l.action NOT LIKE 'console\\_%'";
        if (!views) {
            where += " AND l.action NOT LIKE 'view\\_%'";
        }
        if (before != null) {
            where += " AND l.id < ?";
            params.add(before);
        }
        params.add(AdminQueries.AUDIT_PAGE);
        List<Views.AuditEntry> entries = jdbc.sql("""
                SELECT l.id, l.occurred_at, l.actor_uuid, a.name AS actor_name, l.action, l.details
                FROM audit_log l LEFT JOIN players a ON a.uuid = l.actor_uuid
                """ + " WHERE " + where + " ORDER BY l.id DESC LIMIT ?")
                .params(params)
                .query((rs, row) -> {
                    UUID actor = rs.getObject("actor_uuid", UUID.class);
                    return new Views.AuditEntry(rs.getLong("id"), Sql.instant(rs, "occurred_at"),
                            actor == null ? null : new Views.PlayerRef(actor, rs.getString("actor_name")),
                            rs.getString("action"), null, rs.getString("details"));
                })
                .list();
        Long next = entries.size() == AdminQueries.AUDIT_PAGE ? entries.getLast().id() : null;
        return new Views.AuditPage(entries, next);
    }

    // Helpers --------------------------------------------------------------------------------------------------

    private static JsonObject json(String text) {
        if (text == null) {
            return new JsonObject();
        }
        JsonElement parsed = JsonParser.parseString(text);
        return parsed.isJsonObject() ? parsed.getAsJsonObject() : new JsonObject();
    }

    private static String text(JsonObject data, String key) {
        if (data == null || !data.has(key) || !data.get(key).isJsonPrimitive()) {
            return null;
        }
        return data.get(key).getAsString();
    }

    private static JsonObject object(JsonObject data, String key) {
        return data != null && data.has(key) && data.get(key).isJsonObject() ? data.getAsJsonObject(key) : null;
    }

    private static void place(Map<String, Object> out, JsonObject data) {
        if (data != null && data.has("world")) {
            out.put("place", where(data));
        }
    }

    private static String where(JsonObject place) {
        if (place == null) {
            return "somewhere";
        }
        return text(place, "world") + " " + text(place, "x") + ", " + text(place, "y") + ", " + text(place, "z");
    }

    /** {@code diamond_sword} → {@code diamond sword}; {@code air} (an empty hand) → {@code null} */
    private static String item(String type) {
        if (type == null || type.equals("air")) {
            return null;
        }
        return type.toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
