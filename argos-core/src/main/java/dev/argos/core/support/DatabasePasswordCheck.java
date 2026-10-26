package dev.argos.core.support;

import jakarta.annotation.PostConstruct;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Refuses to start with no database password, or with the placeholder from {@code deploy/.env.example}. The local
 * test network and the tests bring their own database and switch this off.
 */
@Component
class DatabasePasswordCheck {

    private static final Set<String> PLACEHOLDERS = Set.of("change-me", "argos");

    private final String password;
    private final boolean skip;

    DatabasePasswordCheck(@Value("${spring.datasource.password:}") String password,
            @Value("${argos.core.skip-db-password-check:false}") boolean skip) {
        this.password = password;
        this.skip = skip;
    }

    @PostConstruct
    void check() {
        if (skip) {
            return;
        }
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("No database password set. Set ARGOS_DB_PASSWORD to the password of "
                    + "the Argos database user.");
        }
        if (PLACEHOLDERS.contains(password.strip().toLowerCase(java.util.Locale.ROOT))) {
            throw new IllegalStateException("The database password is still the placeholder '" + password.strip()
                    + "'. Choose a long random password for ARGOS_DB_PASSWORD.");
        }
    }
}
