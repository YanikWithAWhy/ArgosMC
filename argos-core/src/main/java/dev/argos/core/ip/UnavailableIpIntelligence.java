package dev.argos.core.ip;

import java.net.InetAddress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Placeholder until a GeoLite2 database is configured (needs a free MaxMind account): every lookup is unknown,
 * so country, provider and VPN status stay empty.
 */
@Component
class UnavailableIpIntelligence implements IpIntelligence {

    private static final Logger log = LoggerFactory.getLogger(UnavailableIpIntelligence.class);

    UnavailableIpIntelligence() {
        log.info("GeoIP is not set up yet: country, provider and VPN status of players stay empty");
    }

    @Override
    public IpInfo lookup(InetAddress address) {
        return IpInfo.UNKNOWN;
    }
}
