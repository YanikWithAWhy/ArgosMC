package dev.argos.core.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import dev.argos.core.servers.Tokens;
import org.junit.jupiter.api.Test;

class ThrottleKeysTest {

    @Test
    void tellsAddressesApartWithoutBeingAPlainHash() {
        assertEquals(ThrottleKeys.address("203.0.113.7"), ThrottleKeys.address("203.0.113.7"));
        assertNotEquals(ThrottleKeys.address("203.0.113.7"), ThrottleKeys.address("203.0.113.8"));
        assertNotEquals(Tokens.hash("203.0.113.7"), ThrottleKeys.address("203.0.113.7"));
    }

    @Test
    void unknownAddressesShareOne() {
        assertEquals(ThrottleKeys.address(""), ThrottleKeys.address(null));
    }
}
