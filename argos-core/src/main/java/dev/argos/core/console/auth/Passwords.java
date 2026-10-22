package dev.argos.core.console.auth;

import dev.argos.core.connections.RequestException;
import dev.argos.protocol.rpc.ErrorCodes;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Hashes Console passwords with PBKDF2-HMAC-SHA256 at 600,000 iterations, as OWASP recommends. Hashes carry the
 * algorithm's id, so a stronger one can be added later without invalidating existing passwords.
 */
@Component
public class Passwords {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 256;
    private static final String ID = "pbkdf2-sha256";
    private static final Set<String> COMMON = Set.of("passwordpassword", "123456789012", "qwertzuiopas",
            "qwertyuiopas", "minecraftminecraft", "password1234", "iloveminecraft");

    private final PasswordEncoder encoder;
    /** Checked against when the account does not exist, so a wrong name takes as long as a wrong password. */
    private final String dummyHash;

    Passwords() {
        Pbkdf2PasswordEncoder pbkdf2 = new Pbkdf2PasswordEncoder("", 16, 600_000,
                Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256);
        this.encoder = new DelegatingPasswordEncoder(ID, Map.of(ID, pbkdf2));
        this.dummyHash = encoder.encode("argos-dummy-password");
    }

    public String hash(String password) {
        return encoder.encode(password);
    }

    public boolean matches(String password, String hash) {
        if (password == null) {
            return false;
        }
        if (hash == null) {
            encoder.matches(password, dummyHash);
            return false;
        }
        return encoder.matches(password, hash);
    }

    /** Refuses passwords that are too short, too long, the player's name or a well-known one. */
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
        if (COMMON.contains(lower) || lower.chars().distinct().count() < 4) {
            throw new RequestException(ErrorCodes.INVALID_REQUEST, "This password is too easy to guess");
        }
    }
}
