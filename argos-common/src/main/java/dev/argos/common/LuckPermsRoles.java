package dev.argos.common;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.cacheddata.CachedPermissionData;
import net.luckperms.api.event.EventSubscription;
import net.luckperms.api.event.node.NodeMutateEvent;
import net.luckperms.api.query.QueryOptions;

/**
 * Reads role nodes of offline players from LuckPerms, and hears when nodes change anywhere: on this server, in
 * another server's LuckPerms through its shared database or messaging, or in the web editor. Only loaded when
 * LuckPerms is installed, because it refers to its API.
 */
public final class LuckPermsRoles implements RoleNodeChecker.OfflinePermissions {

    private final LuckPerms luckPerms;
    private final EventSubscription<NodeMutateEvent> subscription;

    private LuckPermsRoles(LuckPerms luckPerms, Runnable onChange) {
        this.luckPerms = luckPerms;
        this.subscription = luckPerms.getEventBus().subscribe(NodeMutateEvent.class, event -> onChange.run());
    }

    /**
     * @param onChange called whenever a user's or group's nodes change; checking all staff is cheap enough that
     *     every change counts, also changes of group membership and wildcards
     * @return empty when LuckPerms is not installed or not started
     */
    public static Optional<RoleNodeChecker.OfflinePermissions> connect(Runnable onChange) {
        try {
            return Optional.of(new LuckPermsRoles(LuckPermsProvider.get(), onChange));
        } catch (IllegalStateException | LinkageError e) {
            return Optional.empty();
        }
    }

    @Override
    public CompletableFuture<Optional<RoleNodeChecker.Granted>> check(UUID player, Collection<String> nodes) {
        return luckPerms.getUserManager().loadUser(player).thenApply(user -> {
            if (user == null) {
                return Optional.empty();
            }
            // Without contexts: an offline player is on no server and in no world.
            CachedPermissionData data = user.getCachedData().getPermissionData(QueryOptions.nonContextual());
            Set<String> granted = nodes.stream().filter(node -> data.checkPermission(node).asBoolean())
                    .collect(Collectors.toUnmodifiableSet());
            String name = user.getUsername() == null ? player.toString() : user.getUsername();
            return Optional.of(new RoleNodeChecker.Granted(name, granted));
        });
    }

    @Override
    public void close() {
        subscription.close();
    }
}
