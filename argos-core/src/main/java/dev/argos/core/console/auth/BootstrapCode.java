package dev.argos.core.console.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Lets the first Manager in without anyone to approve them. While no Manager has an active Console
 * account, the Core prints a code to its log at startup; entering it during setup activates the account right
 * away. Whoever can read the Core's log runs the Core anyway.
 */
@Component
class BootstrapCode {

    private static final Logger log = LoggerFactory.getLogger(BootstrapCode.class);
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final ConsoleAccounts accounts;
    private volatile String code;

    BootstrapCode(ConsoleAccounts accounts) {
        this.accounts = accounts;
    }

    @EventListener(ApplicationReadyEvent.class)
    void announce() {
        if (accounts.anyActiveOwner()) {
            return;
        }
        SecureRandom random = new SecureRandom();
        StringBuilder value = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            if (i > 0 && i % 4 == 0) {
                value.append('-');
            }
            value.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        code = value.toString();
        log.warn("No Manager has a Console account yet. Give a player the role Manager "
                + "(--set-role=<name> --role=manager), let them run /console setup in game and enter this "
                + "bootstrap code during setup: {}", code);
    }

    /** Uses up the code if it matches; it works once. */
    synchronized boolean consume(String candidate) {
        String current = code;
        if (current == null || candidate == null) {
            return false;
        }
        boolean matches = MessageDigest.isEqual(current.getBytes(StandardCharsets.UTF_8),
                candidate.strip().toUpperCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
        if (matches) {
            code = null;
        }
        return matches;
    }

    boolean active() {
        return code != null;
    }
}
