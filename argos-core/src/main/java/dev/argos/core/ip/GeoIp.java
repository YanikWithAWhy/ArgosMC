package dev.argos.core.ip;

import com.maxmind.db.CHMCache;
import com.maxmind.db.Reader;
import dev.argos.core.CoreProperties;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Country, provider and VPN use of an address, from MaxMind databases in {@code data/geoip}: a Country or City
 * database for the country, the ASN database for the provider, and the paid Anonymous IP database for VPNs where
 * there is one. Besides, a network of a hosting or VPN provider ({@link HostingNetworks}) counts as VPN. Lookups
 * happen on this machine. Without databases, everything stays unknown.
 */
@Component
public class GeoIp implements IpIntelligence {

    private static final Logger log = LoggerFactory.getLogger(GeoIp.class);
    /** Fields of the Anonymous IP database; any of them makes the address a VPN. */
    private static final List<String> ANONYMOUS_FLAGS = List.of("is_anonymous", "is_anonymous_vpn",
            "is_hosting_provider", "is_public_proxy", "is_residential_proxy", "is_tor_exit_node");

    /** A database as the status page lists it, e.g. {@code GeoLite2-ASN}. */
    public record Database(String type, Instant builtAt) {
    }

    private enum Kind {
        COUNTRY,
        ASN,
        ANONYMOUS;

        static Kind of(String databaseType) {
            if (databaseType.contains("Anonymous-IP")) {
                return ANONYMOUS;
            }
            if (databaseType.endsWith("-ASN") || databaseType.endsWith("-ISP")) {
                return ASN;
            }
            if (databaseType.contains("Country") || databaseType.contains("City")) {
                return COUNTRY;
            }
            return null;
        }
    }

    private record Opened(Kind kind, Reader reader, Database database) {
    }

    private record Readers(Reader country, Reader asn, Reader anonymous, List<Database> databases) {

        static final Readers NONE = new Readers(null, null, null, List.of());
    }

    private final Path directory;
    private final HostingNetworks hosting;
    private volatile Readers readers = Readers.NONE;

    @Autowired
    GeoIp(CoreProperties properties, HostingNetworks hosting) {
        this(properties.geoip().directory(), hosting);
        if (readers.databases().isEmpty() && !properties.geoip().downloads()) {
            log.info("GeoIP is not set up: country, provider and VPN use of players stay unknown. Set "
                    + "ARGOS_MAXMIND_ACCOUNT_ID and ARGOS_MAXMIND_LICENSE_KEY, or put MaxMind databases into {}",
                    directory.toAbsolutePath());
        }
    }

    GeoIp(Path directory, HostingNetworks hosting) {
        this.directory = directory;
        this.hosting = hosting;
        reload();
    }

    /**
     * Opens the databases in the directory again, e.g. after an update. Of several databases of one kind, the
     * newest counts. Lookups go on meanwhile with the databases opened before.
     */
    public synchronized void reload() {
        List<Opened> opened = new ArrayList<>();
        for (Path file : files()) {
            try {
                // Read into memory: a mapped file could not be replaced on Windows while it is open.
                Reader reader = new Reader(file.toFile(), Reader.FileMode.MEMORY, new CHMCache());
                String type = reader.getMetadata().databaseType();
                Kind kind = Kind.of(type);
                if (kind == null) {
                    log.warn("Ignoring {}: Argos does not use {} databases", file.getFileName(), type);
                    continue;
                }
                opened.add(new Opened(kind, reader, new Database(type, reader.getMetadata().buildTime())));
            } catch (IOException | RuntimeException e) {
                log.warn("Ignoring {}: not a readable MaxMind database ({})", file.getFileName(), e.getMessage());
            }
        }
        // The readers replaced here hold no file and are left to the garbage collector, since a lookup may still
        // be using one.
        readers = new Readers(newest(opened, Kind.COUNTRY), newest(opened, Kind.ASN), newest(opened, Kind.ANONYMOUS),
                opened.stream().map(Opened::database).sorted(Comparator.comparing(Database::type)).toList());
        if (!opened.isEmpty()) {
            log.info("GeoIP databases: {}", String.join(", ", readers.databases().stream()
                    .map(database -> database.type() + " of " + database.builtAt()).toList()));
        }
    }

    /** The databases in use. */
    public List<Database> databases() {
        return readers.databases();
    }

    @Override
    public IpInfo lookup(InetAddress address) {
        Readers current = readers;
        String country = null;
        Map<String, Object> geo = read(current.country(), address);
        if (geo != null) {
            country = isoCode(geo.get("country"));
            if (country == null) {
                country = isoCode(geo.get("registered_country"));
            }
        }
        Integer asn = null;
        String provider = null;
        Map<String, Object> network = read(current.asn(), address);
        if (network != null) {
            asn = asn(network.get("autonomous_system_number"));
            provider = network.get("autonomous_system_organization") instanceof String name ? name : null;
        }
        Boolean vpn = asn == null ? null : hosting.contains(asn);
        Map<String, Object> anonymous = read(current.anonymous(), address);
        if (anonymous != null) {
            vpn = Boolean.TRUE.equals(vpn)
                    || ANONYMOUS_FLAGS.stream().anyMatch(flag -> Boolean.TRUE.equals(anonymous.get(flag)));
        }
        return new IpInfo(asn, provider, country, vpn);
    }

    /** @return the record, an empty map if the address is not in the database, {@code null} without an answer */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> read(Reader reader, InetAddress address) {
        if (reader == null) {
            return null;
        }
        try {
            Map<String, Object> found = reader.get(address, Map.class);
            return found == null ? Map.of() : found;
        } catch (IOException | RuntimeException e) {
            // E.g. an IPv6 address in a database of IPv4 addresses only.
            log.debug("GeoIP lookup failed: {}", e.getMessage());
            return null;
        }
    }

    private static String isoCode(Object country) {
        return country instanceof Map<?, ?> map && map.get("iso_code") instanceof String code && code.length() == 2
                ? code
                : null;
    }

    private static Integer asn(Object value) {
        return value instanceof Number number && number.longValue() > 0 && number.longValue() <= Integer.MAX_VALUE
                ? number.intValue()
                : null;
    }

    private static Reader newest(List<Opened> opened, Kind kind) {
        return opened.stream().filter(candidate -> candidate.kind() == kind)
                .max(Comparator.comparing(candidate -> candidate.database().builtAt()))
                .map(Opened::reader)
                .orElse(null);
    }

    private List<Path> files() {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(file -> file.getFileName().toString().endsWith(".mmdb")).sorted().toList();
        } catch (IOException e) {
            log.warn("Could not read the GeoIP directory {}: {}", directory, e.getMessage());
            return List.of();
        }
    }
}
