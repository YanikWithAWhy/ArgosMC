package dev.argos.core.ip;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Lookups in MaxMind databases written by {@link MmdbWriter}. */
class GeoIpTest {

    @TempDir
    Path directory;

    @Test
    void withoutDatabasesEverythingIsUnknown() throws IOException {
        GeoIp geoIp = new GeoIp(directory.resolve("missing"), new HostingNetworks(List.of()));

        assertEquals(IpInfo.UNKNOWN, geoIp.lookup(address("1.2.3.4")));
        assertTrue(geoIp.databases().isEmpty());
    }

    @Test
    void countryAndProviderComeFromTheirDatabases() throws IOException {
        writeCountryAndAsn();
        GeoIp geoIp = new GeoIp(directory, new HostingNetworks(List.of()));

        IpInfo home = geoIp.lookup(address("5.6.7.8"));
        assertEquals(new IpInfo(3320, "Deutsche Telekom AG", "DE", false), home);
        assertEquals(List.of("GeoLite2-ASN", "GeoLite2-Country"),
                geoIp.databases().stream().map(GeoIp.Database::type).toList());
    }

    @Test
    void aHostingNetworkCountsAsVpn() throws IOException {
        writeCountryAndAsn();
        GeoIp geoIp = new GeoIp(directory, new HostingNetworks(List.of(64500L)));

        IpInfo hetzner = geoIp.lookup(address("1.2.3.4"));
        assertEquals(24940, hetzner.asn());
        assertEquals("FI", hetzner.country(), "the registered country stands in for a missing one");
        assertTrue(hetzner.vpn(), "a built-in hosting network");
        assertTrue(geoIp.lookup(address("9.8.7.6")).vpn(), "a network added in the configuration");
    }

    @Test
    void anAddressInNoDatabaseStaysUnknown() throws IOException {
        writeCountryAndAsn();
        GeoIp geoIp = new GeoIp(directory, new HostingNetworks(List.of()));

        IpInfo nowhere = geoIp.lookup(address("10.0.0.1"));
        assertNull(nowhere.country());
        assertNull(nowhere.asn());
        assertNull(nowhere.vpn(), "without a network, nothing is known about VPN use");
        assertEquals(IpInfo.UNKNOWN, geoIp.lookup(address("2001:db8::1")), "IPv6 in IPv4-only databases");
    }

    @Test
    void theAnonymousIpDatabaseRecognisesVpnsOnAnyNetwork() throws IOException {
        writeCountryAndAsn();
        new MmdbWriter("GeoIP2-Anonymous-IP")
                .add("5.6.7.8/32", Map.of("is_anonymous", true, "is_anonymous_vpn", true))
                .write(directory.resolve("GeoIP2-Anonymous-IP.mmdb"));
        GeoIp geoIp = new GeoIp(directory, new HostingNetworks(List.of()));

        assertTrue(geoIp.lookup(address("5.6.7.8")).vpn());
        assertFalse(geoIp.lookup(address("5.6.7.9")).vpn(), "not in the database: no VPN");
        assertTrue(geoIp.lookup(address("1.2.3.4")).vpn(), "the hosting networks still count");
    }

    @Test
    void reloadPicksUpNewDatabasesAndSkipsBrokenFiles() throws IOException {
        Files.writeString(directory.resolve("broken.mmdb"), "not a database");
        GeoIp geoIp = new GeoIp(directory, new HostingNetworks(List.of()));
        assertEquals(IpInfo.UNKNOWN, geoIp.lookup(address("5.6.7.8")));

        writeCountryAndAsn();
        geoIp.reload();

        assertEquals("DE", geoIp.lookup(address("5.6.7.8")).country());
        assertEquals(2, geoIp.databases().size());
    }

    private void writeCountryAndAsn() throws IOException {
        new MmdbWriter("GeoLite2-Country")
                .add("5.6.7.0/24", Map.of("country", Map.of("iso_code", "DE")))
                .add("1.2.3.0/24", Map.of("registered_country", Map.of("iso_code", "FI")))
                .write(directory.resolve("GeoLite2-Country.mmdb"));
        new MmdbWriter("GeoLite2-ASN")
                .add("5.6.7.0/24", Map.of("autonomous_system_number", 3320L,
                        "autonomous_system_organization", "Deutsche Telekom AG"))
                .add("1.2.3.0/24", Map.of("autonomous_system_number", 24940L,
                        "autonomous_system_organization", "Hetzner Online GmbH"))
                .add("9.8.7.0/24", Map.of("autonomous_system_number", 64500L,
                        "autonomous_system_organization", "Example Hosting"))
                .write(directory.resolve("GeoLite2-ASN.mmdb"));
    }

    private static InetAddress address(String literal) {
        return InetAddress.ofLiteral(literal);
    }
}
