package dev.argos.core.console.auth;

import jakarta.annotation.PostConstruct;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Encrypts the password hashes of accounts from before the Core did so itself, also of those who never log in again.
 * Runs before the web server starts, so logins only ever meet encrypted hashes.
 */
@Component
class PasswordHashUpgrade {

    private static final Logger log = LoggerFactory.getLogger(PasswordHashUpgrade.class);

    private record OldHash(UUID staff, String hash, String totpSecret) {
    }

    private final JdbcClient jdbc;
    private final ConsoleKey key;

    PasswordHashUpgrade(JdbcClient jdbc, ConsoleKey key) {
        this.jdbc = jdbc;
        this.key = key;
    }

    @PostConstruct
    void encryptOldHashes() {
        // Plain hashes start with the algorithm's id in braces, encrypted ones with the version of the encryption.
        List<OldHash> old = jdbc.sql("""
                SELECT staff_uuid, password_hash, totp_secret FROM console_accounts WHERE password_hash LIKE '{%'
                """)
                .query((rs, row) -> new OldHash(rs.getObject("staff_uuid", UUID.class), rs.getString("password_hash"),
                        rs.getString("totp_secret")))
                .list();
        int encrypted = 0;
        for (OldHash account : old) {
            if (keyFits(account)) {
                encrypted += jdbc.sql("""
                        UPDATE console_accounts SET password_hash = ? WHERE staff_uuid = ? AND password_hash = ?
                        """)
                        .params(key.encryptPasswordHash(account.hash()), account.staff(), account.hash())
                        .update();
            }
        }
        if (encrypted > 0) {
            log.info("Encrypted the password hashes of {} Console accounts with the Console key", encrypted);
        }
        if (encrypted < old.size()) {
            log.error("The Console key does not fit {} Console accounts, so their passwords do not work. Put the old "
                    + "key back and restart the Core, or reset them with --reset-console=<name>.", old.size() - encrypted);
        }
    }

    /**
     * Whether this is the key the account was made with. With a new one, e.g. because the data directory was not
     * mounted, encrypting would make the password unusable for good once the right key is back.
     */
    private boolean keyFits(OldHash account) {
        try {
            key.decrypt(account.totpSecret());
            return true;
        } catch (IllegalStateException e) {
            return false;
        }
    }
}
