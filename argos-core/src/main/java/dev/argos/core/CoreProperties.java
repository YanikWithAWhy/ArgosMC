package dev.argos.core;

import dev.argos.protocol.ServerRole;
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
        @DefaultValue Retention retention) {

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

    /** How long data is kept. Punishments, reports and cases follow their own rules. */
    public record Retention(
            @DefaultValue("30d") Duration events,
            @DefaultValue("90d") Duration sessions,
            @DefaultValue("90d") Duration flags,
            @DefaultValue("365d") Duration ipHashes,
            @DefaultValue("365d") Duration auditLog) {
    }
}
