package dev.argos.common;

import com.google.gson.JsonObject;
import dev.argos.protocol.AppealCode;
import dev.argos.protocol.IpHasher;
import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.AppealCodeRequest;
import dev.argos.protocol.rpc.AppealCodeResult;
import dev.argos.protocol.rpc.PunishmentInfo;
import java.net.InetAddress;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Decides at login whether a player may enter, on whatever does the logins: the Gateway, or a standalone Agent.
 * Works from the {@link PunishmentCache}, so it needs no round trip to the Core.
 *
 * <p>The ban screen also carries the proof the Core's appeal page asks for: an {@link AppealCode}, shown only to
 * someone whose login proved that the account is theirs.
 */
public final class LoginGuard {

    private final PunishmentCache cache;
    private final Messages messages;
    private final boolean allowWhenUnknown;
    private final Map<UUID, String> onlineIpHashes = new ConcurrentHashMap<>();
    /** Who is online with a login that proved the account, for a ban that throws them out. */
    private final Set<UUID> proven = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean warnedAboutUnproven = new AtomicBoolean();
    private volatile IpHasher hasher;
    private volatile CoreClient core;
    private volatile ArgosLogger logger;

    /**
     * @param allowWhenUnknown let players in while there are no punishments from the Core at all yet, e.g. on
     *     the very first start with the Core unreachable
     */
    public LoginGuard(PunishmentCache cache, Messages messages, boolean allowWhenUnknown) {
        this.cache = cache;
        this.messages = messages;
        this.allowWhenUnknown = allowWhenUnknown;
    }

    /** Takes the IP hash key from the Core's Welcome, and tells the Core about appeal codes. */
    public void bind(CoreClient client, ArgosLogger logger) {
        this.logger = logger;
        core = client;
        client.onWelcome(welcome -> {
            if (welcome.ipHashKey() != null) {
                hasher = IpHasher.fromBase64(welcome.ipHashKey());
            }
        });
    }

    /**
     * @param onlineMode whether Mojang confirmed this login, so nobody else can be behind the account; Bedrock
     *     logins through Floodgate, which Xbox confirms, are recognised here
     * @return the message to turn the player away with, or empty to let them in
     */
    public Optional<String> check(UUID playerId, InetAddress address, boolean onlineMode) {
        if (!cache.isLoaded() && !allowWhenUnknown) {
            return Optional.of(messages.get("login.unavailable"));
        }
        return cache.loginBlock(playerId, ipHash(address), System.currentTimeMillis())
                .map(punishment -> denial(playerId, punishment, provesAccount(playerId, onlineMode)));
    }

    /** What a player who is online sees when a new ban throws them out. */
    public String denial(UUID playerId, PunishmentInfo punishment) {
        return denial(playerId, punishment, proven.contains(playerId));
    }

    private String denial(UUID playerId, PunishmentInfo punishment, boolean provesAccount) {
        String denial = messages.denial(punishment);
        String page = messages.appealPage(punishment).orElse(null);
        if (page == null) {
            return denial;
        }
        if (!playerId.equals(punishment.playerId())) {
            // An IP ban of another account. A code would open the page for this account, which has nothing to appeal.
            return denial + messages.get("login.appeal-other");
        }
        if (!provesAccount) {
            warnAboutUnproven();
            return denial;
        }
        CoreClient client = core;
        if (client == null || !client.isConnected()) {
            return denial + messages.get("login.appeal-later", page);
        }
        String code = AppealCode.random();
        client.request(Actions.APPEAL_CODE, new AppealCodeRequest(playerId, code), AppealCodeResult.class)
                .exceptionally(error -> {
                    logger.warn("An appeal code did not reach the Argos Core, so it will not work: "
                            + error.getMessage());
                    return null;
                });
        return denial + messages.get("login.appeal-code", page, code);
    }

    private static boolean provesAccount(UUID playerId, boolean onlineMode) {
        return onlineMode || BedrockSupport.isBedrock(playerId);
    }

    /** Without online mode anyone can join with any name, so a code on the ban screen would prove nothing. */
    private void warnAboutUnproven() {
        if (logger != null && warnedAboutUnproven.compareAndSet(false, true)) {
            logger.warn("A banned player got no code for the appeal page: this server does not check accounts with "
                    + "Mojang (online mode is off), so anyone could appeal in their name. Set 'appeal' in the config "
                    + "to name another place to appeal.");
        }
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

    /** @param onlineMode as for {@link #check} */
    public void loggedIn(UUID playerId, InetAddress address, boolean onlineMode) {
        if (provesAccount(playerId, onlineMode)) {
            proven.add(playerId);
        }
        String hash = ipHash(address);
        if (hash != null) {
            onlineIpHashes.put(playerId, hash);
        }
    }

    public void loggedOut(UUID playerId) {
        onlineIpHashes.remove(playerId);
        proven.remove(playerId);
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
