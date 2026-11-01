package dev.argos.core.status;

import jakarta.annotation.PostConstruct;
import java.net.InetAddress;
import java.net.UnknownHostException;
import org.springframework.boot.actuate.autoconfigure.web.server.ManagementPortType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Refuses to start when health and metrics could be reached from other machines without a token: on the Console's
 * own port, which faces the internet, or on a management port that listens beyond this machine. The command line
 * tools start no web server and skip this, so a locked-out Manager can still be helped.
 */
@Component
@ConditionalOnWebApplication
class ManagementPortCheck {

    /** {@code openssl rand -hex 32} gives 64 characters; shorter ones are too easy to guess. */
    static final int MINIMUM_TOKEN_LENGTH = 32;

    private final Environment environment;

    ManagementPortCheck(Environment environment) {
        this.environment = environment;
    }

    @PostConstruct
    void check() {
        String token = environment.getProperty("argos.core.management-token", "").strip();
        if (!token.isEmpty() && token.length() < MINIMUM_TOKEN_LENGTH) {
            throw new IllegalStateException("ARGOS_MANAGEMENT_TOKEN is shorter than " + MINIMUM_TOKEN_LENGTH
                    + " characters. Create one with: openssl rand -hex 32");
        }
        ManagementPortType type = ManagementPortType.get(environment);
        if (type == ManagementPortType.SAME) {
            throw new IllegalStateException("Health and metrics would be served on the Console's port. Set "
                    + "ARGOS_MANAGEMENT_PORT to a port of their own, e.g. 8081.");
        }
        String address = environment.getProperty("management.server.address", "").strip();
        if (type == ManagementPortType.DIFFERENT && token.isEmpty() && !isLoopback(address)) {
            throw new IllegalStateException("Health and metrics listen on " + (address.isEmpty() ? "every address"
                    : address) + " without a token. Set ARGOS_MANAGEMENT_TOKEN (openssl rand -hex 32) and give it "
                    + "to your Prometheus, or set ARGOS_MANAGEMENT_ADDRESS back to 127.0.0.1.");
        }
    }

    private static boolean isLoopback(String address) {
        if (address.isEmpty()) {
            return false;
        }
        try {
            return InetAddress.getByName(address).isLoopbackAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
