package dev.argos.core.console.auth;

import dev.argos.core.servers.Tokens;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Logins between the password and the second factor. Kept in memory: a Core restart only means typing the
 * password again.
 */
@Component
class LoginChallenges {

    static final Duration LIFETIME = Duration.ofMinutes(5);
    static final int MAX_CODE_ATTEMPTS = 5;
    private static final int OPTIONS = 3;

    private final Map<String, Challenge> challenges = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    /** All state changes go through the synchronized methods. */
    static final class Challenge {
        final String id;
        final UUID staff;
        final String name;
        final Instant expiresAt;
        private int codeAttempts;
        private Integer number;
        private List<Integer> options = List.of();
        private boolean confirmed;
        private boolean finished;

        Challenge(String id, UUID staff, String name, Instant expiresAt) {
            this.id = id;
            this.staff = staff;
            this.name = name;
            this.expiresAt = expiresAt;
        }

        /** @return whether another code may be tried */
        synchronized boolean countCodeAttempt() {
            codeAttempts++;
            return codeAttempts <= MAX_CODE_ATTEMPTS && !finished;
        }

        synchronized int number() {
            return number == null ? -1 : number;
        }

        synchronized List<Integer> options() {
            return options;
        }

        synchronized boolean confirmed() {
            return confirmed;
        }

        synchronized boolean finished() {
            return finished;
        }

        /** Marks the challenge as used for a session; only works once. */
        synchronized boolean finish() {
            if (finished) {
                return false;
            }
            finished = true;
            return true;
        }
    }

    Challenge create(UUID staff, String name) {
        Challenge challenge = new Challenge(Tokens.random(18), staff, name, Instant.now().plus(LIFETIME));
        challenges.put(challenge.id, challenge);
        return challenge;
    }

    Optional<Challenge> find(String id) {
        if (id == null) {
            return Optional.empty();
        }
        Challenge challenge = challenges.get(id);
        if (challenge == null || Instant.now().isAfter(challenge.expiresAt)) {
            return Optional.empty();
        }
        return Optional.of(challenge);
    }

    /** Picks the number the Console shows and the options the player chooses from in game. */
    void prepareConfirmation(Challenge challenge) {
        synchronized (challenge) {
            if (challenge.number != null) {
                return;
            }
            List<Integer> options = new ArrayList<>();
            while (options.size() < OPTIONS) {
                int option = 10 + random.nextInt(90);
                if (!options.contains(option)) {
                    options.add(option);
                }
            }
            challenge.number = options.get(random.nextInt(OPTIONS));
            Collections.sort(options);
            challenge.options = List.copyOf(options);
        }
    }

    /** One try: a wrong number ends the challenge. */
    boolean confirm(String id, UUID staff, int number) {
        Optional<Challenge> found = find(id).filter(challenge -> challenge.staff.equals(staff));
        if (found.isEmpty()) {
            return false;
        }
        Challenge challenge = found.get();
        synchronized (challenge) {
            if (challenge.finished || challenge.confirmed || challenge.number == null) {
                return false;
            }
            if (challenge.number != number) {
                challenge.finished = true;
                return false;
            }
            challenge.confirmed = true;
            return true;
        }
    }

    void remove(String id) {
        challenges.remove(id);
    }

    @Scheduled(fixedDelay = 60_000)
    void forgetExpired() {
        Instant now = Instant.now();
        challenges.values().removeIf(challenge -> now.isAfter(challenge.expiresAt));
    }
}
