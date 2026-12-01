package dev.argos.core.players;

import dev.argos.core.support.Sql;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Accounts that played from the same internet connection, by its hashed address. How sure a link is depends on how
 * many accounts used that connection lately and whether it is a VPN or hosting provider, which strangers share.
 * Family and friends share connections too, so a link is a hint for staff, never proof on its own.
 */
@Component
public class AltLinks {

    /** From this strength on, two accounts count as linked: for the risk score, Panoptes and the Console. */
    public static final double LINKED = 0.7;
    /** A connection used by this many accounts or fewer links them strongly. */
    static final int FEW = 4;
    /** Up to this many, as in a shared flat or a school, the links are of medium strength. */
    static final int MANY = 10;
    /** A connection used by more accounts than this links nobody new, e.g. a Geyser server without real addresses. */
    static final int CROWD = 20;
    /** The time in which the accounts of a connection are counted. */
    static final Duration RECENT = Duration.ofDays(30);

    static final double STRONG = 0.9;
    static final double MEDIUM = 0.5;
    static final double WEAK = 0.2;

    /**
     * @param confidence of the strongest connection the two share
     * @param banned banned right now, by a ban or an IP ban
     * @param staffRole the account's staff role, or {@code null}
     * @param openCase the account's open case, or {@code null}
     */
    public record Link(UUID account, String name, double confidence, Instant firstSeen, Instant lastSeen,
            boolean banned, String staffRole, Long openCase) {

        public boolean strong() {
            return confidence >= LINKED;
        }
    }

    static final String BACKFILLED_KEY = "alt_links_backfilled";

    private static final Logger log = LoggerFactory.getLogger(AltLinks.class);

    private final JdbcClient jdbc;

    AltLinks(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Once after the update that brought links: links the sessions from before, so they count right away. */
    @EventListener(ApplicationReadyEvent.class)
    void backfillOnce() {
        boolean done = jdbc.sql("SELECT EXISTS (SELECT 1 FROM core_settings WHERE key = ?)").param(BACKFILLED_KEY)
                .query(Boolean.class).single();
        if (done) {
            return;
        }
        int addresses = linkAll();
        jdbc.sql("""
                INSERT INTO core_settings (key, value) VALUES (?, jsonb_build_object('at', now()))
                ON CONFLICT (key) DO NOTHING
                """)
                .param(BACKFILLED_KEY)
                .update();
        log.info("Linked the accounts of {} shared connections from earlier sessions", addresses);
    }

    /** How strong a link through a connection is, from how many accounts used it lately and whether it is a VPN. */
    static double strength(int accounts, boolean vpn) {
        if (vpn || accounts > MANY) {
            return WEAK;
        }
        return accounts > FEW ? MEDIUM : STRONG;
    }

    /** The player started a session from this connection: links them with everyone else who played from it. */
    public void refresh(UUID player, long ipHashId) {
        link(ipHashId, player);
    }

    /** Links everyone who played from the same connection, e.g. for the sessions from before links existed. */
    public int linkAll() {
        List<Long> addresses = jdbc.sql("""
                SELECT ip_hash_id FROM sessions WHERE ip_hash_id IS NOT NULL
                GROUP BY ip_hash_id HAVING count(DISTINCT player_uuid) BETWEEN 2 AND ?
                """)
                .param(CROWD)
                .query(Long.class)
                .list();
        addresses.forEach(address -> link(address, null));
        return addresses.size();
    }

    /** @param player only the links of this player; {@code null} for every pair of the connection */
    private void link(long ipHashId, UUID player) {
        record Use(int accounts, boolean vpn) {
        }
        Use use = jdbc.sql("""
                SELECT coalesce(h.vpn, false) AS vpn,
                       (SELECT count(DISTINCT s.player_uuid) FROM sessions s
                        WHERE s.ip_hash_id = h.id AND s.started_at > now() - ?::interval) AS accounts
                FROM ip_hashes h WHERE h.id = ?
                """)
                .params(RECENT.toSeconds() + " seconds", ipHashId)
                .query((rs, row) -> new Use(rs.getInt("accounts"), rs.getBoolean("vpn")))
                .optional()
                .orElse(null);
        if (use == null) {
            return;
        }
        double strength = strength(use.accounts(), use.vpn());
        // A connection that got busier links its earlier pairs less strongly too.
        jdbc.sql("UPDATE alt_links SET confidence = ? WHERE ip_hash_id = ? AND confidence <> ?::real")
                .params(strength, ipHashId, strength)
                .update();
        if (use.accounts() > CROWD) {
            return;
        }
        jdbc.sql("""
                WITH users AS (
                    SELECT player_uuid, min(started_at) AS first_seen, max(started_at) AS last_seen
                    FROM sessions WHERE ip_hash_id = ?
                    GROUP BY player_uuid ORDER BY max(started_at) DESC LIMIT ?
                )
                INSERT INTO alt_links (account_a, account_b, ip_hash_id, confidence, first_seen, last_seen)
                SELECT a.player_uuid, b.player_uuid, ?, ?, greatest(a.first_seen, b.first_seen),
                       greatest(a.last_seen, b.last_seen)
                FROM users a JOIN users b ON a.player_uuid < b.player_uuid
                JOIN players pa ON pa.uuid = a.player_uuid JOIN players pb ON pb.uuid = b.player_uuid
                WHERE ?::uuid IS NULL OR a.player_uuid = ? OR b.player_uuid = ?
                ON CONFLICT (account_a, account_b, ip_hash_id) DO UPDATE SET confidence = EXCLUDED.confidence,
                    first_seen = least(alt_links.first_seen, EXCLUDED.first_seen),
                    last_seen = greatest(alt_links.last_seen, EXCLUDED.last_seen)
                """)
                .params(ipHashId, CROWD, ipHashId, strength, player, player, player)
                .update();
    }

    /** Everyone linked with the player: banned accounts first, then the strongest links. */
    public List<Link> linked(UUID player) {
        return jdbc.sql("""
                WITH mine AS (
                    SELECT CASE WHEN account_a = ? THEN account_b ELSE account_a END AS other, confidence, first_seen,
                           last_seen
                    FROM alt_links WHERE account_a = ? OR account_b = ?
                ), pairs AS (
                    SELECT other, max(confidence) AS confidence, min(first_seen) AS first_seen,
                           max(last_seen) AS last_seen
                    FROM mine GROUP BY other
                )
                SELECT p.other, pl.name, p.confidence, p.first_seen, p.last_seen,
                       EXISTS (SELECT 1 FROM punishments x
                               WHERE x.target_uuid = p.other AND x.revoked_at IS NULL AND x.type IN ('BAN', 'IP_BAN')
                                 AND x.starts_at <= now() AND (x.ends_at IS NULL OR x.ends_at > now())) AS banned,
                       (SELECT r.name FROM staff s JOIN staff_roles r ON r.id = s.role_id
                        WHERE s.uuid = p.other) AS staff_role,
                       (SELECT c.id FROM cases c WHERE c.target_uuid = p.other AND c.status <> 'CLOSED'
                        ORDER BY c.id DESC LIMIT 1) AS open_case
                FROM pairs p JOIN players pl ON pl.uuid = p.other
                ORDER BY banned DESC, p.confidence DESC, p.last_seen DESC
                LIMIT 100
                """)
                .params(player, player, player)
                .query((rs, row) -> new Link(rs.getObject("other", UUID.class), rs.getString("name"),
                        Math.round(rs.getDouble("confidence") * 100) / 100.0, Sql.instant(rs, "first_seen"),
                        Sql.instant(rs, "last_seen"), rs.getBoolean("banned"), rs.getString("staff_role"),
                        rs.getObject("open_case", Long.class)))
                .list();
    }

    /** The names of the banned accounts the player is strongly linked with. */
    public List<String> bannedPartners(UUID player) {
        return linked(player).stream().filter(link -> link.banned() && link.strong()).map(Link::name).toList();
    }

    /** The accounts strongly linked with the player, e.g. to look at their scores again after a ban. */
    public List<UUID> strongPartners(UUID player) {
        return linked(player).stream().filter(Link::strong).map(Link::account).toList();
    }
}
