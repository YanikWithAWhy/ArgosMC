package dev.argos.core.console.auth;

import dev.argos.core.support.ThrottleKeys;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Slows down password guessing: after five failed logins for one name, or twenty from one address, within 15
 * minutes, further attempts are refused until the oldest failure is 15 minutes old. Kept in memory only, and the
 * addresses even there only as {@link ThrottleKeys}.
 */
@Component
public class LoginThrottle {

    static final Duration WINDOW = Duration.ofMinutes(15);
    static final int MAX_PER_ACCOUNT = 5;
    static final int MAX_PER_ADDRESS = 20;

    private final Map<String, Deque<Instant>> failures = new ConcurrentHashMap<>();

    /** @return how long to wait, or {@link Duration#ZERO} if an attempt is allowed */
    public Duration wait(String name, String address, Instant now) {
        Duration account = wait(accountKey(name), MAX_PER_ACCOUNT, now);
        Duration client = wait(addressKey(address), MAX_PER_ADDRESS, now);
        return account.compareTo(client) > 0 ? account : client;
    }

    public void failed(String name, String address, Instant now) {
        add(accountKey(name), now);
        add(addressKey(address), now);
    }

    /** A failure that belongs to the account only, e.g. a wrong number in game, where no address is known. */
    public void failedForAccount(String name, Instant now) {
        add(accountKey(name), now);
    }

    /** How long the address has to wait, for logins that name no account, like with a passkey. */
    public Duration waitForAddress(String address, Instant now) {
        return wait(addressKey(address), MAX_PER_ADDRESS, now);
    }

    public void failedForAddress(String address, Instant now) {
        add(addressKey(address), now);
    }

    /** How long the account has to wait, ignoring addresses. */
    public Duration waitForAccount(String name, Instant now) {
        return wait(accountKey(name), MAX_PER_ACCOUNT, now);
    }

    public void succeeded(String name) {
        failures.remove(accountKey(name));
    }

    private Duration wait(String key, int max, Instant now) {
        Deque<Instant> times = failures.get(key);
        if (times == null) {
            return Duration.ZERO;
        }
        synchronized (times) {
            prune(times, now);
            if (times.size() < max) {
                return Duration.ZERO;
            }
            return Duration.between(now, times.peekFirst().plus(WINDOW));
        }
    }

    private void add(String key, Instant now) {
        Deque<Instant> times = failures.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        synchronized (times) {
            prune(times, now);
            times.addLast(now);
        }
    }

    private static void prune(Deque<Instant> times, Instant now) {
        while (!times.isEmpty() && !times.peekFirst().plus(WINDOW).isAfter(now)) {
            times.removeFirst();
        }
    }

    @Scheduled(fixedDelay = 600_000)
    void forgetOld() {
        Instant now = Instant.now();
        failures.entrySet().removeIf(entry -> {
            synchronized (entry.getValue()) {
                prune(entry.getValue(), now);
                return entry.getValue().isEmpty();
            }
        });
    }

    private static String accountKey(String name) {
        return "name:" + (name == null ? "" : name.strip().toLowerCase(Locale.ROOT));
    }

    private static String addressKey(String address) {
        return "addr:" + ThrottleKeys.address(address);
    }
}
