package dev.argos.core.ip;

import java.net.InetAddress;

/** Looks up country, provider and VPN status of an address. */
public interface IpIntelligence {

    IpInfo lookup(InetAddress address);
}
