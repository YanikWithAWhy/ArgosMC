package dev.argos.protocol;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Locale;

/**
 * The code on the ban screen that opens the Core's appeal page. Only someone who can log in with an account gets to
 * see its ban screen, so whoever knows the code owns the account. Whatever checks the login makes it up and tells the
 * Core, so nobody waits for the Core at login.
 */
public final class AppealCode {

    /** How long a code works after the ban screen showed it. */
    public static final Duration VALID = Duration.ofMinutes(15);

    /** Without letters and digits that look alike in the game's font: it cannot be copied from the ban screen. */
    private static final String ALPHABET = "ACDEFHJKLMNPQRTUVWXY23456789";
    private static final int GROUP = 4;
    private static final SecureRandom RANDOM = new SecureRandom();

    private AppealCode() {
    }

    /** A new code as people read it, like {@code K7QM-4XPD}. */
    public static String random() {
        StringBuilder code = new StringBuilder(2 * GROUP + 1);
        for (int i = 0; i < 2 * GROUP; i++) {
            if (i == GROUP) {
                code.append('-');
            }
            code.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }

    /**
     * The code without what does not matter when someone types it: case, spaces and dashes, and letters mistaken for a
     * digit that looks like them.
     *
     * @return {@code null} if it cannot be a code
     */
    public static String normalize(String typed) {
        if (typed == null || typed.length() > 40) {
            return null;
        }
        String code = typed.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT)
                .replace('B', '8').replace('S', '5').replace('Z', '2').replace('G', '6');
        return code.length() == 2 * GROUP && code.chars().allMatch(letter -> ALPHABET.indexOf(letter) >= 0) ? code : null;
    }
}
