package dev.argos.protocol;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Keyed hashes of IP addresses. Argos never stores an address, only these hashes, which still let it find
 * accounts that share an address or a subnet. The Core and every login-checking server must use the same key,
 * otherwise IP bans do not match.
 */
public final class IpHasher {

    private static final String ALGORITHM = "HmacSHA256";
    private static final byte FULL_ADDRESS = 0;
    private static final byte SUBNET = 1;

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
        return hmac(FULL_ADDRESS, address.getAddress());
    }

    /** Hash of the /24 (IPv4) or /64 (IPv6) network the address belongs to. */
    public String subnetHash(InetAddress address) {
        byte[] bytes = address.getAddress();
        int keep = address instanceof Inet4Address ? 3 : 8;
        Arrays.fill(bytes, keep, bytes.length, (byte) 0);
        return hmac(SUBNET, bytes);
    }

    private String hmac(byte kind, byte[] address) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            mac.update(kind);
            return HexFormat.of().formatHex(mac.doFinal(address));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }
}
