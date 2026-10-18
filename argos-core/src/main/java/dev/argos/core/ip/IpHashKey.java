package dev.argos.core.ip;

import dev.argos.core.CoreProperties;
import dev.argos.protocol.IpHasher;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The secret behind all IP hashes. It lives in a file next to the Core, never in the database, so a database
 * leak alone reveals no addresses.
 */
@Component
public class IpHashKey {

    private static final Logger log = LoggerFactory.getLogger(IpHashKey.class);

    private final String base64;
    private final IpHasher hasher;

    public IpHashKey(CoreProperties properties) throws IOException {
        Path file = properties.ipHashKeyFile().toAbsolutePath();
        if (Files.notExists(file)) {
            create(file);
        }
        this.base64 = Files.readString(file).trim();
        this.hasher = IpHasher.fromBase64(base64);
    }

    public IpHasher hasher() {
        return hasher;
    }

    /** Sent to servers that check logins, so they can match IP bans themselves. */
    public String base64() {
        return base64;
    }

    private static void create(Path file) throws IOException {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        Files.createDirectories(file.getParent());
        Files.writeString(file, Base64.getEncoder().encodeToString(key));
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException e) {
            // Not a POSIX file system, e.g. Windows.
        }
        log.warn("Created a new IP hash key in {}. Back it up apart from the database: without it, stored IP "
                + "hashes can no longer be matched.", file);
    }
}
