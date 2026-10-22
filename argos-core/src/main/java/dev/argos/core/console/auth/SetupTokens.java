package dev.argos.core.console.auth;

import dev.argos.core.servers.Tokens;
import dev.argos.core.support.Sql;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The one-time links {@code /console setup} hands out. */
@Repository
class SetupTokens {

    record SetupToken(String tokenHash, UUID staff, String encryptedSecret, Instant expiresAt) {
    }

    private final JdbcClient jdbc;

    SetupTokens(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** A new link; earlier unused links of the staff member stop working. */
    String create(UUID staff, Duration lifetime) {
        jdbc.sql("DELETE FROM console_setup_tokens WHERE staff_uuid = ? AND used_at IS NULL").param(staff).update();
        String token = Tokens.random(24);
        jdbc.sql("INSERT INTO console_setup_tokens (token_hash, staff_uuid, expires_at) VALUES (?, ?, ?)")
                .params(Tokens.hash(token), staff, Sql.utc(Instant.now().plus(lifetime)))
                .update();
        return token;
    }

    Optional<SetupToken> find(String token) {
        if (token == null || token.isBlank() || token.length() > 100) {
            return Optional.empty();
        }
        return jdbc.sql("""
                SELECT token_hash, staff_uuid, totp_secret, expires_at FROM console_setup_tokens
                WHERE token_hash = ? AND used_at IS NULL AND expires_at > now()
                """)
                .param(Tokens.hash(token))
                .query((rs, row) -> new SetupToken(rs.getString("token_hash"), rs.getObject("staff_uuid", UUID.class),
                        rs.getString("totp_secret"), Sql.instant(rs, "expires_at")))
                .optional();
    }

    /** Keeps the secret chosen when the link was first opened, so reloading the page shows the same QR code. */
    void storeSecret(String tokenHash, String encryptedSecret) {
        jdbc.sql("UPDATE console_setup_tokens SET totp_secret = ? WHERE token_hash = ? AND totp_secret IS NULL")
                .params(encryptedSecret, tokenHash)
                .update();
    }

    /** @return whether the link was still unused; it can only be used once */
    boolean use(String tokenHash) {
        return jdbc.sql("UPDATE console_setup_tokens SET used_at = now() WHERE token_hash = ? AND used_at IS NULL")
                .param(tokenHash)
                .update() > 0;
    }
}
