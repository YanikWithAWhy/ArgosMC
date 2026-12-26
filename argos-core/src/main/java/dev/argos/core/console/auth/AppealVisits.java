package dev.argos.core.console.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Remembers on the player's side whose appeals a browser may see, so they can come back for the answer without another
 * code; once their ban is lifted, no ban screen would show them one. The token is encrypted with the Console key, so
 * nobody can make one up, and the Core has nothing to store.
 */
@Component
public class AppealVisits {

    public static final Duration LIFETIME = Duration.ofDays(30);

    private final ConsoleKey key;

    AppealVisits(ConsoleKey key) {
        this.key = key;
    }

    public String open(UUID player) {
        return key.encryptAppealVisit(player + " " + Instant.now().plus(LIFETIME).getEpochSecond());
    }

    /** The player a token was made for, while it is valid. */
    public Optional<UUID> find(String token) {
        if (token == null || token.length() > 300) {
            return Optional.empty();
        }
        String[] parts;
        try {
            parts = key.decryptAppealVisit(token).split(" ");
        } catch (IllegalStateException e) {
            // Made up, or from before the Console key was replaced.
            return Optional.empty();
        }
        return Instant.ofEpochSecond(Long.parseLong(parts[1])).isAfter(Instant.now())
                ? Optional.of(UUID.fromString(parts[0])) : Optional.empty();
    }
}
