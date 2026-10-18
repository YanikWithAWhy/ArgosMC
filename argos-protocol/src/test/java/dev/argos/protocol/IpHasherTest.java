package dev.argos.protocol;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.InetAddress;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class IpHasherTest {

    private final IpHasher hasher = new IpHasher(key((byte) 1));

    @Test
    void sameAddressGivesSameHash() throws Exception {
        assertEquals(hasher.hash(InetAddress.getByName("203.0.113.7")),
                hasher.hash(InetAddress.getByName("203.0.113.7")));
    }

    @Test
    void neighboursShareTheSubnetButNotTheAddress() throws Exception {
        InetAddress first = InetAddress.getByName("203.0.113.7");
        InetAddress second = InetAddress.getByName("203.0.113.200");

        assertNotEquals(hasher.hash(first), hasher.hash(second));
        assertEquals(hasher.subnetHash(first), hasher.subnetHash(second));
    }

    @Test
    void ipv6SubnetIsSlash64() throws Exception {
        assertEquals(hasher.subnetHash(InetAddress.getByName("2001:db8:1:2::1")),
                hasher.subnetHash(InetAddress.getByName("2001:db8:1:2:ffff::9")));
        assertNotEquals(hasher.subnetHash(InetAddress.getByName("2001:db8:1:2::1")),
                hasher.subnetHash(InetAddress.getByName("2001:db8:1:3::1")));
    }

    @Test
    void subnetHashDiffersFromAddressHash() throws Exception {
        InetAddress network = InetAddress.getByName("203.0.113.0");

        assertNotEquals(hasher.hash(network), hasher.subnetHash(network));
    }

    @Test
    void anotherKeyGivesAnotherHash() throws Exception {
        InetAddress address = InetAddress.getByName("203.0.113.7");

        assertNotEquals(hasher.hash(address), new IpHasher(key((byte) 2)).hash(address));
    }

    @Test
    void rejectsShortKey() {
        assertThrows(IllegalArgumentException.class, () -> new IpHasher(new byte[8]));
    }

    private static byte[] key(byte fill) {
        byte[] key = new byte[32];
        Arrays.fill(key, fill);
        return key;
    }
}
