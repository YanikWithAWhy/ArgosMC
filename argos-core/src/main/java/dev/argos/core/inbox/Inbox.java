package dev.argos.core.inbox;

import dev.argos.core.staff.Permission;
import dev.argos.core.staff.Role;
import dev.argos.core.staff.StaffDirectory;
import dev.argos.core.support.Sql;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The bell in the Console: news for one staff member about their own cases, the cases they follow, and what waits
 * for them, such as a verdict to review or an appeal to answer. Each piece of news goes only to staff whose role may
 * see what it is about, never to the one who did it, and not if they muted its {@link #TOPICS topic}. Written in the
 * transaction of what happened, so news of something that was rolled back never arrives.
 */
@Component
public class Inbox {

    /**
     * What news can be about, for the settings: own cases, followed cases, assignments, second approvals, ban waves,
     * appeals and Console access. News about a case one has counts as own, even if one follows it too.
     */
    public static final List<String> TOPICS = List.of("own.report", "own.note", "own.verdict", "own.reopened",
            "case.assigned", "case.taken_over", "followed.report", "followed.note", "followed.verdict",
            "followed.reopened", "review.request", "review.answer", "wave.done", "appeal.new", "access.request");

    /** The topic of news sent to someone directly, by its kind. */
    private static final Map<String, String> DIRECT = Map.of("assigned", "case.assigned", "taken_over",
            "case.taken_over", "approval", "review.request", "approved", "review.answer", "declined",
            "review.answer", "wave", "wave.done", "appeal", "appeal.new", "access", "access.request");

    /** A case one follows, for the settings page. */
    public record Followed(long caseId, String player, String status, Instant since) {
    }

    /** News is kept this long, read or not. */
    static final Duration KEPT = Duration.ofDays(90);
    /** A page of the bell. */
    public static final int PAGE = 30;

    /**
     * @param actor who did it; {@code null} for Argos
     * @param link where a click leads in the Console
     */
    public record Item(long id, String kind, Long caseId, UUID actor, String actorName, String text, String link,
            Instant createdAt, boolean read) {
    }

    private final JdbcClient jdbc;
    private final StaffDirectory staff;

    Inbox(JdbcClient jdbc, StaffDirectory staff) {
        this.jdbc = jdbc;
        this.staff = staff;
    }

    /** To whoever has the case and everyone who follows it, if they may see cases. */
    public void aboutCase(long caseId, UUID actor, String kind, String text) {
        Map<UUID, String> to = new LinkedHashMap<>();
        jdbc.sql("SELECT assignee_uuid FROM cases WHERE id = ? AND assignee_uuid IS NOT NULL").param(caseId)
                .query(UUID.class).optional().ifPresent(assignee -> to.put(assignee, "own." + kind));
        jdbc.sql("SELECT staff_uuid FROM case_followers WHERE case_id = ?").param(caseId).query(UUID.class).list()
                .forEach(follower -> to.putIfAbsent(follower, "followed." + kind));
        to.forEach((person, topic) -> send(person, actor, kind, topic, caseId, text, caseLink(caseId),
                role -> role.has(Permission.CASES_VIEW)));
    }

    /** To one staff member, about a case. */
    public void toPerson(UUID person, UUID actor, String kind, long caseId, String text) {
        send(person, actor, kind, topicOf(kind), caseId, text, caseLink(caseId),
                role -> role.has(Permission.CASES_VIEW));
    }

    /** To one staff member, about something else than a case. */
    public void toPerson(UUID person, UUID actor, String kind, String text, String link, Permission needed) {
        send(person, actor, kind, topicOf(kind), null, text, link, role -> role.has(needed));
    }

    /** To every active staff member whose role passes the test, e.g. those who may approve a verdict. */
    public void toStaff(Predicate<Role> who, UUID actor, String kind, Long caseId, String text, String link) {
        for (var member : staff.active()) {
            send(member.id(), actor, kind, topicOf(kind), caseId, text, link, who);
        }
    }

    private static String topicOf(String kind) {
        return DIRECT.getOrDefault(kind, kind);
    }

    /** To every active staff member whose role has the permission. */
    public void toPermission(Permission permission, UUID actor, String kind, Long caseId, String text, String link) {
        toStaff(role -> role.has(permission), actor, kind, caseId, text, link);
    }

    private void send(UUID person, UUID actor, String kind, String topic, Long caseId, String text, String link,
            Predicate<Role> may) {
        if (person == null || person.equals(actor)) {
            return;
        }
        Optional<Role> role = staff.roleOf(person);
        if (role.isEmpty() || !may.test(role.get()) || muted(person).contains(topic)) {
            return;
        }
        jdbc.sql("""
                INSERT INTO staff_notifications (staff_uuid, kind, case_id, actor_uuid, text, link)
                VALUES (?, ?, ?, ?, ?, ?)
                """)
                .params(person, kind, caseId, actor, text, link)
                .update();
    }

    public static String caseLink(long caseId) {
        return "/cases/" + caseId;
    }

    /** The newest news first, before {@code before} if given. */
    public List<Item> of(UUID person, Long before) {
        return jdbc.sql("""
                SELECT n.id, n.kind, n.case_id, n.actor_uuid, a.name AS actor_name, n.text, n.link, n.created_at,
                       n.read_at IS NOT NULL AS read
                FROM staff_notifications n LEFT JOIN players a ON a.uuid = n.actor_uuid
                WHERE n.staff_uuid = ? AND (?::bigint IS NULL OR n.id < ?)
                ORDER BY n.id DESC LIMIT ?
                """)
                .params(person, before, before, PAGE)
                .query((rs, row) -> new Item(rs.getLong("id"), rs.getString("kind"),
                        rs.getObject("case_id", Long.class), rs.getObject("actor_uuid", UUID.class),
                        rs.getString("actor_name"), rs.getString("text"), rs.getString("link"),
                        Sql.instant(rs, "created_at"), rs.getBoolean("read")))
                .list();
    }

    public int unread(UUID person) {
        return jdbc.sql("SELECT count(*) FROM staff_notifications WHERE staff_uuid = ? AND read_at IS NULL")
                .param(person).query(Integer.class).single();
    }

    /** Marks these as read, or all of the person's when {@code ids} is {@code null}. */
    public void read(UUID person, List<Long> ids) {
        if (ids == null) {
            jdbc.sql("UPDATE staff_notifications SET read_at = now() WHERE staff_uuid = ? AND read_at IS NULL")
                    .param(person).update();
            return;
        }
        for (long id : ids) {
            jdbc.sql("""
                    UPDATE staff_notifications SET read_at = now() WHERE id = ? AND staff_uuid = ? AND read_at IS NULL
                    """)
                    .params(id, person).update();
        }
    }

    public boolean follows(UUID person, long caseId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM case_followers WHERE case_id = ? AND staff_uuid = ?)")
                .params(caseId, person).query(Boolean.class).single();
    }

    public void follow(UUID person, long caseId, boolean on) {
        if (on) {
            jdbc.sql("INSERT INTO case_followers (case_id, staff_uuid) VALUES (?, ?) ON CONFLICT DO NOTHING")
                    .params(caseId, person).update();
        } else {
            jdbc.sql("DELETE FROM case_followers WHERE case_id = ? AND staff_uuid = ?").params(caseId, person)
                    .update();
        }
    }

    /** The topics the person does not want to hear about. */
    public List<String> muted(UUID person) {
        return jdbc.sql("SELECT muted FROM inbox_settings WHERE staff_uuid = ?").param(person)
                .query((rs, row) -> List.of((String[]) rs.getArray("muted").getArray()))
                .optional()
                .orElse(List.of());
    }

    /** Keeps what the person does not want to hear about; unknown topics are left out. */
    public List<String> mute(UUID person, List<String> topics) {
        List<String> known = topics == null ? List.of() : topics.stream().filter(TOPICS::contains).distinct().toList();
        jdbc.sql("""
                INSERT INTO inbox_settings (staff_uuid, muted, updated_at) VALUES (?, ?::text[], now())
                ON CONFLICT (staff_uuid) DO UPDATE SET muted = EXCLUDED.muted, updated_at = now()
                """)
                .params(person, "{" + String.join(",", known) + "}")
                .update();
        return known;
    }

    /** The cases the person follows, newest first. */
    public List<Followed> following(UUID person) {
        return jdbc.sql("""
                SELECT f.case_id, p.name, c.status, f.since
                FROM case_followers f JOIN cases c ON c.id = f.case_id JOIN players p ON p.uuid = c.target_uuid
                WHERE f.staff_uuid = ?
                ORDER BY f.since DESC LIMIT 200
                """)
                .param(person)
                .query((rs, row) -> new Followed(rs.getLong("case_id"), rs.getString("name"), rs.getString("status"),
                        Sql.instant(rs, "since")))
                .list();
    }

    /** Drops what is older than {@link #KEPT}. */
    public int purge() {
        return jdbc.sql("DELETE FROM staff_notifications WHERE created_at < now() - ?::interval")
                .param(KEPT.toSeconds() + " seconds").update();
    }
}
