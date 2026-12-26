package dev.argos.core.console.auth;

import dev.argos.core.CoreProperties;
import jakarta.annotation.PostConstruct;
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
 * account, the Core prints a code to its log at startup. It opens the {@link Onboarding}, and entered during
 * {@code /console setup} it activates the account right away. Whoever can read the Core's log runs the Core anyway.
 */
@Component
class BootstrapCode {

    private static final Logger log = LoggerFactory.getLogger(BootstrapCode.class);
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final ConsoleAccounts accounts;
    private final CoreProperties.Console settings;
    private volatile String code;

    BootstrapCode(ConsoleAccounts accounts, CoreProperties properties) {
        this.accounts = accounts;
        this.settings = properties.console();
    }

    /** Before the Core answers anyone, so nobody who comes early is told that Argos is set up already. */
    @PostConstruct
    void prepare() {
        if (!accounts.anyActiveOwner()) {
            renew();
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    void announce() {
        if (accounts.anyActiveOwner()) {
            spend();
            return;
        }
        boolean pages = BootstrapCode.class.getResource("/static/index.html") != null;
        log.warn(notice(settings.address() + "/onboarding", renew(), pages));
    }

    /**
     * Stands out between the other lines of the log. Of all lines with "bootstrap", the one with the code has to stay
     * the last: the command in the guide and on the onboarding page looks for it.
     *
     * @param pages whether this Core has the Console's pages; one built with {@code -Pargos.skipConsole} does not
     */
    static String notice(String page, String code, boolean pages) {
        String line = "=".repeat(70);
        return """
                No Manager has a Console account yet.

                %1$s

                    ARGOS IS NOT SET UP YET

                    Open this page     %2$s
                    Bootstrap code     %3$s

                    It works once. Until then, every start of the Core makes a new one.
                %4$s
                %1$s
                """.formatted(line, page, code, pages ? "" : """

                    This Core runs without the Console's pages. Start them in another terminal:
                    npm --prefix argos-console run dev
                """);
    }

    /** Makes a new code; the one before stops working. */
    synchronized String renew() {
        SecureRandom random = new SecureRandom();
        StringBuilder value = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            if (i > 0 && i % 4 == 0) {
                value.append('-');
            }
            value.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        code = value.toString();
        return code;
    }

    /** Whether this is the code, without using it up. Case, spaces and dashes do not matter. */
    boolean matches(String candidate) {
        String current = code;
        return current != null && candidate != null && candidate.length() <= 100
                && MessageDigest.isEqual(plain(current), plain(candidate));
    }

    /** Uses up the code if it matches; it works once. */
    synchronized boolean consume(String candidate) {
        return matches(candidate) && spend();
    }

    /**
     * Uses up the code for someone who entered it before.
     *
     * @return whether it was still there
     */
    synchronized boolean spend() {
        boolean spent = code != null;
        code = null;
        return spent;
    }

    private static byte[] plain(String text) {
        return text.toUpperCase(Locale.ROOT).replaceAll("[\\s-]", "").getBytes(StandardCharsets.UTF_8);
    }

    boolean active() {
        return code != null;
    }
}
