package dev.argos.core.console.auth;

import dev.argos.core.servers.Tokens;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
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
    /** Confirmations in game a staff member gets at most in {@link #PROMPT_WINDOW}, against prompt fatigue. */
    static final int MAX_PROMPTS = 3;
    static final Duration PROMPT_WINDOW = Duration.ofMinutes(15);

    private final Map<String, Challenge> challenges = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<Instant>> prompts = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    /** All state changes go through the synchronized methods. */
    static final class Challenge {
        final String id;
        final UUID staff;
        final String name;
        final Instant expiresAt;
        private int codeAttempts;
        private Integer number;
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

    /** Picks the four-digit number the Console shows and the player types in game. */
    void prepareConfirmation(Challenge challenge) {
        synchronized (challenge) {
            if (challenge.number == null) {
                challenge.number = 1000 + random.nextInt(9000);
            }
        }
    }

    /** Counts a prompt in game; false once the staff member got {@link #MAX_PROMPTS} lately. */
    boolean allowPrompt(UUID staff, Instant now) {
        Deque<Instant> recent = prompts.computeIfAbsent(staff, ignored -> new ArrayDeque<>());
        synchronized (recent) {
            while (!recent.isEmpty() && recent.peekFirst().isBefore(now.minus(PROMPT_WINDOW))) {
                recent.removeFirst();
            }
            if (recent.size() >= MAX_PROMPTS) {
                return false;
            }
            recent.addLast(now);
            return true;
        }
    }

    /** One try: a wrong number, or saying it was not them, ends the challenge. */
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
        prompts.values().removeIf(recent -> {
            synchronized (recent) {
                return recent.isEmpty() || recent.peekLast().isBefore(now.minus(PROMPT_WINDOW));
            }
        });
    }
}
