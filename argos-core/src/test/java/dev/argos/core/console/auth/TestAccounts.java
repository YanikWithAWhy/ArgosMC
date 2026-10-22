package dev.argos.core.console.auth;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Creates Console accounts directly, without going through setup, for tests. */
@Component
public class TestAccounts {

    public static final String PASSWORD = "correct horse battery staple";

    private final ConsoleAccounts accounts;
    private final ConsoleKey key;
    private final Passwords passwords;
    private final BackupCodes backupCodes;

    TestAccounts(ConsoleAccounts accounts, ConsoleKey key, Passwords passwords, BackupCodes backupCodes) {
        this.accounts = accounts;
        this.key = key;
        this.passwords = passwords;
        this.backupCodes = backupCodes;
    }

    /** An approved account; the returned secret makes TOTP codes. */
    public byte[] createActive(UUID staff) {
        byte[] secret = Totp.newSecret();
        accounts.create(staff, passwords.hash(PASSWORD), key.encrypt(Totp.base32(secret)), 0,
                ConsoleAccounts.Status.ACTIVE, staff);
        return secret;
    }

    /** An approved account with the given password and Base32 TOTP secret, for the dev seed. */
    public void createActive(UUID staff, String password, String base32Secret) {
        accounts.create(staff, passwords.hash(password), key.encrypt(base32Secret), 0, ConsoleAccounts.Status.ACTIVE,
                staff);
    }

    public List<String> backupCodes(UUID staff) {
        return backupCodes.regenerate(staff);
    }

    /** A valid code that was not used yet, as long as no more than two are needed within 30 seconds. */
    public static String code(byte[] secret, int stepsAhead) {
        return Totp.code(secret, Totp.step(Instant.now()) + stepsAhead);
    }

    public static String code(String base32Secret, int stepsAhead) {
        return code(Totp.fromBase32(base32Secret), stepsAhead);
    }
}
