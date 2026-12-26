package dev.argos.core.appeals;

import dev.argos.core.servers.Tokens;
import dev.argos.protocol.AppealCode;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The codes on the ban screens of the last minutes and whose they are. Each one works once. They live in memory only:
 * after a restart of the Core, joining again gives a new one.
 */
@Component
public class AppealCodes {

    /** More than one, so a client that keeps reconnecting does not void the code its player is typing. */
    static final int PER_PLAYER = 20;

    private record Entry(UUID player, Instant expiresAt) {
    }

    /** By the hash of the code, like every other secret the Core remembers. */
    private final Map<String, Entry> codes = new ConcurrentHashMap<>();

    /** @return when the code stops working, or empty if this is not a code */
    public Optional<Instant> add(UUID player, String code, Duration valid) {
        String normalized = AppealCode.normalize(code);
        if (player == null || normalized == null) {
            return Optional.empty();
        }
        Instant expiresAt = Instant.now().plus(valid);
        codes.put(Tokens.hash(normalized), new Entry(player, expiresAt));
        List<Map.Entry<String, Entry>> own = codes.entrySet().stream()
                .filter(entry -> entry.getValue().player().equals(player))
                .sorted(Comparator.comparing(entry -> entry.getValue().expiresAt()))
                .toList();
        own.stream().limit(Math.max(0, own.size() - PER_PLAYER)).forEach(entry -> codes.remove(entry.getKey()));
        return Optional.of(expiresAt);
    }

    /** Uses the code up. @return whose ban screen showed it, or empty if it does not work (any more) */
    public Optional<UUID> redeem(String code) {
        String normalized = AppealCode.normalize(code);
        if (normalized == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(codes.remove(Tokens.hash(normalized)))
                .filter(entry -> entry.expiresAt().isAfter(Instant.now()))
                .map(Entry::player);
    }

    @Scheduled(fixedDelay = 300_000)
    void forgetExpired() {
        Instant now = Instant.now();
        codes.values().removeIf(entry -> !entry.expiresAt().isAfter(now));
    }
}
