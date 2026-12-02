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
    void neighboursHaveDifferentHashes() throws Exception {
        assertNotEquals(hasher.hash(InetAddress.getByName("203.0.113.7")),
                hasher.hash(InetAddress.getByName("203.0.113.8")));
    }

    /** Stored hashes and IP bans stop matching if this ever changes. */
    @Test
    void hashesStayTheSameAcrossVersions() throws Exception {
        assertEquals("a75156414e0f4a2e0be765d2550f4deaf3569eb603bc61cfb899ac30f51d894c",
                hasher.hash(InetAddress.getByName("203.0.113.7")));
        assertEquals("b7167c6d9a2a20515144175b7574473d939358e1f90f6936c24a022f28c1ca32",
                hasher.hash(InetAddress.getByName("2001:db8:1:2::1")));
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
