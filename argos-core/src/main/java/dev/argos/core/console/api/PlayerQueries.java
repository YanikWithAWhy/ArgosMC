package dev.argos.core.console.api;

import dev.argos.core.flags.FlagRepository;
import dev.argos.core.flags.FlagRepository.FlagCluster;
import dev.argos.core.players.OnlinePlayers;
import dev.argos.core.support.Sql;
import java.sql.ResultSet;
import java.sql.SQLException;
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

/** Read-only queries for the player file. */
@Repository
class PlayerQueries {

    static final Set<String> TIMELINE_KINDS = Set.of("session", "punishment", "report", "reported", "flag", "note",
            "case", "chat", "command", "switch", "game", "filtered");
    private static final int HASH_PREFIX = 10;

    private final JdbcClient jdbc;
    private final OnlinePlayers online;
    private final FlagRepository flags;
    private final ActivityQueries activity;

    PlayerQueries(JdbcClient jdbc, OnlinePlayers online, FlagRepository flags, ActivityQueries activity) {
        this.jdbc = jdbc;
        this.online = online;
        this.flags = flags;
        this.activity = activity;
    }

    /** By name, also earlier names, or by UUID. Players seen last come first. */
    List<Views.PlayerRow> search(String query, int limit) {
        if (query == null || query.isBlank()) {
            return jdbc.sql(ROW + " ORDER BY p.last_seen DESC LIMIT ?").param(limit).query(this::row).list();
        }
        String text = query.strip();
        UUID id = parseUuid(text);
        if (id != null) {
            return jdbc.sql(ROW + " WHERE p.uuid = ?").param(id).query(this::row).list();
        }
        String prefix = startsWith(text);
        return jdbc.sql(ROW + """
                 WHERE p.name ILIKE ? ESCAPE '\\'
                    OR EXISTS (SELECT 1 FROM name_history h WHERE h.player_uuid = p.uuid AND h.name ILIKE ? ESCAPE '\\')
                 ORDER BY (lower(p.name) = lower(?)) DESC, p.last_seen DESC LIMIT ?
                """)
                .params(prefix, prefix, text, limit)
                .query(this::row)
                .list();
    }

    /**
     * Whom the first Manager can be. Players online come first, by name, so nobody moves in the list while it is
     * refreshed; the others follow by when they were seen last.
     */
    List<Views.Candidate> candidates(String query, int limit) {
        return jdbc.sql("""
                SELECT p.uuid, p.name, p.last_seen,
                       EXISTS (SELECT 1 FROM console_accounts a WHERE a.staff_uuid = p.uuid) AS has_account
                FROM players p WHERE p.name ILIKE ? ESCAPE '\\' ORDER BY p.last_seen DESC LIMIT ?
                """)
                .params(startsWith(query == null ? "" : query.strip()), limit)
                .query((rs, row) -> {
                    UUID id = rs.getObject("uuid", UUID.class);
                    return new Views.Candidate(id, rs.getString("name"), online.isOnline(id),
                            online.serverOf(id).orElse(null), Sql.instant(rs, "last_seen"),
                            rs.getBoolean("has_account"));
                })
                .list().stream()
                .sorted(Comparator.comparing((Views.Candidate candidate) -> !candidate.online())
                        .thenComparing(candidate -> candidate.online() ? candidate.name().toLowerCase(Locale.ROOT) : ""))
                .toList();
    }

    /** A LIKE pattern for names that start with the text. */
    private static String startsWith(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    record Basics(UUID id, String name, String platform, Instant firstSeen, Instant lastSeen, long playtimeSeconds) {
    }

    Optional<Basics> basics(UUID id) {
        return jdbc.sql("SELECT uuid, name, platform, first_seen, last_seen, playtime_seconds FROM players WHERE uuid = ?")
                .param(id)
                .query((rs, row) -> new Basics(rs.getObject("uuid", UUID.class), rs.getString("name"),
                        rs.getString("platform"), Sql.instant(rs, "first_seen"), Sql.instant(rs, "last_seen"),
                        rs.getLong("playtime_seconds")))
                .optional();
    }

    List<Views.NameChange> names(UUID id) {
        return jdbc.sql("SELECT name, seen_from, seen_to FROM name_history WHERE player_uuid = ? ORDER BY seen_from DESC")
                .param(id)
                .query((rs, row) -> new Views.NameChange(rs.getString("name"), Sql.instant(rs, "seen_from"),
                        Sql.instant(rs, "seen_to")))
                .list();
    }

    Views.Client client(UUID id) {
        return jdbc.sql("""
                SELECT client_brand, client_version, client_info->>'locale' AS locale, started_at FROM sessions
                WHERE player_uuid = ? ORDER BY started_at DESC LIMIT 1
                """)
                .param(id)
                .query((rs, row) -> new Views.Client(rs.getString("client_brand"), rs.getString("client_version"),
                        rs.getString("locale"), Sql.instant(rs, "started_at")))
                .optional()
                .orElse(null);
    }

    Views.Counts counts(UUID id) {
        return jdbc.sql("""
                SELECT (SELECT count(*) FROM reports WHERE target_uuid = ?) AS against,
                       (SELECT count(*) FROM reports WHERE reporter_uuid = ?) AS filed,
                       (SELECT count(*) FROM punishments WHERE target_uuid = ? AND revoked_at IS NULL) AS punishments,
                       (SELECT count(*) FROM cases WHERE target_uuid = ?) AS cases
                """)
                .params(id, id, id, id)
                .query((rs, row) -> new Views.Counts(rs.getInt("against"), rs.getInt("filed"), rs.getInt("punishments"),
                        rs.getInt("cases")))
                .single();
    }

    List<Views.CheckSummary> flagSummary(UUID id, Duration window) {
        return flags.summary(id, Instant.now().minus(window)).stream()
                .map(s -> new Views.CheckSummary(s.source(), s.check(), s.clusters(), s.flags(), s.maxViolations(),
                        s.lastAt(), s.silent()))
                .toList();
    }

    List<Views.CheckSummary> flagSummary(UUID id, Instant from, Instant to) {
        return flags.summary(id, from, to).stream()
                .map(s -> new Views.CheckSummary(s.source(), s.check(), s.clusters(), s.flags(), s.maxViolations(),
                        s.lastAt(), s.silent()))
                .toList();
    }

    /** Hashed addresses the player used, with what was known about them. Admins only. */
    List<Views.Address> addresses(UUID id) {
        return jdbc.sql("""
                SELECT h.ip_hmac, h.country, h.provider, h.asn, h.vpn, min(s.started_at) AS first_seen,
                       max(s.started_at) AS last_seen, count(*) AS sessions,
                       (SELECT count(DISTINCT s2.player_uuid) FROM sessions s2
                        WHERE s2.ip_hash_id = h.id AND s2.player_uuid <> ?) AS shared_with
                FROM sessions s JOIN ip_hashes h ON h.id = s.ip_hash_id
                WHERE s.player_uuid = ?
                GROUP BY h.id
                ORDER BY max(s.started_at) DESC
                LIMIT 50
                """)
                .params(id, id)
                .query((rs, row) -> new Views.Address(rs.getString("ip_hmac").substring(0, HASH_PREFIX),
                        rs.getString("country"), rs.getString("provider"), Sql.integer(rs, "asn"),
                        rs.getObject("vpn", Boolean.class), Sql.instant(rs, "first_seen"), Sql.instant(rs, "last_seen"),
                        rs.getInt("sessions"), rs.getInt("shared_with")))
                .list();
    }

    /**
     * Newest first, everything older than {@code before}, at most {@code limit} entries.
     *
     * @param after only entries from then on, e.g. the start of a session; {@code null} for all
     */
    Views.Timeline timeline(UUID id, Instant before, Instant after, int limit, Set<String> kinds) {
        // One more than a page from each kind: if more than a page comes back, there is a next one.
        int fetch = limit + 1;
        List<Views.TimelineEntry> entries = new ArrayList<>();
        if (kinds.contains("switch")) {
            entries.addAll(activity.switches(id, before, fetch));
        }
        if (kinds.contains("game")) {
            entries.addAll(activity.game(id, before, fetch));
        }
        if (kinds.contains("session")) {
            entries.addAll(jdbc.sql("""
                    SELECT s.started_at, s.ended_at, s.client_brand, s.client_version, g.name AS gateway
                    FROM sessions s LEFT JOIN servers g ON g.id = s.gateway_id
                    WHERE s.player_uuid = ? AND s.started_at < ? ORDER BY s.started_at DESC LIMIT ?
                    """)
                    .params(id, Sql.utc(before), fetch)
                    .query((rs, row) -> {
                        Instant started = Sql.instant(rs, "started_at");
                        Instant ended = Sql.instant(rs, "ended_at");
                        Map<String, Object> data = new LinkedHashMap<>();
                        data.put("endedAt", ended);
                        data.put("brand", rs.getString("client_brand"));
                        data.put("protocol", rs.getString("client_version"));
                        data.put("via", rs.getString("gateway"));
                        String length = ended == null ? "still online" : duration(Duration.between(started, ended));
                        return new Views.TimelineEntry("session", started, "Session", length, data);
                    })
                    .list());
        }
        if (kinds.contains("punishment")) {
            entries.addAll(jdbc.sql("""
                    SELECT p.id, p.type, p.starts_at, p.ends_at, p.revoked_at, p.revoke_reason, p.justification,
                           p.source, p.case_id, p.issued_by, i.name AS issuer, p.revoked_by, r.name AS revoker,
                           ARRAY(SELECT pr.name FROM unnest(p.reason_ids) WITH ORDINALITY AS u(reason_id, position)
                                 JOIN punishment_reasons pr ON pr.id = u.reason_id ORDER BY u.position) AS reasons
                    FROM punishments p
                    LEFT JOIN players i ON i.uuid = p.issued_by
                    LEFT JOIN players r ON r.uuid = p.revoked_by
                    WHERE p.target_uuid = ? AND (p.starts_at < ? OR p.revoked_at < ?)
                    ORDER BY GREATEST(p.starts_at, COALESCE(p.revoked_at, p.starts_at)) DESC LIMIT ?
                    """)
                    .params(id, Sql.utc(before), Sql.utc(before), fetch)
                    .query((rs, row) -> {
                        List<Views.TimelineEntry> both = new ArrayList<>(2);
                        String type = rs.getString("type");
                        String reasons = String.join(", ", (String[]) rs.getArray("reasons").getArray());
                        Instant starts = Sql.instant(rs, "starts_at");
                        Instant revoked = Sql.instant(rs, "revoked_at");
                        Map<String, Object> data = new LinkedHashMap<>();
                        data.put("id", rs.getLong("id"));
                        data.put("type", type);
                        data.put("endsAt", Sql.instant(rs, "ends_at"));
                        data.put("source", rs.getString("source"));
                        data.put("caseId", rs.getObject("case_id", Long.class));
                        data.put("by", person(rs, "issued_by", "issuer"));
                        if (starts.isBefore(before)) {
                            both.add(new Views.TimelineEntry("punishment", starts, type + (reasons.isEmpty() ? "" : ": " + reasons),
                                    rs.getString("justification"), data));
                        }
                        if (revoked != null && revoked.isBefore(before)) {
                            Map<String, Object> revokedData = new LinkedHashMap<>(data);
                            revokedData.put("by", person(rs, "revoked_by", "revoker"));
                            both.add(new Views.TimelineEntry("punishment", revoked, type + " #" + rs.getLong("id") + " revoked",
                                    rs.getString("revoke_reason"), revokedData));
                        }
                        return both;
                    })
                    .list().stream().flatMap(List::stream).toList());
        }
        if (kinds.contains("report") || kinds.contains("reported")) {
            entries.addAll(jdbc.sql(CaseQueries.REPORT + """
                     WHERE (r.target_uuid = ? OR r.reporter_uuid = ?) AND r.created_at < ?
                     ORDER BY r.created_at DESC LIMIT ?
                    """)
                    .params(id, id, Sql.utc(before), fetch)
                    .query(CaseQueries::report)
                    .list().stream()
                    .filter(report -> kinds.contains(report.target().id().equals(id) ? "report" : "reported"))
                    .map(report -> {
                        boolean against = report.target().id().equals(id);
                        Map<String, Object> data = new LinkedHashMap<>();
                        data.put("id", report.id());
                        data.put("caseId", report.caseId());
                        data.put("server", report.server());
                        data.put("player", against ? report.reporter() : report.target());
                        return new Views.TimelineEntry(against ? "report" : "reported", report.createdAt(),
                                (against ? "Reported by " + report.reporter().name() : "Reported " + report.target().name())
                                        + " for " + report.category(),
                                report.comment(), data);
                    })
                    .toList());
        }
        if (kinds.contains("flag")) {
            for (FlagCluster flag : flags.page(id, before, fetch)) {
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("source", flag.source());
                data.put("check", flag.check());
                data.put("count", flag.count());
                data.put("violations", flag.violations());
                data.put("severity", flag.severity());
                data.put("confidence", flag.confidence());
                data.put("ping", flag.ping());
                data.put("server", flag.server());
                data.put("experimental", flag.experimental());
                data.put("silent", flag.silent());
                entries.add(new Views.TimelineEntry("flag", flag.occurredAt(),
                        flag.source() + " " + flag.check() + " ×" + flag.count(), flag.verbose(), data));
            }
        }
        if (kinds.contains("note")) {
            entries.addAll(jdbc.sql("""
                    SELECT n.id, n.body, n.case_id, n.created_at, n.moment, COALESCE(n.moment, n.created_at) AS at,
                           n.author_uuid, a.name AS author
                    FROM notes n JOIN players a ON a.uuid = n.author_uuid
                    WHERE n.player_uuid = ? AND COALESCE(n.moment, n.created_at) < ? ORDER BY at DESC LIMIT ?
                    """)
                    .params(id, Sql.utc(before), fetch)
                    .query((rs, row) -> {
                        Map<String, Object> data = new LinkedHashMap<>();
                        data.put("id", rs.getLong("id"));
                        data.put("caseId", rs.getObject("case_id", Long.class));
                        data.put("by", person(rs, "author_uuid", "author"));
                        // A mark stands at the moment it marks; when it was written is kept with it.
                        boolean mark = rs.getObject("moment") != null;
                        data.put("mark", mark);
                        data.put("writtenAt", Sql.instant(rs, "created_at"));
                        return new Views.TimelineEntry("note", Sql.instant(rs, "at"),
                                (mark ? "Mark by " : "Note by ") + rs.getString("author"), rs.getString("body"), data);
                    })
                    .list());
        }
        if (kinds.contains("case")) {
            entries.addAll(jdbc.sql("""
                    SELECT e.case_id, e.kind, e.occurred_at, e.details->>'resolution' AS resolution, e.actor_uuid,
                           a.name AS actor
                    FROM case_events e JOIN cases c ON c.id = e.case_id
                    LEFT JOIN players a ON a.uuid = e.actor_uuid
                    WHERE c.target_uuid = ? AND e.kind IN ('opened', 'verdict', 'reopened') AND e.occurred_at < ?
                    ORDER BY e.occurred_at DESC LIMIT ?
                    """)
                    .params(id, Sql.utc(before), fetch)
                    .query((rs, row) -> {
                        long caseId = rs.getLong("case_id");
                        String kind = rs.getString("kind");
                        String actor = rs.getString("actor");
                        String title = switch (kind) {
                            case "verdict" -> "Case #" + caseId + " decided: " + rs.getString("resolution");
                            case "reopened" -> "Case #" + caseId + " reopened";
                            default -> "Case #" + caseId + " opened";
                        };
                        Map<String, Object> data = new LinkedHashMap<>();
                        data.put("caseId", caseId);
                        data.put("by", person(rs, "actor_uuid", "actor"));
                        return new Views.TimelineEntry("case", Sql.instant(rs, "occurred_at"), title,
                                actor == null ? "by Argos" : "by " + actor, data);
                    })
                    .list());
        }
        if (kinds.contains("chat") || kinds.contains("command")) {
            List<String> types = new ArrayList<>();
            if (kinds.contains("chat")) {
                types.add("chat");
            }
            if (kinds.contains("command")) {
                types.add("command");
            }
            entries.addAll(jdbc.sql("""
                    SELECT e.type, e.occurred_at, e.data->>'message' AS message, e.data->>'command' AS command,
                           s.name AS server
                    FROM events e JOIN servers s ON s.id = e.server_id
                    WHERE e.player_uuid = ? AND e.type = ANY(?::text[]) AND e.occurred_at < ?
                    ORDER BY e.occurred_at DESC LIMIT ?
                    """)
                    .params(id, "{" + String.join(",", types) + "}", Sql.utc(before), fetch)
                    .query((rs, row) -> {
                        boolean chat = rs.getString("type").equals("chat");
                        Map<String, Object> data = new LinkedHashMap<>();
                        data.put("server", rs.getString("server"));
                        return new Views.TimelineEntry(chat ? "chat" : "command", Sql.instant(rs, "occurred_at"),
                                chat ? "Chat" : "Command", chat ? rs.getString("message") : rs.getString("command"), data);
                    })
                    .list());
        }
        if (kinds.contains("filtered")) {
            entries.addAll(jdbc.sql("""
                    SELECT h.occurred_at, h.rule_id, h.rule_name, h.trigger, h.text, h.detail, h.test_mode, h.actions,
                           h.case_id, s.name AS server
                    FROM panoptes_hits h LEFT JOIN servers s ON s.id = h.server_id
                    WHERE h.player_uuid = ? AND h.occurred_at < ? AND h.actions <> '[]'::jsonb
                    ORDER BY h.occurred_at DESC LIMIT ?
                    """)
                    .params(id, Sql.utc(before), fetch)
                    .query((rs, row) -> {
                        Map<String, Object> data = new LinkedHashMap<>();
                        data.put("server", rs.getString("server"));
                        data.put("rule", rs.getString("rule_name"));
                        data.put("ruleId", rs.getObject("rule_id", Long.class));
                        data.put("trigger", rs.getString("trigger"));
                        data.put("testMode", rs.getBoolean("test_mode"));
                        data.put("caseId", rs.getObject("case_id", Long.class));
                        String done = panoptesActions(rs.getString("actions"));
                        String text = rs.getString("text") != null ? rs.getString("text") : rs.getString("detail");
                        return new Views.TimelineEntry("filtered", Sql.instant(rs, "occurred_at"),
                                (rs.getBoolean("test_mode") ? "Panoptes would have: " : "Panoptes: ") + done + " ("
                                        + rs.getString("rule_name") + ")",
                                text, data);
                    })
                    .list());
        }
        if (after != null) {
            // Each kind brought its newest entries before {@code before}; the older ones are simply not wanted.
            entries.removeIf(entry -> entry.at().isBefore(after));
        }
        entries.sort(Comparator.comparing(Views.TimelineEntry::at).reversed());
        if (entries.size() > limit) {
            List<Views.TimelineEntry> page = entries.subList(0, limit);
            return new Views.Timeline(List.copyOf(page), page.getLast().at());
        }
        return new Views.Timeline(entries, null);
    }

    /** Who did something, so the Console can lead to them; {@code null} when it was Argos itself. */
    private static Views.PlayerRef person(ResultSet rs, String uuid, String name) throws SQLException {
        UUID id = rs.getObject(uuid, UUID.class);
        return id == null ? null : new Views.PlayerRef(id, rs.getString(name));
    }

    private static final String ROW = """
            SELECT p.uuid, p.name, p.platform, p.last_seen,
                   (SELECT c.id FROM cases c WHERE c.target_uuid = p.uuid AND c.status <> 'CLOSED') AS open_case,
                   EXISTS (SELECT 1 FROM punishments b WHERE b.target_uuid = p.uuid AND b.revoked_at IS NULL
                           AND b.type IN ('BAN', 'IP_BAN', 'SECURITY_BAN')
                           AND (b.ends_at IS NULL OR b.ends_at > now())) AS banned
            FROM players p
            """;

    private Views.PlayerRow row(ResultSet rs, int row) throws SQLException {
        UUID id = rs.getObject("uuid", UUID.class);
        return new Views.PlayerRow(id, rs.getString("name"), rs.getString("platform"), Sql.instant(rs, "last_seen"),
                online.isOnline(id), rs.getObject("open_case", Long.class), rs.getBoolean("banned"));
    }

    static UUID parseUuid(String text) {
        try {
            return text.length() == 36 ? UUID.fromString(text) : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String duration(Duration duration) {
        long minutes = duration.toMinutes();
        if (minutes < 60) {
            return minutes + " min";
        }
        return minutes / 60 + " h " + minutes % 60 + " min";
    }

    /** What Panoptes' rule did, in words. */
    static String panoptesActions(String json) {
        List<String> done = new java.util.ArrayList<>();
        for (com.google.gson.JsonElement element : com.google.gson.JsonParser.parseString(json).getAsJsonArray()) {
            String type = element.isJsonObject() && element.getAsJsonObject().has("type")
                    ? element.getAsJsonObject().get("type").getAsString() : "";
            String words = switch (type) {
                case "warn" -> "reminded";
                case "censor" -> "censored";
                case "block" -> "blocked";
                case "shadow" -> "shadow blocked";
                case "message" -> "messaged";
                case "slow" -> "slowed down";
                case "notify" -> "told staff";
                case "open_case" -> "opened a case";
                case "punish" -> "punished";
                case "command" -> "ran a command";
                default -> null;
            };
            if (words != null && !done.contains(words)) {
                done.add(words);
            }
        }
        return done.isEmpty() ? "counted" : String.join(", ", done);
    }
}
