package dev.argos.core.ip;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class IpHashRepository {

    private final JdbcClient jdbc;

    public IpHashRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Stores or refreshes a hashed address and returns its id. Known details are kept when new ones are missing. */
    public long upsert(String ipHash, String subnetHash, IpInfo info, Instant seen) {
        OffsetDateTime time = OffsetDateTime.ofInstant(seen, ZoneOffset.UTC);
        return jdbc.sql("""
                INSERT INTO ip_hashes (ip_hmac, subnet_hmac, asn, provider, country, vpn, first_seen, last_seen)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (ip_hmac) DO UPDATE SET
                    last_seen = GREATEST(ip_hashes.last_seen, EXCLUDED.last_seen),
                    asn = COALESCE(EXCLUDED.asn, ip_hashes.asn),
                    provider = COALESCE(EXCLUDED.provider, ip_hashes.provider),
                    country = COALESCE(EXCLUDED.country, ip_hashes.country),
                    vpn = COALESCE(EXCLUDED.vpn, ip_hashes.vpn)
                RETURNING id
                """)
                .params(ipHash, subnetHash, info.asn(), info.provider(), info.country(), info.vpn(), time, time)
                .query(Long.class)
                .single();
    }
}
