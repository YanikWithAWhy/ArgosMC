package dev.argos.common;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.rpc.Payloads;
import dev.argos.protocol.rpc.RoleNodes;
import dev.argos.protocol.rpc.Topics;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Checks players for the permission nodes of the staff roles (e.g. {@code argos.role.moderator}) and tells the Core,
 * which decides what follows. Runs on the servers that check logins: the proxy, or a standalone Agent.
 *
 * <p>Online players are checked at login, at every server switch and once a minute; a result goes to the Core when
 * it changed, and at least once an hour while the player stays. Where the permission plugin can answer for players
 * who are offline (LuckPerms), staff are checked again as soon as permissions change anywhere, online or not.
 */
public final class RoleNodeChecker implements AutoCloseable {

    /** A result is sent again after this long, so the Core knows the role is still confirmed. */
    static final long RESEND_MILLIS = 60 * 60_000L;
    /** Permission changes often come in bursts, e.g. a whole group edited; they are checked together. */
    static final long DEBOUNCE_MILLIS = 2_000;

    /** What the platform knows about the permissions of players who are online. */
    public interface Permissions {

        /** Only asked for players who are online. */
        boolean has(UUID player, String node);

        /** Who is online, by id, with their names. */
        Map<UUID, String> online();

        /** The nodes Argos checks; a platform whose operators get every undeclared permission declares them off. */
        default void declare(Collection<String> nodes) {
        }
    }

    /** A permission plugin that can answer for players who are offline. */
    public interface OfflinePermissions extends AutoCloseable {

        /** The player's name and which of the nodes they have; empty if the plugin does not know them. */
        CompletableFuture<Optional<Granted>> check(UUID player, Collection<String> nodes);

        @Override
        void close();
    }

    public record Granted(String name, Set<String> nodes) {
    }

    private record Result(List<Long> roles, boolean wildcard) {
    }

    private record Sent(Result result, long at) {
    }

    private final CoreClient client;
    private final Permissions permissions;
    private final ArgosLogger logger;
    private final Map<UUID, Sent> sent = new ConcurrentHashMap<>();
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "argos-role-nodes");
        thread.setDaemon(true);
        return thread;
    });
    private volatile RoleNodes nodes = new RoleNodes(false, null, List.of(), List.of(), false);
    private volatile OfflinePermissions offline;
    private ScheduledFuture<?> pendingRecheck;

    public RoleNodeChecker(CoreClient client, Permissions permissions, ArgosLogger logger) {
        this.client = client;
        this.permissions = permissions;
        this.logger = logger;
    }

    /** Before the client starts. */
    public void bind() {
        client.onPush(Topics.ROLE_NODES, json -> update(Payloads.fromJson(json, RoleNodes.class)));
    }

    /** Asks LuckPerms about offline staff and listens to its changes, when it is installed. */
    public void connectLuckPerms() {
        try {
            LuckPermsRoles.connect(this::permissionsChanged).ifPresent(this::offline);
        } catch (LinkageError e) {
            // LuckPerms is not installed: offline staff are checked when they join.
        }
    }

    /** Lets the checker also ask about players who are offline, and hear about permission changes. */
    public void offline(OfflinePermissions offline) {
        this.offline = offline;
        logger.info("Checking role nodes of offline staff through " + offline.getClass().getSimpleName());
    }

    /** The permission plugin says something changed: check staff soon, online or not. */
    public void permissionsChanged() {
        synchronized (this) {
            if (pendingRecheck != null && !pendingRecheck.isDone()) {
                return;
            }
            pendingRecheck = executor.schedule(() -> checkEveryone(true), DEBOUNCE_MILLIS, TimeUnit.MILLISECONDS);
        }
    }

    public void joined(UUID player, String name) {
        check(player, name, true);
    }

    public void switched(UUID player, String name) {
        check(player, name, false);
    }

    public void left(UUID player) {
        sent.remove(player);
    }

    /** Once a minute, from the platform's scheduler. */
    public void tick() {
        permissions.online().forEach((id, name) -> check(id, name, false));
    }

    /** The Core's push; package-private for tests. */
    void update(RoleNodes update) {
        nodes = update;
        if (!update.active()) {
            sent.clear();
            return;
        }
        List<String> declared = new ArrayList<>(update.roles().stream().map(RoleNodes.RoleNode::node).toList());
        declared.add(update.probe());
        permissions.declare(declared);
        if (update.recheck()) {
            executor.execute(() -> checkEveryone(true));
        }
    }

    private void checkEveryone(boolean always) {
        try {
            Map<UUID, String> online = permissions.online();
            online.forEach((id, name) -> check(id, name, always));
            OfflinePermissions source = offline;
            RoleNodes current = nodes;
            if (source == null || !current.active()) {
                return;
            }
            List<String> wanted = new ArrayList<>(current.roles().stream().map(RoleNodes.RoleNode::node).toList());
            wanted.add(current.probe());
            for (UUID staff : current.staff()) {
                if (online.containsKey(staff)) {
                    continue;
                }
                source.check(staff, wanted).whenComplete((granted, error) -> {
                    if (error != null) {
                        logger.warn("Could not read the permissions of offline staff member " + staff + ": " + error);
                    } else {
                        granted.ifPresent(found -> report(staff, found.name(), result(current, found.nodes()::contains),
                                false, always));
                    }
                });
            }
        } catch (RuntimeException e) {
            logger.error("Checking role nodes failed", e);
        }
    }

    private void check(UUID player, String name, boolean always) {
        RoleNodes current = nodes;
        if (!current.active()) {
            return;
        }
        report(player, name, result(current, node -> permissions.has(player, node)), true, always);
    }

    private static Result result(RoleNodes current, java.util.function.Predicate<String> has) {
        boolean wildcard = current.probe() != null && has.test(current.probe());
        List<Long> roles = current.roles().stream().filter(role -> has.test(role.node()))
                .map(RoleNodes.RoleNode::id).sorted().toList();
        return new Result(roles, wildcard);
    }

    private void report(UUID player, String name, Result result, boolean online, boolean always) {
        long now = System.currentTimeMillis();
        Sent previous = sent.get(player);
        if (!always && previous != null && previous.result().equals(result) && now - previous.at() < RESEND_MILLIS) {
            return;
        }
        if (online) {
            sent.put(player, new Sent(result, now));
        }
        JsonObject data = new JsonObject();
        JsonArray roles = new JsonArray();
        result.roles().forEach(roles::add);
        data.add("roles", roles);
        data.addProperty("wildcard", result.wildcard());
        data.addProperty("online", online);
        client.send(Events.player(EventTypes.STAFF_NODES, player, name, data));
    }

    @Override
    public void close() {
        OfflinePermissions source = offline;
        if (source != null) {
            source.close();
        }
        executor.shutdownNow();
    }
}
