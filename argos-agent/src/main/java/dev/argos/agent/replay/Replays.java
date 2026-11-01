package dev.argos.agent.replay;

import com.google.gson.JsonObject;
import dev.argos.common.Events;
import dev.argos.common.Messages;
import dev.argos.protocol.Event;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.rpc.BlackboxReplay;
import dev.argos.protocol.rpc.BlackboxReplayStart;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.logging.Level;
import org.bukkit.Chunk;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffectType;

/**
 * Blackbox replays in game. A staff member clicks "Prepare" in the Console; the Core sends the recording to the
 * server they are on, which unpacks it, makes the replay world and lays down the terrain around the start, telling
 * the Core how far it got. Then "Watch in game" takes them in at once, with the hotbar as remote control. Everything
 * they had is kept on disk until they are back.
 */
public final class Replays implements Listener {

    /** A prepared replay nobody watches is thrown away after this. */
    private static final long KEEP_MILLIS = 10 * 60_000;
    /** Chunks around the start laid down before the replay counts as ready. */
    private static final int PRELOAD_RADIUS = 5;
    private static final int MAX_LOADING = 24;
    private static final Method GET_CHUNK_AT_ASYNC = asyncChunkLoading();

    private final JavaPlugin plugin;
    private final Messages messages;
    private final boolean packets;
    private final Consumer<Event> events;
    private final ReplayWorld world;
    private final ViewerState states;
    private final NamespacedKey controlKey;
    private final Map<UUID, Prepared> prepared = new HashMap<>();
    private final Map<UUID, ReplaySession> sessions = new HashMap<>();
    private long ticks;

    /** A recording unpacked and placed for one viewer, its terrain loaded around the start and kept loaded. */
    final class Prepared {

        final BlackboxReplay request;
        final ReplayData data;
        final ReplayWorld.Area area;
        final World world;
        private final Deque<long[]> waiting = new ArrayDeque<>();
        private final List<Chunk> held = new ArrayList<>();
        private final int total;
        private int loading;
        private int loaded;
        private boolean ready;
        private boolean released;
        private long lastUsed = System.currentTimeMillis();

        private Prepared(BlackboxReplay request, ReplayData data, ReplayWorld.Area area, World world) {
            this.request = request;
            this.data = data;
            this.area = area;
            this.world = world;
            ReplayData.Track subject = data.subjectTrack();
            int centerX = ((int) Math.floor(subject.x[0]) + area.offsetX) >> 4;
            int centerZ = ((int) Math.floor(subject.z[0]) + area.offsetZ) >> 4;
            List<long[]> chunks = new ArrayList<>();
            for (int dx = -PRELOAD_RADIUS; dx <= PRELOAD_RADIUS; dx++) {
                for (int dz = -PRELOAD_RADIUS; dz <= PRELOAD_RADIUS; dz++) {
                    chunks.add(new long[] {centerX + dx, centerZ + dz, (long) dx * dx + (long) dz * dz});
                }
            }
            chunks.sort((a, b) -> Long.compare(a[2], b[2]));
            waiting.addAll(chunks);
            this.total = chunks.size();
        }

        /** Asks for the next chunks; on Paper in the background, on Spigot two a tick. */
        @SuppressWarnings("unchecked")
        private void load() {
            int started = 0;
            while (!waiting.isEmpty() && loading < MAX_LOADING && (GET_CHUNK_AT_ASYNC != null || started < 2)) {
                long[] chunk = waiting.poll();
                started++;
                if (GET_CHUNK_AT_ASYNC == null) {
                    loaded(world.getChunkAt((int) chunk[0], (int) chunk[1]));
                    continue;
                }
                loading++;
                try {
                    ((CompletableFuture<Chunk>) GET_CHUNK_AT_ASYNC.invoke(world, (int) chunk[0], (int) chunk[1], true))
                            .whenComplete((loadedChunk, error) -> sync(() -> {
                                loading--;
                                loaded(loadedChunk);
                            }));
                } catch (ReflectiveOperationException | RuntimeException e) {
                    loading--;
                    loaded(world.getChunkAt((int) chunk[0], (int) chunk[1]));
                }
            }
        }

        private void loaded(Chunk chunk) {
            loaded++;
            if (chunk != null && !released) {
                chunk.addPluginChunkTicket(plugin);
                held.add(chunk);
            }
        }

        double progress() {
            return total == 0 ? 1 : (double) loaded / total;
        }

        void release() {
            if (released) {
                return;
            }
            released = true;
            for (Chunk chunk : held) {
                chunk.removePluginChunkTicket(plugin);
            }
            held.clear();
            area.release();
        }
    }

    /**
     * @param packets whether PacketEvents runs; replays show everyone through it
     * @param events where the progress for the Core goes
     */
    public Replays(JavaPlugin plugin, Messages messages, boolean packets, Consumer<Event> events) {
        this.plugin = plugin;
        this.messages = messages;
        this.packets = packets;
        this.events = events;
        this.world = new ReplayWorld(plugin);
        this.states = new ViewerState(plugin.getDataFolder().toPath().resolve("replay-viewers"));
        this.controlKey = new NamespacedKey(plugin, "replay_control");
    }

    /** Main thread, once the listener is registered: anyone online with things still kept gets them back. */
    public void start() {
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (states.has(player.getUniqueId())) {
                states.giveBack(player);
                states.returnToPlace(player);
            }
        }
    }

    /** From the Core's connection: unpacks the recording off the main thread, then prepares it. */
    public void prepare(BlackboxReplay request) {
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
            ReplayData data;
            try {
                data = ReplayData.read(Base64.getDecoder().decode(request.replay()));
            } catch (IOException | IllegalArgumentException e) {
                plugin.getLogger().log(Level.WARNING, "A blackbox replay from the Core could not be read", e);
                sync(() -> failed(request.viewer(), request.recording(), "Could not read the recording: "
                        + e.getMessage()));
                return;
            }
            sync(() -> prepareNow(request, data));
        });
    }

    /** From the Core's connection: the staff member clicked "Watch in game". */
    public void start(BlackboxReplayStart request) {
        sync(() -> startNow(request));
    }

    /** Ends every replay and gives everyone their things back, e.g. when the server stops. */
    public void close() {
        for (ReplaySession session : sessions.values().toArray(ReplaySession[]::new)) {
            leave(session, true);
        }
        prepared.values().forEach(Prepared::release);
        prepared.clear();
    }

    private void prepareNow(BlackboxReplay request, ReplayData data) {
        Player viewer = plugin.getServer().getPlayer(request.viewer());
        if (viewer == null) {
            failed(request.viewer(), request.recording(), "You are no longer on this server.");
            return;
        }
        if (!packets) {
            failed(request.viewer(), request.recording(), "Replays need PacketEvents, which did not load on this "
                    + "server.");
            return;
        }
        if (!world.usable()) {
            failed(request.viewer(), request.recording(), "A folder named argos_replay is in the way.");
            return;
        }
        drop(viewer.getUniqueId());
        Prepared replay;
        try {
            World replayWorld = world.world();
            replay = new Prepared(request, data, world.claim(data), replayWorld);
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.WARNING, "Could not prepare a blackbox replay", e);
            failed(request.viewer(), request.recording(), String.valueOf(e.getMessage()));
            return;
        }
        prepared.put(viewer.getUniqueId(), replay);
        viewer.sendMessage(messages.get("replay.preparing", request.playerName()));
        status(viewer.getUniqueId(), request.recording(), "preparing", 0, null);
    }

    private void startNow(BlackboxReplayStart request) {
        Player viewer = plugin.getServer().getPlayer(request.viewer());
        if (viewer == null) {
            return;
        }
        Prepared replay = prepared.get(viewer.getUniqueId());
        if (replay == null || replay.request.recording() != request.recording() || !replay.ready) {
            failed(viewer.getUniqueId(), request.recording(), "The replay is no longer prepared here. "
                    + "Prepare it again.");
            return;
        }
        ReplaySession running = sessions.remove(viewer.getUniqueId());
        if (running != null) {
            // The things kept are still those from before the first replay.
            running.end();
            if (running.prepared != replay) {
                running.prepared.release();
            }
        } else if (states.has(viewer.getUniqueId())) {
            states.giveBack(viewer);
            states.forget(viewer.getUniqueId());
        }
        boolean nightVision = running == null && !viewer.hasPotionEffect(PotionEffectType.NIGHT_VISION);
        if (running == null) {
            try {
                states.save(viewer, nightVision);
            } catch (IOException e) {
                plugin.getLogger().log(Level.WARNING, "Could not keep the things of " + viewer.getName(), e);
                failed(viewer.getUniqueId(), request.recording(), "Could not save your inventory, so the replay did not start.");
                return;
            }
        }
        String label = ("flag".equals(replay.request.trigger()) ? messages.get("replay.trigger.flag")
                : messages.get("replay.trigger.report"))
                + (replay.request.detail() == null ? "" : ": " + replay.request.detail());
        ReplaySession session = new ReplaySession(messages, controlKey, plugin.getLogger(), viewer, replay, label);
        sessions.put(viewer.getUniqueId(), session);
        replay.lastUsed = System.currentTimeMillis();
        session.start(nightVision);
        viewer.sendMessage(messages.get("replay.started", replay.request.playerName(), label,
                replay.request.server()));
        status(viewer.getUniqueId(), request.recording(), "watching", 1, null);
    }

    private void tick() {
        ticks++;
        for (ReplaySession session : sessions.values().toArray(ReplaySession[]::new)) {
            try {
                session.tick();
            } catch (RuntimeException | LinkageError e) {
                plugin.getLogger().log(Level.WARNING, "A blackbox replay stopped", e);
                session.viewer.sendMessage(messages.get("replay.failed", String.valueOf(e.getMessage())));
                leave(session, true);
            }
        }
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, Prepared> entry : new ArrayList<>(prepared.entrySet())) {
            UUID viewer = entry.getKey();
            Prepared replay = entry.getValue();
            if (!replay.ready) {
                replay.load();
                if (replay.loaded >= replay.total) {
                    replay.ready = true;
                    status(viewer, replay.request.recording(), "ready", 1, null);
                    Player player = plugin.getServer().getPlayer(viewer);
                    if (player != null) {
                        player.sendMessage(messages.get("replay.ready", replay.request.playerName()));
                    }
                } else if (ticks % 10 == 0) {
                    status(viewer, replay.request.recording(), "preparing", replay.progress(), null);
                }
            } else if (!sessions.containsKey(viewer) && now - replay.lastUsed > KEEP_MILLIS) {
                drop(viewer);
                failed(viewer, replay.request.recording(), "The prepared replay expired after 10 minutes. "
                        + "Prepare it again.");
            }
        }
    }

    /** Throws away the viewer's prepared replay, unless they are watching it right now. */
    private void drop(UUID viewer) {
        Prepared replay = prepared.remove(viewer);
        ReplaySession session = sessions.get(viewer);
        if (replay != null && (session == null || session.prepared != replay)) {
            replay.release();
        }
    }

    private void leave(ReplaySession session, boolean returnToPlace) {
        UUID viewer = session.viewer.getUniqueId();
        sessions.remove(viewer);
        session.end();
        states.giveBack(session.viewer);
        if (returnToPlace) {
            states.returnToPlace(session.viewer);
        }
        Prepared replay = prepared.get(viewer);
        if (replay == session.prepared) {
            // Ready to watch again, from the start.
            replay.lastUsed = System.currentTimeMillis();
            status(viewer, replay.request.recording(), "ready", 1, null);
        } else {
            session.prepared.release();
        }
    }

    private void status(UUID viewer, long recording, String state, double progress, String message) {
        JsonObject data = new JsonObject();
        data.addProperty("recording", recording);
        data.addProperty("state", state);
        data.addProperty("progress", Math.round(progress * 100) / 100.0);
        if (message != null) {
            data.addProperty("message", message);
        }
        Player player = plugin.getServer().getPlayer(viewer);
        events.accept(Events.player(EventTypes.BLACKBOX_REPLAY_STATUS, viewer,
                player == null ? null : player.getName(), data));
    }

    private void failed(UUID viewer, long recording, String message) {
        status(viewer, recording, "failed", 0, message);
        Player player = plugin.getServer().getPlayer(viewer);
        if (player != null) {
            player.sendMessage(messages.get("replay.failed", message));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    void onInteract(PlayerInteractEvent event) {
        ReplaySession session = sessions.get(event.getPlayer().getUniqueId());
        if (session == null) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() == Action.PHYSICAL) {
            return;
        }
        String action = session.action(event.getItem());
        if (action == null) {
            return;
        }
        boolean right = event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK;
        if (action.equals("leave")) {
            leave(session, true);
            event.getPlayer().sendMessage(messages.get("replay.left"));
        } else {
            session.control(action, right);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    void onInteractEntity(PlayerInteractEntityEvent event) {
        if (sessions.containsKey(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    void onInventoryClick(InventoryClickEvent event) {
        ReplaySession session = sessions.get(event.getWhoClicked().getUniqueId());
        if (session == null) {
            return;
        }
        event.setCancelled(true);
        if (event.getView().getTopInventory().getHolder() instanceof PlayersMenu menu && menu.session() == session
                && event.getClickedInventory() == event.getView().getTopInventory()) {
            session.menuClick(menu, event.getSlot(), event.isRightClick());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    void onInventoryDrag(InventoryDragEvent event) {
        if (sessions.containsKey(event.getWhoClicked().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    void onDrop(PlayerDropItemEvent event) {
        if (sessions.containsKey(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    void onSwap(PlayerSwapHandItemsEvent event) {
        if (sessions.containsKey(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    void onPickup(EntityPickupItemEvent event) {
        if (sessions.containsKey(event.getEntity().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    void onDamage(EntityDamageEvent event) {
        if (sessions.containsKey(event.getEntity().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    void onHunger(FoodLevelChangeEvent event) {
        if (sessions.containsKey(event.getEntity().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    void onSneak(PlayerToggleSneakEvent event) {
        ReplaySession session = sessions.get(event.getPlayer().getUniqueId());
        if (session != null && event.isSneaking()) {
            session.leaveEyes();
        }
    }

    @EventHandler
    void onChunkLoad(ChunkLoadEvent event) {
        if (!world.isReplayWorld(event.getWorld())) {
            return;
        }
        for (ReplaySession session : sessions.values()) {
            session.reconcile(event.getChunk().getX(), event.getChunk().getZ());
        }
    }

    @EventHandler
    void onWorldChange(PlayerChangedWorldEvent event) {
        ReplaySession session = sessions.get(event.getPlayer().getUniqueId());
        if (session != null && world.isReplayWorld(event.getFrom())) {
            // Left by a command or a plugin: they keep the place they went to.
            leave(session, false);
            states.forget(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler
    void onQuit(PlayerQuitEvent event) {
        UUID viewer = event.getPlayer().getUniqueId();
        ReplaySession session = sessions.get(viewer);
        if (session != null) {
            // Things back now, the place on the next join.
            leave(session, false);
        }
        Prepared replay = prepared.get(viewer);
        if (replay != null) {
            drop(viewer);
            status(viewer, replay.request.recording(), "failed", 0, "You left the server the replay was prepared on.");
        }
    }

    @EventHandler
    void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (states.has(player.getUniqueId())) {
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline() && !sessions.containsKey(player.getUniqueId())) {
                    states.giveBack(player);
                    states.returnToPlace(player);
                    player.sendMessage(messages.get("replay.restored"));
                }
            }, 2);
        }
    }

    private void sync(Runnable task) {
        if (plugin.isEnabled()) {
            plugin.getServer().getScheduler().runTask(plugin, task);
        }
    }

    private static Method asyncChunkLoading() {
        try {
            return World.class.getMethod("getChunkAtAsync", int.class, int.class, boolean.class);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }
}
