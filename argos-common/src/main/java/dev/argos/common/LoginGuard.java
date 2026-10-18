package dev.argos.common;

import com.google.gson.JsonObject;
import dev.argos.protocol.IpHasher;
import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.rpc.PunishmentInfo;
import java.net.InetAddress;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Decides at login whether a player may enter, on whatever does the logins: the Gateway, or a standalone Agent.
 * Works from the {@link PunishmentCache}, so it needs no round trip to the Core.
 */
public final class LoginGuard {

    private final PunishmentCache cache;
    private final Messages messages;
    private final boolean allowWhenUnknown;
    private final Map<UUID, String> onlineIpHashes = new ConcurrentHashMap<>();
    private volatile IpHasher hasher;

    /**
     * @param allowWhenUnknown let players in while there are no punishments from the Core at all yet, e.g. on
     *     the very first start with the Core unreachable
     */
    public LoginGuard(PunishmentCache cache, Messages messages, boolean allowWhenUnknown) {
        this.cache = cache;
        this.messages = messages;
        this.allowWhenUnknown = allowWhenUnknown;
    }

    /** Takes the IP hash key from the Core's Welcome. */
    public void bind(CoreClient client) {
        client.onWelcome(welcome -> {
            if (welcome.ipHashKey() != null) {
                hasher = IpHasher.fromBase64(welcome.ipHashKey());
            }
        });
    }

    /** @return the message to turn the player away with, or empty to let them in */
    public Optional<String> check(UUID playerId, InetAddress address) {
        if (!cache.isLoaded() && !allowWhenUnknown) {
            return Optional.of(messages.get("login.unavailable"));
        }
        return cache.loginBlock(playerId, ipHash(address), System.currentTimeMillis()).map(messages::denial);
    }

    /**
     * Data for the {@code session_start} event. Carries the address itself only for the Core to hash and look
     * up; it is never stored.
     *
     * @param protocolVersion the client's protocol version, or -1 if the platform does not tell
     * @param virtualHost the address the player connected to, or {@code null}
     */
    public JsonObject sessionData(UUID playerId, InetAddress address, int protocolVersion, String virtualHost) {
        JsonObject data = new JsonObject();
        IpHasher current = hasher;
        if (address != null) {
            data.addProperty("ip", address.getHostAddress());
        }
        if (address != null && current != null) {
            data.addProperty("ipHash", current.hash(address));
            data.addProperty("subnetHash", current.subnetHash(address));
        }
        if (protocolVersion >= 0) {
            data.addProperty("protocolVersion", protocolVersion);
        }
        if (virtualHost != null) {
            data.addProperty("virtualHost", virtualHost);
        }
        JsonObject bedrock = BedrockSupport.describe(playerId);
        if (bedrock != null) {
            data.add("bedrock", bedrock);
        }
        return data;
    }

    public void loggedIn(UUID playerId, InetAddress address) {
        String hash = ipHash(address);
        if (hash != null) {
            onlineIpHashes.put(playerId, hash);
        }
    }

    public void loggedOut(UUID playerId) {
        onlineIpHashes.remove(playerId);
    }

    /** Who has to go because of a new ban: the player, and for an IP ban everyone online from that address. */
    public List<UUID> playersToKick(PunishmentInfo punishment) {
        if (!punishment.type().blocksLogin()) {
            return List.of();
        }
        if (punishment.type() != PunishmentType.IP_BAN || punishment.ipHash() == null) {
            return List.of(punishment.playerId());
        }
        return onlineIpHashes.entrySet().stream()
                .filter(entry -> entry.getKey().equals(punishment.playerId()) || punishment.ipHash().equals(entry.getValue()))
                .map(Map.Entry::getKey)
                .toList();
    }

    private String ipHash(InetAddress address) {
        IpHasher current = hasher;
        return current == null || address == null ? null : current.hash(address);
    }
}
