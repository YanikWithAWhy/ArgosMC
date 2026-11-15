package dev.argos.common;

import dev.argos.protocol.PunishmentType;
import dev.argos.protocol.rpc.Actions;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.PunishmentDigest;
import dev.argos.protocol.rpc.PunishmentInfo;
import dev.argos.protocol.rpc.PunishmentRevoked;
import dev.argos.protocol.rpc.PunishmentSnapshot;
import dev.argos.protocol.rpc.PunishmentSnapshotRequest;
import dev.argos.protocol.rpc.Topics;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The active bans and mutes, as pushed by the Core. Servers check logins and chat against this copy, so both
 * keep working while the Core is unreachable. With a file it also survives a restart.
 */
public final class PunishmentCache {

    private final Map<Long, PunishmentInfo> byId = new ConcurrentHashMap<>();
    private final List<Consumer<PunishmentInfo>> addedListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<PunishmentInfo>> revokedListeners = new CopyOnWriteArrayList<>();
    private final Path file;
    private final ArgosLogger logger;
    private volatile boolean loaded;

    /** @param file where the cache is kept across restarts, or {@code null} */
    public PunishmentCache(Path file, ArgosLogger logger) {
        this.file = file;
        this.logger = logger;
        load();
    }

    /** Subscribes to the Core's punishment pushes, and catches up when its digest shows a push was missed. */
    public void bind(CoreClient client) {
        client.onPush(Topics.PUNISHMENT_SNAPSHOT,
                json -> replaceAll(Payloads.fromJson(json, PunishmentSnapshot.class).punishments()));
        client.onPush(Topics.PUNISHMENT_ADDED, json -> add(Payloads.fromJson(json, PunishmentInfo.class)));
        client.onPush(Topics.PUNISHMENT_REVOKED, json -> remove(Payloads.fromJson(json, PunishmentRevoked.class)));
        client.onPush(Topics.PUNISHMENT_DIGEST, json -> {
            if (Payloads.fromJson(json, PunishmentDigest.class).matches(byId.values())) {
                return;
            }
            logger.info("The bans and mutes here differ from the Core's; fetching them again");
            client.request(Actions.PUNISHMENT_SNAPSHOT, new PunishmentSnapshotRequest(), PunishmentSnapshot.class)
                    .thenAccept(snapshot -> catchUp(snapshot.punishments()))
                    .exceptionally(error -> {
                        logger.warn("Could not fetch the bans and mutes: " + error.getMessage());
                        return null;
                    });
        });
    }

    /**
     * Takes the Core's list after a missed push: like {@link #replaceAll}, but tells the listeners what changed, so a
     * player whose mute was lifted in the meantime hears of it.
     */
    public void catchUp(List<PunishmentInfo> punishments) {
        Map<Long, PunishmentInfo> before = Map.copyOf(byId);
        long now = System.currentTimeMillis();
        replaceAll(punishments);
        // Only those still running were lifted; the others simply ran out.
        before.values().stream().filter(old -> old.isActive(now) && !byId.containsKey(old.id()))
                .forEach(old -> revokedListeners.forEach(listener -> listener.accept(old)));
        byId.values().stream().filter(fresh -> !before.containsKey(fresh.id()))
                .forEach(fresh -> addedListeners.forEach(listener -> listener.accept(fresh)));
    }

    /** Called for every new punishment, including warnings, which are not kept. */
    public void onAdded(Consumer<PunishmentInfo> listener) {
        addedListeners.add(listener);
    }

    /** Called with the revoked punishment, if it was one this cache keeps (a ban or a mute). */
    public void onRevoked(Consumer<PunishmentInfo> listener) {
        revokedListeners.add(listener);
    }

    /** Whether the cache holds data from the Core at all, now or from an earlier run. */
    public boolean isLoaded() {
        return loaded;
    }

    public void replaceAll(List<PunishmentInfo> punishments) {
        byId.clear();
        punishments.stream().filter(PunishmentCache::isEnforced).forEach(p -> byId.put(p.id(), p));
        loaded = true;
        save();
    }

    public void add(PunishmentInfo punishment) {
        if (isEnforced(punishment)) {
            byId.put(punishment.id(), punishment);
            save();
        }
        addedListeners.forEach(listener -> listener.accept(punishment));
    }

    public void remove(PunishmentRevoked revoked) {
        PunishmentInfo removed = byId.remove(revoked.id());
        if (removed != null) {
            save();
            revokedListeners.forEach(listener -> listener.accept(removed));
        }
    }

    /** The punishment that keeps this player out, if any. A ban of the account wins over an IP ban. */
    public Optional<PunishmentInfo> loginBlock(UUID playerId, String ipHash, long now) {
        return byId.values().stream()
                .filter(p -> p.type().blocksLogin() && p.isActive(now))
                .filter(p -> playerId.equals(p.playerId())
                        || (p.type() == PunishmentType.IP_BAN && ipHash != null && ipHash.equals(p.ipHash())))
                .min(Comparator.comparing(p -> playerId.equals(p.playerId()) ? 0 : 1));
    }

    public Optional<PunishmentInfo> mute(UUID playerId, long now) {
        return byId.values().stream()
                .filter(p -> p.type() == PunishmentType.MUTE && playerId.equals(p.playerId()) && p.isActive(now))
                .max(Comparator.comparing(p -> p.endsAt() == null ? Long.MAX_VALUE : p.endsAt()));
    }

    private static boolean isEnforced(PunishmentInfo punishment) {
        return punishment.type() != null && (punishment.type().blocksLogin() || punishment.type() == PunishmentType.MUTE);
    }

    private void load() {
        if (file == null || Files.notExists(file)) {
            return;
        }
        try {
            PunishmentSnapshot snapshot = Payloads.fromJson(
                    JsonParser.parseString(Files.readString(file)).getAsJsonObject(), PunishmentSnapshot.class);
            snapshot.punishments().forEach(p -> byId.put(p.id(), p));
            loaded = true;
        } catch (IOException | RuntimeException e) {
            logger.warn("Ignoring unreadable punishment cache " + file + ": " + e.getMessage());
        }
    }

    private void save() {
        if (file == null) {
            return;
        }
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.writeString(file, Payloads.toJson(new PunishmentSnapshot(List.copyOf(byId.values()))).toString());
        } catch (IOException e) {
            logger.warn("Could not save the punishment cache: " + e.getMessage());
        }
    }
}
