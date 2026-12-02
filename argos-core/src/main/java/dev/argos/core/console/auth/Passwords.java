package dev.argos.core.console.auth;

import com.nulabinc.zxcvbn.Zxcvbn;
import dev.argos.core.connections.RequestException;
import dev.argos.protocol.rpc.ErrorCodes;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Hashes Console passwords with PBKDF2-HMAC-SHA256 at 600,000 iterations, as OWASP recommends. Hashes carry the
 * algorithm's id, so a stronger one can be added later without invalidating existing passwords. They are stored
 * encrypted with the {@link ConsoleKey}, so whoever has only the database cannot even start guessing.
 */
@Component
public class Passwords {

    private static final Logger log = LoggerFactory.getLogger(Passwords.class);

    public static final int MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 256;
    /** Guesses a password must withstand. At 600,000 iterations a fast graphics card needs over a week for them. */
    private static final double MIN_GUESSES = 1e10;
    /** Only the start is looked at: the estimate takes seconds for a long text full of symbols. */
    private static final int ESTIMATED_LENGTH = 32;
    private static final String ID = "pbkdf2-sha256";

    private final ConsoleKey key;
    private final PasswordEncoder encoder;
    /** Checked against when the account does not exist, so a wrong name takes as long as a wrong password. */
    private final String dummyHash;

    Passwords(ConsoleKey key) {
        this.key = key;
        Pbkdf2PasswordEncoder pbkdf2 = new Pbkdf2PasswordEncoder("", 16, 600_000,
                Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256);
        this.encoder = new DelegatingPasswordEncoder(ID, Map.of(ID, pbkdf2));
        this.dummyHash = encoder.encode("argos-dummy-password");
    }

    /** @return the encrypted hash, as it is stored */
    public String hash(String password) {
        return key.encryptPasswordHash(encoder.encode(password));
    }

    /** @param stored what {@link #hash} returned, or {@code null} if the account does not exist */
    public boolean matches(String password, String stored) {
        if (password == null) {
            return false;
        }
        String hash = stored == null ? null : decrypt(stored);
        if (hash == null) {
            encoder.matches(password, dummyHash);
            return false;
        }
        return encoder.matches(password, hash);
    }

    /** An unreadable hash counts as a wrong password, so the answer does not tell that the account exists. */
    private String decrypt(String stored) {
        try {
            return key.decryptPasswordHash(stored);
        } catch (IllegalStateException e) {
            log.error("Could not read a Console password hash, so its owner cannot log in. If the Console key was "
                    + "lost, reset the account with --reset-console=<name>; otherwise put the old key back.", e);
            return null;
        }
    }

    /** Refuses passwords that are too short, too long, contain the player's name or are easy to guess. */
    public void validate(String password, String playerName) {
        if (password == null || password.length() < MIN_LENGTH) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Use at least " + MIN_LENGTH + " characters");
        }
        if (password.length() > MAX_LENGTH) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Use at most " + MAX_LENGTH + " characters");
        }
        String lower = password.toLowerCase(Locale.ROOT);
        if (playerName != null && lower.contains(playerName.toLowerCase(Locale.ROOT))) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "Do not use your Minecraft name in the password");
        }
        if (guesses(password, playerName) < MIN_GUESSES) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "This password is too easy to guess. Use a few "
                    + "unrelated words, or let a password manager make one up");
        }
    }

    /**
     * How many guesses someone needs who tries common passwords, names and words first, also with a year or a symbol
     * behind them and with letters swapped for digits.
     */
    private static double guesses(String password, String playerName) {
        String start = password.substring(0, Math.min(password.length(), ESTIMATED_LENGTH));
        List<String> obvious = playerName == null ? List.of("argos") : List.of("argos", playerName);
        // Made anew each time: the word lists load in an instant, but would take over 10 MB if they were kept.
        return new Zxcvbn().measure(start, obvious).getGuesses();
    }
}
