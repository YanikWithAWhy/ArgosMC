package dev.argos.core;

import dev.argos.protocol.ServerRole;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param ipHashKeyFile key for hashing IP addresses; created on first start. Keep a backup apart from the
 *     database: without it, stored hashes can no longer be matched.
 */
@ConfigurationProperties("argos.core")
public record CoreProperties(
        List<BootstrapServer> bootstrapServers,
        @DefaultValue("data/ip-hash.key") Path ipHashKeyFile,
        @DefaultValue Punishments punishments,
        @DefaultValue Cases cases,
        @DefaultValue Console console,
        @DefaultValue Retention retention,
        @DefaultValue Appeals appeals) {

    public CoreProperties {
        bootstrapServers = bootstrapServers == null ? List.of() : List.copyOf(bootstrapServers);
    }

    /** A server whose token comes from the configuration instead of the Console. Meant for development only. */
    public record BootstrapServer(String name, ServerRole role, String token) {
    }

    /** @param combine how the durations of several reasons of the same kind add up */
    public record Punishments(@DefaultValue("SUM") DurationCombination combine) {
    }

    public enum DurationCombination {
        SUM,
        LONGEST
    }

    /** @param autoOpenRisk risk from which Argos opens a case by itself, e.g. after many anticheat flags */
    public record Cases(@DefaultValue("35") int autoOpenRisk) {
    }

    /**
     * @param publicUrl address staff open the Console at, used in setup links. Cookies are only sent over HTTPS
     *     when it starts with {@code https}.
     * @param keyFile key that encrypts the staff's TOTP secrets; created on first start. Back it up with the IP
     *     hash key: without it, every staff member has to set up their account again.
     * @param sessionLifetime a login ends after this time at the latest
     * @param sessionIdleTimeout a login ends after this time without any request
     * @param stepUpWindow how long a fresh code unlocks sensitive actions, e.g. approving accounts
     * @param setupLinkLifetime how long a link from {@code /console setup} works
     * @param inGameConfirmation let staff confirm a login by typing the number the Console shows in game, instead
     *     of a code.
     *     Turn it off on networks in offline mode, where anyone can join under any name.
     */
    public record Console(
            @DefaultValue("http://localhost:8080") URI publicUrl,
            @DefaultValue("data/console.key") Path keyFile,
            @DefaultValue("12h") Duration sessionLifetime,
            @DefaultValue("2h") Duration sessionIdleTimeout,
            @DefaultValue("10m") Duration stepUpWindow,
            @DefaultValue("10m") Duration setupLinkLifetime,
            @DefaultValue("true") boolean inGameConfirmation) {

        public boolean secure() {
            return "https".equalsIgnoreCase(publicUrl.getScheme());
        }
    }

    /**
     * @param enabled banned and muted players may appeal: on the Core's appeal page ({@code /appeal} under the
     *     public address) and, when muted, with {@code /appeal} in game
     */
    public record Appeals(@DefaultValue("false") boolean enabled) {
    }

    /** How long data is kept. Punishments, reports and cases follow their own rules. */
    public record Retention(
            @DefaultValue("30d") Duration events,
            @DefaultValue("90d") Duration sessions,
            @DefaultValue("90d") Duration flags,
            @DefaultValue("365d") Duration ipHashes,
            @DefaultValue("365d") Duration auditLog) {
    }
}
