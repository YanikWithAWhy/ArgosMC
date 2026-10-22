package dev.argos.core.console.auth;

import dev.argos.core.CoreProperties;
import dev.argos.core.servers.Tokens;
import dev.argos.core.support.Sql;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Repository;

/**
 * Logins to the Console. The browser holds a random token in a cookie; the database only its hash. A session
 * ends after a fixed lifetime, or earlier when it is not used for a while.
 */
@Repository
public class ConsoleSessions {

    private static final int USER_AGENT_LENGTH = 200;
    /** Activity is written at most this often, not on every request. */
    private static final Duration TOUCH_INTERVAL = Duration.ofMinutes(1);

    /** @param id short public id, the start of the token's hash */
    public record Session(String tokenHash, String id, UUID staff, Instant createdAt, Instant expiresAt,
            Instant lastSeenAt, Instant stepUpAt, String userAgent) {
    }

    private final JdbcClient jdbc;
    private final Duration lifetime;
    private final Duration idleTimeout;

    ConsoleSessions(JdbcClient jdbc, CoreProperties properties) {
        this.jdbc = jdbc;
        this.lifetime = properties.console().sessionLifetime();
        this.idleTimeout = properties.console().sessionIdleTimeout();
    }

    /** @return the token for the cookie; it cannot be looked up later */
    String create(UUID staff, String userAgent) {
        String token = Tokens.random(32);
        Instant now = Instant.now();
        jdbc.sql("""
                INSERT INTO console_sessions (token_hash, staff_uuid, expires_at, step_up_at, user_agent)
                VALUES (?, ?, ?, ?, ?)
                """)
                .params(Tokens.hash(token), staff, Sql.utc(now.plus(lifetime)), Sql.utc(now), shorten(userAgent))
                .update();
        return token;
    }

    public Duration lifetime() {
        return lifetime;
    }

    /** The session for a cookie's token, if it has neither expired nor been idle for too long. */
    public Optional<Session> find(String token) {
        if (token == null || token.isBlank() || token.length() > 100) {
            return Optional.empty();
        }
        return jdbc.sql(SELECT + " WHERE token_hash = ? AND expires_at > now() AND last_seen_at > ?")
                .params(Tokens.hash(token), Sql.utc(Instant.now().minus(idleTimeout)))
                .query(ConsoleSessions::map)
                .optional();
    }

    public void touch(Session session) {
        if (session.lastSeenAt().isBefore(Instant.now().minus(TOUCH_INTERVAL))) {
            jdbc.sql("UPDATE console_sessions SET last_seen_at = now() WHERE token_hash = ?")
                    .param(session.tokenHash())
                    .update();
        }
    }

    void stepUp(String tokenHash) {
        jdbc.sql("UPDATE console_sessions SET step_up_at = now() WHERE token_hash = ?").param(tokenHash).update();
    }

    public List<Session> of(UUID staff) {
        return jdbc.sql(SELECT + " WHERE staff_uuid = ? AND expires_at > now() ORDER BY last_seen_at DESC")
                .param(staff)
                .query(ConsoleSessions::map)
                .list();
    }

    void delete(String tokenHash) {
        jdbc.sql("DELETE FROM console_sessions WHERE token_hash = ?").param(tokenHash).update();
    }

    /** Ends one of the staff member's sessions by its public id. */
    boolean delete(UUID staff, String id) {
        return jdbc.sql("DELETE FROM console_sessions WHERE staff_uuid = ? AND left(token_hash, 12) = ?")
                .params(staff, id)
                .update() > 0;
    }

    /** Logs the staff member out everywhere, optionally except the session in use. */
    int deleteAll(UUID staff, String exceptTokenHash) {
        return jdbc.sql("DELETE FROM console_sessions WHERE staff_uuid = ? AND token_hash <> ?")
                .params(staff, exceptTokenHash == null ? "" : exceptTokenHash)
                .update();
    }

    @Scheduled(fixedDelay = 3_600_000, initialDelay = 60_000)
    void purgeExpired() {
        jdbc.sql("DELETE FROM console_sessions WHERE expires_at < now() OR last_seen_at < ?")
                .param(Sql.utc(Instant.now().minus(idleTimeout)))
                .update();
        jdbc.sql("DELETE FROM console_setup_tokens WHERE expires_at < now() - interval '1 day'").update();
    }

    private static final String SELECT = """
            SELECT token_hash, staff_uuid, created_at, expires_at, last_seen_at, step_up_at, user_agent
            FROM console_sessions
            """;

    private static Session map(ResultSet rs, int row) throws SQLException {
        String hash = rs.getString("token_hash");
        return new Session(hash, hash.substring(0, 12), rs.getObject("staff_uuid", UUID.class),
                Sql.instant(rs, "created_at"), Sql.instant(rs, "expires_at"), Sql.instant(rs, "last_seen_at"),
                Sql.instant(rs, "step_up_at"), rs.getString("user_agent"));
    }

    private static String shorten(String text) {
        if (text == null) {
            return null;
        }
        return text.length() <= USER_AGENT_LENGTH ? text : text.substring(0, USER_AGENT_LENGTH);
    }
}
