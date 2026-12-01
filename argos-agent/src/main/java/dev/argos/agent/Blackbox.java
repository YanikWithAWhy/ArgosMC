package dev.argos.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.argos.common.Events;
import dev.argos.protocol.EventTypes;
import dev.argos.protocol.replay.ReplayPack;
import dev.argos.protocol.replay.TerrainCodec;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

/**
 * Keeps the last minute of every player, and of the mobs and projectiles around them, in memory and sends it to the
 * Core only when a player is flagged or reported: everyone who was near, how they moved, looked, swung and what they
 * held, what they wrote in the public chat, the hits, the blocks that changed, and the terrain along the way, so
 * staff can watch it again in game. Nothing else ever leaves the server. A flagged player is recorded at most once in
 * five minutes, a reported one once in 30 seconds, so a burst of flags or reports does not flood the Core.
 */
final class Blackbox implements Listener {

    /** Every tick: twenty samples a second. */
    static final long TICKS = 1;
    static final long FLAG_COOLDOWN_MILLIS = 5 * 60_000;
    static final long REPORT_COOLDOWN_MILLIS = 30_000;
    /** Players and entities this close to the recorded player at some moment are in the replay. */
    static final double NEAR = 48;
    static final int MAX_PLAYERS = 40;
    static final int MAX_ENTITIES = 400;
    private static final int MAX_RUNNING = 2;
    private static final int MAX_CHAT_LENGTH = 256;
    private static final int MAX_WAITING = 8;

    private final ArgosAgentPlugin plugin;
    private final Map<UUID, BlackboxBuffer> buffers = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastFlag = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastReport = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastRequest = new ConcurrentHashMap<>();
    private final BlackboxEntities entities;
    private final BlackboxBlocks blocks;
    private final BlackboxTerrain terrain;
    private final ExecutorService encoder;
    private final Deque<Runnable> waiting = new ArrayDeque<>();
    private int running;
    private long ticks;

    Blackbox(ArgosAgentPlugin plugin, boolean withEntities) {
        this.plugin = plugin;
        this.entities = withEntities ? new BlackboxEntities() : null;
        this.blocks = new BlackboxBlocks(plugin);
        this.encoder = Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "Argos blackbox");
            thread.setDaemon(true);
            return thread;
        });
        this.terrain = new BlackboxTerrain(plugin, encoder);
    }

    BlackboxBlocks blocks() {
        return blocks;
    }

    void close() {
        encoder.shutdownNow();
    }

    /** On the main thread, every {@link #TICKS} ticks. */
    void tick() {
        long now = System.currentTimeMillis();
        var players = plugin.getServer().getOnlinePlayers();
        for (Player player : players) {
            Location location = player.getLocation();
            if (location.getWorld() == null) {
                continue;
            }
            BlackboxBuffer buffer = buffers.computeIfAbsent(player.getUniqueId(), ignored -> {
                BlackboxBuffer created = new BlackboxBuffer();
                created.skin(Skins.of(player, plugin.packetsLoaded()));
                return created;
            });
            buffer.sample(now, player.getName(), location.getWorld().getName(), location.getX(), location.getY(),
                    location.getZ(), location.getYaw(), location.getPitch(), state(player), player.getPing());
            buffer.gear(now, gear(player.getInventory()));
        }
        if (entities != null && ++ticks % BlackboxEntities.TICKS == 0) {
            entities.sweep(players, now);
        }
    }

    @SuppressWarnings("deprecation") // isOnGround is what the client says; that is exactly what is worth seeing here
    private static int state(Player player) {
        int state = 0;
        if (((Entity) player).isOnGround()) {
            state |= BlackboxBuffer.ON_GROUND;
        }
        if (player.isSprinting()) {
            state |= BlackboxBuffer.SPRINTING;
        }
        if (player.isSneaking()) {
            state |= BlackboxBuffer.SNEAKING;
        }
        if (player.isFlying()) {
            state |= BlackboxBuffer.FLYING;
        }
        if (player.isGliding()) {
            state |= BlackboxBuffer.GLIDING;
        }
        if (player.isInsideVehicle()) {
            state |= BlackboxBuffer.IN_VEHICLE;
        }
        if (player.isSwimming()) {
            state |= BlackboxBuffer.SWIMMING;
        }
        return state;
    }

    private static String[] gear(PlayerInventory inventory) {
        return new String[] {key(inventory.getItemInMainHand()), key(inventory.getItemInOffHand()),
                key(inventory.getHelmet()), key(inventory.getChestplate()), key(inventory.getLeggings()),
                key(inventory.getBoots())};
    }

    private static String key(ItemStack item) {
        return item == null || item.getType() == Material.AIR ? null : item.getType().getKey().toString();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onHit(EntityDamageByEntityEvent event) {
        long now = System.currentTimeMillis();
        Entity damager = event.getDamager();
        Player attacker = damager instanceof Player player ? player
                : damager instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter
                        ? shooter
                : null;
        Entity target = event.getEntity();
        double damage = event.getFinalDamage();
        if (attacker != null) {
            BlackboxBuffer buffer = buffers.get(attacker.getUniqueId());
            if (buffer != null) {
                buffer.hit(now, target instanceof Player player ? player.getName() : null, target.getType().name(),
                        distance(attacker, target), damage);
            }
        }
        if (target instanceof Player victim) {
            BlackboxBuffer buffer = buffers.get(victim.getUniqueId());
            if (buffer != null) {
                Entity source = attacker != null ? attacker : damager;
                buffer.hurt(now, attacker != null ? attacker.getName() : null, source.getType().name(),
                        distance(source, victim), damage);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onDamage(EntityDamageEvent event) {
        long now = System.currentTimeMillis();
        if (event.getEntity() instanceof Player player) {
            BlackboxBuffer buffer = buffers.get(player.getUniqueId());
            if (buffer != null) {
                buffer.flinch(now);
            }
        } else if (entities != null) {
            entities.hurt(event.getEntity(), now);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onPickup(EntityPickupItemEvent event) {
        if (entities != null && event.getEntity() instanceof Player player) {
            entities.pickedUp(event.getItem(), player.getName(), System.currentTimeMillis());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    void onSwing(PlayerAnimationEvent event) {
        if (event.getAnimationType() == PlayerAnimationType.ARM_SWING) {
            BlackboxBuffer buffer = buffers.get(event.getPlayer().getUniqueId());
            if (buffer != null) {
                buffer.swing(System.currentTimeMillis());
            }
        }
    }

    @EventHandler
    void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        long now = System.currentTimeMillis();
        BlackboxBuffer buffer = buffers.get(id);
        if (buffer != null) {
            // Others' replays of the last minute still show them, until they leave it.
            buffer.absent(now);
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (buffer.lastSample() <= now) {
                    buffers.remove(id, buffer);
                }
            }, BlackboxBuffer.WINDOW_MILLIS / 50 + 20);
        }
        lastFlag.remove(id);
        lastReport.remove(id);
        lastRequest.remove(id);
    }

    /** A check flagged the player, its first flag in a while; may come from any thread. */
    void flagged(UUID player, String source, String check) {
        if (cooledDown(lastFlag, player, FLAG_COOLDOWN_MILLIS)) {
            plugin.sync(() -> record(player, "flag", source + ": " + check));
        }
    }

    /** A Panoptes rule asked for a recording of the player; once per rule in the cooldown of reports. */
    void requested(UUID player, String rule) {
        if (cooledDown(lastRequest, player, REPORT_COOLDOWN_MILLIS)) {
            plugin.sync(() -> record(player, "panoptes", rule));
        }
    }

    /** Someone on this server reported the player. */
    void reported(UUID player, String category) {
        if (cooledDown(lastReport, player, REPORT_COOLDOWN_MILLIS)) {
            plugin.sync(() -> record(player, "report", category));
        }
    }

    private static boolean cooledDown(Map<UUID, Long> last, UUID player, long cooldown) {
        long now = System.currentTimeMillis();
        boolean[] due = new boolean[1];
        last.compute(player, (ignored, previous) -> {
            due[0] = previous == null || now - previous >= cooldown;
            return due[0] ? now : previous;
        });
        return due[0];
    }

    /** Main thread: takes the minute as it is now, then gathers the terrain over the next ticks. */
    private void record(UUID subject, String trigger, String detail) {
        BlackboxBuffer buffer = buffers.get(subject);
        if (buffer == null || buffer.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        long start = now - BlackboxBuffer.WINDOW_MILLIS;
        String worldName = buffer.world();
        double[][] path = buffer.path(start, now);
        if (path.length == 0) {
            return;
        }

        JsonArray players = new JsonArray();
        players.add(buffer.replay(subject, start, now));
        BlackboxTerrain.Corridor corridor = new BlackboxTerrain.Corridor();
        for (double[] point : path) {
            corridor.add(point[1], point[2], point[3]);
        }
        record Nearby(UUID id, BlackboxBuffer buffer, double[][] path, double distance) {
        }
        List<Nearby> nearby = new ArrayList<>();
        for (Map.Entry<UUID, BlackboxBuffer> other : buffers.entrySet()) {
            if (other.getKey().equals(subject) || !worldName.equals(other.getValue().world())) {
                continue;
            }
            double[][] otherPath = other.getValue().path(start, now);
            double distance = closest(path, otherPath);
            if (distance <= NEAR) {
                nearby.add(new Nearby(other.getKey(), other.getValue(), otherPath, distance));
            }
        }
        nearby.sort((a, b) -> Double.compare(a.distance(), b.distance()));
        Map<UUID, BlackboxBuffer> inReplay = new LinkedHashMap<>();
        inReplay.put(subject, buffer);
        for (Nearby other : nearby.subList(0, Math.min(MAX_PLAYERS - 1, nearby.size()))) {
            inReplay.put(other.id(), other.buffer());
            players.add(other.buffer().replay(other.id(), start, now));
            // Where they were while near; the rest of their minute may be far away.
            int p = 0;
            for (double[] point : other.path()) {
                while (p + 1 < path.length && path[p + 1][0] <= point[0]) {
                    p++;
                }
                if (distance(path[p], point) <= NEAR) {
                    corridor.add(point[1], point[2], point[3]);
                }
            }
        }
        JsonArray entityJson = entities == null ? new JsonArray()
                : entities.near(worldName, path, start, now, NEAR, MAX_ENTITIES);

        JsonObject light = buffer.snapshot(now, start);
        JsonObject description = new JsonObject();
        description.addProperty("world", worldName);
        description.addProperty("start", start);
        description.addProperty("end", now);
        description.addProperty("subject", subject.toString());
        description.add("players", players);
        description.add("entities", entityJson);
        description.add("hits", light.get("hits"));
        description.add("hurt", light.get("hurt"));
        description.add("changes", BlackboxBlocks.json(blocks.changes(worldName, start, corridor::contains), start));
        JsonArray explosions = new JsonArray();
        for (BlackboxBlocks.Explosion explosion : blocks.explosions(worldName, start)) {
            if (corridor.contains((int) Math.floor(explosion.x()) >> 4, (int) Math.floor(explosion.z()) >> 4)) {
                JsonArray row = new JsonArray();
                row.add(explosion.at() - start);
                row.add(BlackboxBuffer.round(explosion.x(), 100));
                row.add(BlackboxBuffer.round(explosion.y(), 100));
                row.add(BlackboxBuffer.round(explosion.z(), 100));
                row.add(explosion.power());
                explosions.add(row);
            }
        }
        description.add("explosions", explosions);
        description.add("chat", chat(inReplay, start, now));

        JsonObject data = light;
        data.addProperty("version", ReplayPack.VERSION);
        data.addProperty("trigger", trigger);
        if (detail != null) {
            data.addProperty("detail", detail);
        }
        data.add("chat", plugin.chatHistory().recent(subject));
        data.addProperty("players", players.size());
        data.addProperty("entities", entityJson.size());
        String name = buffer.name();
        double[] end = path[path.length - 1];

        World world = plugin.getServer().getWorld(worldName);
        Runnable capture = () -> {
            if (world == null) {
                send(subject, name, data, description, List.of());
                return;
            }
            terrain.capture(world, corridor, end[1], end[3],
                    columns -> send(subject, name, data, description, columns));
        };
        if (running < MAX_RUNNING) {
            running++;
            capture.run();
        } else if (waiting.size() < MAX_WAITING) {
            waiting.addLast(capture);
        } else {
            plugin.getLogger().warning("Too many blackbox recordings at once; the one of " + name + " is left out");
        }
    }

    /** What everyone in the replay wrote in the public chat during the minute: rows of time, name and message. */
    private JsonArray chat(Map<UUID, BlackboxBuffer> inReplay, long start, long end) {
        List<JsonArray> rows = new ArrayList<>();
        for (Map.Entry<UUID, BlackboxBuffer> player : inReplay.entrySet()) {
            for (var element : plugin.chatHistory().recent(player.getKey())) {
                JsonObject line = element.getAsJsonObject();
                long time = line.get("time").getAsLong();
                if (time < start || time > end) {
                    continue;
                }
                String message = line.get("message").getAsString();
                JsonArray row = new JsonArray();
                row.add(time - start);
                row.add(player.getValue().name());
                row.add(message.length() > MAX_CHAT_LENGTH ? message.substring(0, MAX_CHAT_LENGTH) : message);
                rows.add(row);
            }
        }
        rows.sort((a, b) -> Long.compare(a.get(0).getAsLong(), b.get(0).getAsLong()));
        JsonArray result = new JsonArray();
        rows.forEach(result::add);
        return result;
    }

    /** On an encoder thread: packs the recording and hands it to the Core's queue. */
    private void send(UUID subject, String name, JsonObject data, JsonObject description,
            List<TerrainCodec.Column> columns) {
        try {
            byte[] packed = null;
            List<TerrainCodec.Column> kept = columns;
            while (packed == null) {
                try {
                    packed = ReplayPack.pack(description, TerrainCodec.encode(kept));
                } catch (IOException tooLarge) {
                    if (kept.isEmpty()) {
                        throw tooLarge;
                    }
                    // The columns come closest first; the far end of a long flight goes first.
                    kept = kept.subList(0, kept.size() / 2);
                }
            }
            data.addProperty("replay", Base64.getEncoder().encodeToString(packed));
            plugin.client().send(Events.player(EventTypes.BLACKBOX, subject, name, data));
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "The blackbox recording of " + name + " could not be sent", e);
        } finally {
            plugin.sync(this::next);
        }
    }

    private void next() {
        running--;
        Runnable capture = waiting.pollFirst();
        if (capture != null) {
            running++;
            capture.run();
        }
    }

    /** The smallest distance between two paths at about the same moments. */
    static double closest(double[][] path, double[][] other) {
        double best = Double.MAX_VALUE;
        int p = 0;
        for (double[] point : other) {
            while (p + 1 < path.length && path[p + 1][0] <= point[0]) {
                p++;
            }
            if (path.length > 0) {
                best = Math.min(best, distance(path[p], point));
            }
        }
        return best;
    }

    private static double distance(double[] a, double[] b) {
        double dx = a[1] - b[1];
        double dy = a[2] - b[2];
        double dz = a[3] - b[3];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static double distance(Entity from, Entity to) {
        Location a = from instanceof Player player ? player.getEyeLocation() : from.getLocation();
        Location b = to.getLocation();
        return a.getWorld() != null && a.getWorld().equals(b.getWorld()) ? a.distance(b) : -1;
    }
}
