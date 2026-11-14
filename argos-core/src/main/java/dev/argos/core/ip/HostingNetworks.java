package dev.argos.core.ip;

import static java.util.Map.entry;

import dev.argos.core.CoreProperties;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Networks (AS numbers) of hosting and VPN providers. Whoever connects from one of them plays through a VPN or a
 * rented server, not from home. The free GeoLite2 databases do not say this; the list holds the large providers
 * and can be extended with {@code ARGOS_GEOIP_HOSTING_ASNS}. MaxMind's paid Anonymous IP database adds the rest.
 */
@Component
public class HostingNetworks {

    static final Map<Long, String> BUILT_IN = Map.ofEntries(
            entry(16509L, "Amazon Web Services"),
            entry(14618L, "Amazon Web Services"),
            entry(396982L, "Google Cloud"),
            entry(8075L, "Microsoft Azure"),
            entry(31898L, "Oracle Cloud"),
            entry(45102L, "Alibaba Cloud"),
            entry(132203L, "Tencent Cloud"),
            entry(14061L, "DigitalOcean"),
            entry(63949L, "Akamai Connected Cloud (Linode)"),
            entry(20473L, "Vultr"),
            entry(16276L, "OVHcloud"),
            entry(24940L, "Hetzner"),
            entry(213230L, "Hetzner Cloud"),
            entry(51167L, "Contabo"),
            entry(12876L, "Scaleway"),
            entry(197540L, "netcup"),
            entry(47583L, "Hostinger"),
            entry(16265L, "Leaseweb"),
            entry(60781L, "Leaseweb Netherlands"),
            entry(28753L, "Leaseweb Germany"),
            entry(30633L, "Leaseweb USA"),
            entry(49981L, "WorldStream"),
            entry(62240L, "Clouvider"),
            entry(36352L, "ColoCrossing"),
            entry(53667L, "FranTech (BuyVM)"),
            entry(8100L, "QuadraNet"),
            entry(29802L, "Hivelocity"),
            entry(25820L, "IT7 Networks"),
            entry(202425L, "IP Volume"),
            entry(9009L, "M247, hosts many VPNs"),
            entry(60068L, "Datacamp (CDN77), hosts many VPNs"),
            entry(212238L, "Datacamp, hosts many VPNs"),
            entry(136787L, "NordVPN"),
            entry(209854L, "Surfshark"),
            entry(13335L, "Cloudflare, also its WARP VPN"));

    private final Set<Long> asns;

    @Autowired
    HostingNetworks(CoreProperties properties) {
        this(properties.geoip().hostingAsns());
    }

    /** @param more networks that count as hosting on top of the built-in ones */
    HostingNetworks(Collection<Long> more) {
        Set<Long> all = new HashSet<>(BUILT_IN.keySet());
        all.addAll(more);
        this.asns = Set.copyOf(all);
    }

    public boolean contains(long asn) {
        return asns.contains(asn);
    }
}
