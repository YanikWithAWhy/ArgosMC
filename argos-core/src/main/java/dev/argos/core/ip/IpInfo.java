package dev.argos.core.ip;

/**
 * What can be derived from an address before it is discarded. Every field may be {@code null} when unknown.
 *
 * @param country ISO 3166 code, e.g. {@code DE}
 * @param vpn whether the address belongs to a VPN, proxy or hosting provider
 */
public record IpInfo(Integer asn, String provider, String country, Boolean vpn) {

    public static final IpInfo UNKNOWN = new IpInfo(null, null, null, null);
}
