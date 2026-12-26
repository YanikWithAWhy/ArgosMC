package dev.argos.core.console.auth;

import dev.argos.core.CoreProperties;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The secret that protects staff logins at rest: it encrypts TOTP secrets and the hashes of passwords, and keys the
 * hashes of backup codes. It also seals what the appeal page leaves in a player's browser. It lives in a file next to the Core, never in the database, and is never sent to any
 * server. A database leak alone therefore gives nobody a working second factor, nor a hash to guess passwords with.
 */
@Component
public class ConsoleKey {

    private static final Logger log = LoggerFactory.getLogger(ConsoleKey.class);
    private static final String VERSION = "v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec encryptionKey;
    private final SecretKeySpec passwordKey;
    private final SecretKeySpec appealKey;
    private final SecretKeySpec macKey;
    private final SecureRandom random = new SecureRandom();

    public ConsoleKey(CoreProperties properties) throws IOException {
        Path file = properties.console().keyFile().toAbsolutePath();
        if (Files.notExists(file)) {
            create(file);
        }
        byte[] master = Base64.getDecoder().decode(Files.readString(file).trim());
        if (master.length < 32) {
            throw new IllegalStateException(file + " does not hold a valid Console key");
        }
        this.encryptionKey = new SecretKeySpec(derive(master, "argos totp encryption"), "AES");
        this.passwordKey = new SecretKeySpec(derive(master, "argos password hashes"), "AES");
        this.appealKey = new SecretKeySpec(derive(master, "argos appeal visits"), "AES");
        this.macKey = new SecretKeySpec(derive(master, "argos backup codes"), "HmacSHA256");
    }

    public String encrypt(String plain) {
        return encrypt(encryptionKey, plain);
    }

    /** @throws IllegalStateException if the value was not encrypted with this key */
    public String decrypt(String stored) {
        return decrypt(encryptionKey, stored);
    }

    String encryptPasswordHash(String hash) {
        return encrypt(passwordKey, hash);
    }

    /** @throws IllegalStateException if the hash was not encrypted with this key */
    String decryptPasswordHash(String stored) {
        return decrypt(passwordKey, stored);
    }

    String encryptAppealVisit(String visit) {
        return encrypt(appealKey, visit);
    }

    /** @throws IllegalStateException if this Core did not make the value */
    String decryptAppealVisit(String token) {
        return decrypt(appealKey, token);
    }

    private String encrypt(SecretKeySpec with, String plain) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, with, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return VERSION + Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + encrypted.length)
                    .put(iv).put(encrypted).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM is not available", e);
        }
    }

    private static String decrypt(SecretKeySpec with, String stored) {
        if (stored == null || !stored.startsWith(VERSION)) {
            throw new IllegalStateException("Not an encrypted value");
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(stored.substring(VERSION.length()));
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, with, new GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES));
            return new String(cipher.doFinal(bytes, IV_BYTES, bytes.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Could not decrypt a stored secret; was the Console key replaced?", e);
        }
    }

    /** Keyed hash, e.g. of a backup code. */
    public String mac(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(macKey);
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is not available", e);
        }
    }

    private static byte[] derive(byte[] master, String purpose) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(master, "HmacSHA256"));
            return mac.doFinal(purpose.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is not available", e);
        }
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
        log.warn("Created a new Console key in {}. Back it up together with the IP hash key: without it, every "
                + "staff member has to set up their Console account again.", file);
    }
}
