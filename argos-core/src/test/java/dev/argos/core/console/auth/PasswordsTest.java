package dev.argos.core.console.auth;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.argos.core.connections.RequestException;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Which passwords staff may choose. */
class PasswordsTest {

    /** The key only encrypts hashes, which this is not about. */
    private static final Passwords PASSWORDS = new Passwords(null);

    @ParameterizedTest
    @ValueSource(strings = {"passwordpassword", "123456789012", "qwertyuiopas", "qwertzuiopas", "aaaabbbbcccc",
            "iloveminecraft", "Minecraft2024!", "M1necr4ft!2025", "P@ssw0rd2026!", "Summer2026!!", "Alexander1995!",
            "Liverpool2019!", "Moderator2026!", "ArgosConsole2026", "monkey-dragon1"})
    void commonWordsWithSomethingAddedAreRefused(String password) {
        RequestException refused = assertThrows(RequestException.class, () -> PASSWORDS.validate(password, "Steve"));

        assertTrue(refused.getMessage().contains("too easy to guess"), refused.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {TestAccounts.PASSWORD, "blue river chair", "coffee-lamp-tiger", "my dog eats 7 socks",
            "hj4kq9wmx2pz", "kX9#vT2pQz7m", "tR7-bN3-wL8-qF2"})
    void unrelatedWordsAndRandomOnesAreFine(String password) {
        assertDoesNotThrow(() -> PASSWORDS.validate(password, "Steve"));
        assertDoesNotThrow(() -> PASSWORDS.validate(password, null));
    }

    @Test
    void lengthAndThePlayersNameCount() {
        assertThrows(RequestException.class, () -> PASSWORDS.validate(null, "Steve"));
        assertThrows(RequestException.class, () -> PASSWORDS.validate("kX9#vT2pQz7", "Steve"));
        assertThrows(RequestException.class, () -> PASSWORDS.validate("kX9#vT2pQz7m".repeat(22), "Steve"));
        assertThrows(RequestException.class, () -> PASSWORDS.validate("kX9#sTeVeQz7m", "Steve"));
    }

    /** The whole text would take the estimate many seconds. */
    @Test
    void longPasswordFullOfSymbolsIsCheckedQuickly() {
        String password = "4@8({[<369!1|0$5+7%2".repeat(12);

        assertTimeout(Duration.ofSeconds(5), () -> PASSWORDS.validate(password, "Steve"));
    }
}
