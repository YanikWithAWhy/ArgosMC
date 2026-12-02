package dev.argos.protocol;

import java.net.InetAddress;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Keyed hashes of IP addresses. Argos never stores an address, only these hashes, which still let it find
 * accounts that share an address. The Core and every login-checking server must use the same key,
 * otherwise IP bans do not match.
 */
public final class IpHasher {

    private static final String ALGORITHM = "HmacSHA256";
    /** Comes before the address in every hash; without it, stored hashes and IP bans would not match any more. */
    private static final byte PREFIX = 0;

    private final SecretKeySpec key;

    public IpHasher(byte[] key) {
        if (key.length < 16) {
            throw new IllegalArgumentException("IP hash key must have at least 16 bytes");
        }
        this.key = new SecretKeySpec(key.clone(), ALGORITHM);
    }

    public static IpHasher fromBase64(String key) {
        return new IpHasher(Base64.getDecoder().decode(key));
    }

    /** Hash of the exact address. */
    public String hash(InetAddress address) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            mac.update(PREFIX);
            return HexFormat.of().formatHex(mac.doFinal(address.getAddress()));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }
}
