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
        @DefaultValue Appeals appeals,
        @DefaultValue Geoip geoip) {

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
     * @param pluginUrl address the servers' plugins connect to; null for {@code /agent} under the public one.
     *     They differ while {@code npm run dev} serves the Console.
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
            URI pluginUrl,
            @DefaultValue("data/console.key") Path keyFile,
            @DefaultValue("12h") Duration sessionLifetime,
            @DefaultValue("2h") Duration sessionIdleTimeout,
            @DefaultValue("10m") Duration stepUpWindow,
            @DefaultValue("10m") Duration setupLinkLifetime,
            @DefaultValue("true") boolean inGameConfirmation) {

        public boolean secure() {
            return "https".equalsIgnoreCase(publicUrl.getScheme());
        }

        /** The Console's address without a slash at the end, to put paths behind. */
        public String address() {
            return publicUrl.toString().replaceAll("/+$", "");
        }

        /** Where the servers' plugins find the Core. */
        public String pluginAddress() {
            return pluginUrl != null ? pluginUrl.toString() : address().replaceFirst("(?i)^http", "ws") + "/agent";
        }
    }

    /**
     * @param enabled banned and muted players may appeal: on the Core's appeal page ({@code /appeal} under the
     *     public address) and, when muted, with {@code /appeal} in game
     */
    public record Appeals(@DefaultValue("false") boolean enabled) {
    }

    /**
     * Country, provider and VPN use of players' addresses, looked up in MaxMind's databases on this machine. No
     * address is sent anywhere for it.
     *
     * @param directory where the databases ({@code .mmdb}) are kept; files put there by hand are used as well
     * @param accountId MaxMind account ID; together with {@code licenseKey}, the Core downloads the databases itself
     * @param licenseKey MaxMind license key, made on the account page at maxmind.com
     * @param editions the databases to download; {@code GeoIP2-Anonymous-IP} needs a paid subscription
     * @param updateInterval a downloaded database older than this is replaced by the current one
     * @param hostingAsns networks (AS numbers) that count as VPN or hosting, on top of the built-in ones
     */
    public record Geoip(
            @DefaultValue("data/geoip") Path directory,
            String accountId,
            String licenseKey,
            @DefaultValue({"GeoLite2-Country", "GeoLite2-ASN"}) List<String> editions,
            @DefaultValue("3d") Duration updateInterval,
            List<Long> hostingAsns) {

        public Geoip {
            accountId = accountId == null || accountId.isBlank() ? null : accountId.strip();
            licenseKey = licenseKey == null || licenseKey.isBlank() ? null : licenseKey.strip();
            editions = List.copyOf(editions);
            hostingAsns = hostingAsns == null ? List.of() : List.copyOf(hostingAsns);
        }

        /** Whether the Core downloads and updates the databases itself. */
        public boolean downloads() {
            return accountId != null && licenseKey != null;
        }

        /** Without the license key, which must not end up in a log. */
        @Override
        public String toString() {
            return "Geoip[directory=" + directory + ", accountId=" + accountId + ", licenseKey="
                    + (licenseKey == null ? null : "***") + ", editions=" + editions + ", updateInterval="
                    + updateInterval + ", hostingAsns=" + hostingAsns + "]";
        }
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
