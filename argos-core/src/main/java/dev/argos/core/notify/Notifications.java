package dev.argos.core.notify;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.core.CoreProperties;
import dev.argos.core.audit.AuditLog;
import dev.argos.core.connections.RequestException;
import dev.argos.core.console.auth.ConsoleKey;
import dev.argos.core.support.AfterCommit;
import dev.argos.core.support.Sql;
import dev.argos.protocol.rpc.ErrorCodes;
import jakarta.annotation.PreDestroy;
import java.sql.Array;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tells Discord channels about what staff should know at once, see {@link NotificationEvent}. Managers set up the
 * webhooks in the Console. Messages go out one after another on a thread of their own, after the change that caused
 * them is in the database; a failure is shown at the webhook.
 */
@Service
public class Notifications {

    /** Only Discord's own webhook addresses, so the Core never posts anywhere else. */
    static final Pattern DISCORD = Pattern.compile(
            "https://(?:(?:ptb|canary)\\.)?discord(?:app)?\\.com/api/webhooks/(\\d{5,25})/[A-Za-z0-9_-]{20,100}");
    static final int MAX_WEBHOOKS = 20;
    private static final int MAX_NAME = 64;
    private static final int COLOR_CRITICAL = 0xB3261E;
    private static final int COLOR_APPEAL = 0x0A6B6B;
    private static final int COLOR_PANOPTES = 0x9A6B12;
    private static final int COLOR_WAVE = 0x6C69E0;
    private static final int COLOR_APPROVAL = 0x9A6B12;
    private static final int COLOR_PROBLEM = 0xB3261E;
    private static final int COLOR_GOOD = 0x2E7D4F;
    private static final Logger log = LoggerFactory.getLogger(Notifications.class);

    public record Webhook(long id, String name, String urlHint, Set<NotificationEvent> events, boolean enabled,
            Instant createdAt, Instant lastSentAt, String lastError) {
    }

    private record Target(long id, String url, Set<NotificationEvent> events) {
    }

    private final JdbcClient jdbc;
    private final ConsoleKey key;
    private final AuditLog audit;
    private final WebhookSender sender;
    private final String publicUrl;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(
            Thread.ofVirtual().name("argos-notifications").factory());

    Notifications(JdbcClient jdbc, ConsoleKey key, AuditLog audit, WebhookSender sender, CoreProperties properties) {
        this.jdbc = jdbc;
        this.key = key;
        this.audit = audit;
        this.sender = sender;
        this.publicUrl = properties.console().publicUrl().toString().replaceAll("/+$", "");
    }

    @PreDestroy
    void stop() {
        executor.shutdown();
    }

    public List<Webhook> list() {
        return jdbc.sql("""
                SELECT id, name, url_hint, events, enabled, created_at, last_sent_at, last_error
                FROM notification_webhooks ORDER BY id
                """)
                .query((rs, row) -> new Webhook(rs.getLong("id"), rs.getString("name"), rs.getString("url_hint"),
                        events(rs.getArray("events")), rs.getBoolean("enabled"), Sql.instant(rs, "created_at"),
                        Sql.instant(rs, "last_sent_at"), rs.getString("last_error")))
                .list();
    }

    @Transactional
    public long create(UUID actor, String name, String url, Collection<String> events) {
        if (jdbc.sql("SELECT count(*) FROM notification_webhooks").query(Integer.class).single() >= MAX_WEBHOOKS) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "There can be at most " + MAX_WEBHOOKS + " webhooks");
        }
        String cleanName = name(name);
        String cleanUrl = url(url);
        Set<NotificationEvent> chosen = parse(events);
        long id = jdbc.sql("""
                INSERT INTO notification_webhooks (name, url, url_hint, events, created_by)
                VALUES (?, ?, ?, ?::text[], ?) RETURNING id
                """)
                .params(cleanName, key.encrypt(cleanUrl), hint(cleanUrl), array(chosen), actor)
                .query(Long.class)
                .single();
        record(actor, "notification_webhook_created", cleanName, hint(cleanUrl), chosen);
        return id;
    }

    /** @param url {@code null} or blank keeps the address it has */
    @Transactional
    public void update(UUID actor, long id, String name, String url, Collection<String> events, boolean enabled) {
        String cleanName = name(name);
        Set<NotificationEvent> chosen = parse(events);
        boolean newUrl = url != null && !url.isBlank();
        String cleanUrl = newUrl ? url(url) : null;
        int updated = newUrl
                ? jdbc.sql("""
                        UPDATE notification_webhooks SET name = ?, url = ?, url_hint = ?, events = ?::text[], enabled = ?,
                                                         last_error = NULL
                        WHERE id = ?
                        """)
                        .params(cleanName, key.encrypt(cleanUrl), hint(cleanUrl), array(chosen), enabled, id)
                        .update()
                : jdbc.sql("UPDATE notification_webhooks SET name = ?, events = ?::text[], enabled = ? WHERE id = ?")
                        .params(cleanName, array(chosen), enabled, id)
                        .update();
        if (updated == 0) {
            throw new RequestException(ErrorCodes.NOT_FOUND, "There is no such webhook");
        }
        record(actor, "notification_webhook_updated", cleanName, newUrl ? hint(cleanUrl) : null, chosen);
    }

    @Transactional
    public void delete(UUID actor, long id) {
        String name = jdbc.sql("DELETE FROM notification_webhooks WHERE id = ? RETURNING name")
                .param(id)
                .query(String.class)
                .optional()
                .orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "There is no such webhook"));
        record(actor, "notification_webhook_deleted", name, null, null);
    }

    /**
     * Sends a test message at once.
     *
     * @return {@code null} when Discord took it, otherwise what went wrong
     */
    public String test(UUID actor, long id) {
        Target target = targets().stream().filter(t -> t.id() == id).findFirst()
                .orElseThrow(() -> new RequestException(ErrorCodes.NOT_FOUND, "There is no such webhook"));
        String events = target.events().isEmpty() ? "nothing yet"
                : target.events().stream().map(NotificationEvent::label).collect(Collectors.joining(", "));
        JsonObject message = message("Argos is connected", "This channel gets: " + events + ".", "/", COLOR_APPEAL,
                Map.of());
        String error = sender.send(target.url(), message);
        sent(target.id(), error);
        record(actor, "notification_webhook_tested", null, null, null);
        return error;
    }

    /** A case reached the priority Critical. */
    public void criticalCase(long caseId, String player, int score) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("Player", plain(player));
        fields.put("Score", String.valueOf(score));
        publish(NotificationEvent.CRITICAL_CASE, message("Critical case #" + caseId,
                "Someone should look at this case now.", "/cases/" + caseId, COLOR_CRITICAL, fields));
    }

    /**
     * A permanent ban waits for a second person.
     *
     * @param reasons the names of the catalogue's reasons
     */
    public void approval(long caseId, String player, List<String> reasons, String decider, String justification) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("Player", plain(player));
        fields.put("Reasons", plain(String.join(", ", reasons)));
        fields.put("Verdict by", plain(decider));
        publish(NotificationEvent.APPROVAL, message("Permanent ban to review: case #" + caseId, quote(justification),
                "/cases/" + caseId, COLOR_APPROVAL, fields));
    }

    /** Staff locked an account until its case is decided. */
    public void securityBan(long caseId, String player, String staff, String justification) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("Player", plain(player));
        fields.put("Banned by", plain(staff));
        fields.put("Case", "#" + caseId);
        publish(NotificationEvent.SECURITY_BAN, message("New security ban", quote(justification), "/cases/" + caseId,
                COLOR_PROBLEM, fields));
    }

    public void emergencyOn(String staff, Instant until, String justification) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("Switched on by", plain(staff));
        fields.put("Ends", time(until));
        publish(NotificationEvent.EMERGENCY, message("Emergency mode on", quote(justification), "/manage/emergency",
                COLOR_PROBLEM, fields));
    }

    /** @param staff who switched it off, or {@code null} when its time was over */
    public void emergencyOff(String staff) {
        publish(NotificationEvent.EMERGENCY, message("Emergency mode off", staff == null ? "Its time was over." : null,
                "/manage/emergency", COLOR_GOOD, staff == null ? Map.of() : Map.of("Switched off by", plain(staff))));
    }

    /**
     * Servers that lost their connection and did not come back for a while, in one message.
     *
     * @param since when each was found to be gone, by what to call it, e.g. "Server survival"
     */
    public void serversLost(Map<String, Instant> since) {
        publish(NotificationEvent.SERVER, message(since.size() == 1 ? only(since) + " disconnected"
                : since.size() + " servers disconnected", since.size() == 1
                ? "Since " + time(since.values().iterator().next())
                : lines(since, at -> "since " + time(at)), "/manage/status", COLOR_PROBLEM, Map.of()));
    }

    /**
     * Servers that are back after {@link #serversLost}.
     *
     * @param after how long each was gone, by what to call it
     */
    public void serversBack(Map<String, Duration> after) {
        publish(NotificationEvent.SERVER, message(after.size() == 1 ? only(after) + " is back"
                : after.size() + " servers are back", after.size() == 1
                ? "After " + length(after.values().iterator().next())
                : lines(after, gone -> "after " + length(gone)), "/manage/status", COLOR_GOOD, Map.of()));
    }

    private static String only(Map<String, ?> servers) {
        return servers.keySet().iterator().next();
    }

    private static <T> String lines(Map<String, T> servers, Function<T, String> what) {
        return servers.entrySet().stream()
                .map(server -> "**" + plain(server.getKey()) + "** " + what.apply(server.getValue()))
                .collect(Collectors.joining("\n"));
    }

    /** A player appealed a ban or mute. */
    public void appeal(String player, String punishment, long punishmentId, boolean inGame, String text) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("Player", plain(player));
        fields.put("Punishment", plain(punishment) + " #" + punishmentId);
        fields.put("Sent", inGame ? "with /appeal in game" : "on the appeal page");
        publish(NotificationEvent.APPEAL, message("New appeal", quote(text), "/appeals", COLOR_APPEAL, fields));
    }

    /** A Panoptes rule told staff about a player. */
    public void panoptes(String player, String rule, String text, String note) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("Player", plain(player));
        fields.put("Rule", plain(rule));
        if (note != null && !note.isBlank()) {
            fields.put("Note", plain(note));
        }
        publish(NotificationEvent.PANOPTES, message("Panoptes", quote(text), "/manage/panoptes", COLOR_PANOPTES,
                fields));
    }

    /**
     * A ban wave carried out the verdicts waiting for it.
     *
     * @param startedBy who ran it early, or {@code null} for the schedule
     */
    public void banWave(int issued, int failed, String startedBy) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("Carried out", String.valueOf(issued));
        if (failed > 0) {
            fields.put("Left waiting", String.valueOf(failed));
        }
        fields.put("Started by", startedBy == null ? "The schedule" : plain(startedBy));
        publish(NotificationEvent.BAN_WAVE, message("Ban wave", issued == 1 ? "One verdict was carried out."
                : issued + " verdicts were carried out.", "/manage/waves", COLOR_WAVE, fields));
    }

    private void publish(NotificationEvent event, JsonObject message) {
        AfterCommit.run(() -> executor.execute(() -> deliver(event, message)));
    }

    private void deliver(NotificationEvent event, JsonObject message) {
        try {
            for (Target target : targets()) {
                if (target.events().contains(event)) {
                    sent(target.id(), sender.send(target.url(), message));
                }
            }
        } catch (RuntimeException e) {
            log.warn("Could not send a notification: {}", e.getMessage());
        }
    }

    /** Enabled webhooks with their address; one that cannot be decrypted, e.g. after a new Console key, is left out. */
    private List<Target> targets() {
        return jdbc.sql("SELECT id, url, events FROM notification_webhooks WHERE enabled ORDER BY id")
                .query((rs, row) -> {
                    try {
                        return new Target(rs.getLong("id"), key.decrypt(rs.getString("url")),
                                events(rs.getArray("events")));
                    } catch (IllegalStateException e) {
                        return null;
                    }
                })
                .list()
                .stream()
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    private void sent(long id, String error) {
        if (error == null) {
            jdbc.sql("UPDATE notification_webhooks SET last_sent_at = now(), last_error = NULL WHERE id = ?")
                    .param(id).update();
        } else {
            jdbc.sql("UPDATE notification_webhooks SET last_error = ? WHERE id = ?").params(cut(error, 300), id).update();
        }
    }

    private JsonObject message(String title, String description, String path, int color, Map<String, String> fields) {
        JsonObject embed = new JsonObject();
        embed.addProperty("title", cut(title, 256));
        if (description != null && !description.isBlank()) {
            embed.addProperty("description", cut(description, 2000));
        }
        embed.addProperty("url", publicUrl + path);
        embed.addProperty("color", color);
        embed.addProperty("timestamp", Instant.now().toString());
        JsonArray fieldArray = new JsonArray();
        fields.forEach((name, value) -> {
            JsonObject field = new JsonObject();
            field.addProperty("name", name);
            field.addProperty("value", cut(value, 1000));
            field.addProperty("inline", true);
            fieldArray.add(field);
        });
        embed.add("fields", fieldArray);
        JsonArray embeds = new JsonArray();
        embeds.add(embed);
        JsonObject body = new JsonObject();
        body.addProperty("username", "Argos");
        body.add("embeds", embeds);
        // Nobody is pinged, whatever a player wrote.
        JsonObject mentions = new JsonObject();
        mentions.add("parse", new JsonArray());
        body.add("allowed_mentions", mentions);
        return body;
    }

    /** Text a player wrote, shown as it is: Discord's formatting characters lose their meaning. */
    static String plain(String text) {
        if (text == null) {
            return "?";
        }
        return text.replaceAll("([\\\\*_~`|>#\\[\\]()<@])", "\\\\$1");
    }

    /** Discord shows it in the reader's own time zone. */
    private static String time(Instant at) {
        return "<t:" + at.getEpochSecond() + ":f>";
    }

    private static String length(Duration gone) {
        long minutes = Math.max(1, gone.toMinutes());
        if (minutes < 120) {
            return minutes == 1 ? "1 minute" : minutes + " minutes";
        }
        return gone.toHours() < 48 ? gone.toHours() + " hours" : gone.toDays() + " days";
    }

    private static String quote(String text) {
        return text == null || text.isBlank() ? null : "> " + plain(cut(text.strip(), 1500)).replace("\n", "\n> ");
    }

    private void record(UUID actor, String action, String name, String hint, Set<NotificationEvent> events) {
        JsonObject details = new JsonObject();
        if (name != null) {
            details.addProperty("name", name);
        }
        if (hint != null) {
            details.addProperty("webhook", hint);
        }
        if (events != null) {
            JsonArray array = new JsonArray();
            events.forEach(event -> array.add(event.key()));
            details.add("events", array);
        }
        audit.record(actor, action, null, details);
    }

    private static String name(String name) {
        String clean = name == null ? "" : name.strip();
        if (clean.isEmpty() || clean.length() > MAX_NAME) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Give the webhook a name of up to " + MAX_NAME
                    + " characters, e.g. the channel");
        }
        return clean;
    }

    private static String url(String url) {
        String clean = url == null ? "" : url.strip();
        if (!DISCORD.matcher(clean).matches()) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Paste the webhook URL Discord shows under "
                    + "Channel settings > Integrations > Webhooks; it starts with https://discord.com/api/webhooks/");
        }
        return clean;
    }

    /** Which webhook it is, without the secret part. */
    static String hint(String url) {
        var matcher = DISCORD.matcher(url);
        return matcher.matches() ? "Discord webhook " + matcher.group(1) : "Discord webhook";
    }

    private static Set<NotificationEvent> parse(Collection<String> keys) {
        Set<NotificationEvent> events = EnumSet.noneOf(NotificationEvent.class);
        if (keys != null) {
            for (String key : keys) {
                events.add(NotificationEvent.byKey(key).orElseThrow(() -> new RequestException(
                        ErrorCodes.INVALID_REQUEST, "There is no event " + key)));
            }
        }
        return events;
    }

    private static Set<NotificationEvent> events(Array array) throws SQLException {
        Set<NotificationEvent> events = EnumSet.noneOf(NotificationEvent.class);
        if (array != null) {
            Arrays.stream((String[]) array.getArray()).map(NotificationEvent::byKey)
                    .flatMap(java.util.Optional::stream).forEach(events::add);
        }
        return events;
    }

    private static String array(Set<NotificationEvent> events) {
        return events.stream().map(NotificationEvent::key).collect(Collectors.joining(",", "{", "}"));
    }

    private static String cut(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }
}
