package dev.argos.agent.anticheat;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPing;
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder;
import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BoundingBox;

/**
 * The own anticheat of Argos: loads {@code checks.yml}, hooks into the packets through PacketEvents, keeps the
 * hitbox history and the pings for lag compensation, and feeds the block events to the breaking checks.
 *
 * <p>PacketEvents is shipped inside the Agent jar under a package of its own, so it does not clash with a
 * PacketEvents plugin or with the copy inside Grim.
 */
public final class AnticheatEngine implements Listener {

    public static final String CONFIG_FILE = "checks.yml";
    private static final Set<String> DIGGING = Set.of("STONE", "DEEPSLATE", "NETHERRACK", "TUFF", "GRANITE",
            "DIORITE", "ANDESITE", "BASALT", "BLACKSTONE", "CALCITE", "SMOOTH_BASALT", "END_STONE");
    private static final Map<String, String> RARE_ORES = Map.of("DIAMOND_ORE", "diamond", "DEEPSLATE_DIAMOND_ORE",
            "diamond", "EMERALD_ORE", "emerald", "DEEPSLATE_EMERALD_ORE", "emerald", "ANCIENT_DEBRIS",
            "ancient_debris");
    private static final BlockFace[] SIDES = {BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH,
            BlockFace.EAST, BlockFace.WEST};
    /** Checks that need the pings of {@link Transactions}. */
    private static final Set<Check> NEED_PINGS = EnumSet.of(Check.TIMER, Check.BLINK, Check.REACH, Check.HITBOX,
            Check.CLOSED_INVENTORY, Check.INVENTORY_ATTACK, Check.CHEST_STEALER);

    private final JavaPlugin plugin;
    private final AnticheatHost host;
    private final Map<UUID, CheckPlayer> players = new ConcurrentHashMap<>();
    private final TargetHistory history = new TargetHistory();
    private CheckConfig config;
    private boolean pings;
    /** Whether any movement check runs; looking at the blocks around every player costs a little each tick. */
    private boolean movement;
    private PacketListenerCommon listener;
    private boolean initialized;
    private BukkitTask ticker;
    private long tick;

    public AnticheatEngine(JavaPlugin plugin, AnticheatHost host) {
        this.plugin = plugin;
        this.host = host;
    }

    /** From the plugin's {@code onLoad}: PacketEvents has to hook in before the server starts. */
    public static void load(JavaPlugin plugin) {
        PacketEvents.setAPI(SpigotPacketEventsBuilder.build(plugin));
        PacketEvents.getAPI().getSettings().checkForUpdates(false).bStats(false).reEncodeByDefault(false);
        PacketEvents.getAPI().load();
    }

    /** From the plugin's {@code onEnable}. */
    public void start() {
        config = readConfig();
        if (!config.enabled()) {
            plugin.getLogger().info("Own anticheat checks are switched off in " + CONFIG_FILE);
            return;
        }
        PacketEvents.getAPI().init();
        initialized = true;
        listener = PacketEvents.getAPI().getEventManager()
                .registerListener(new PacketBridge(players), PacketListenerPriority.LOWEST);
        pings = NEED_PINGS.stream().anyMatch(config::active);
        movement = java.util.Arrays.stream(Check.values())
                .anyMatch(check -> check.category() == Check.Category.MOVEMENT && config.active(check));
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            join(player);
        }
        ticker = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
        long active = java.util.Arrays.stream(Check.values()).filter(config::active).count();
        long silent = java.util.Arrays.stream(Check.values())
                .filter(check -> config.active(check) && config.settings(check).silent()).count();
        plugin.getLogger().info("Own anticheat: " + active + " checks active, " + silent + " of them silent");
    }

    /** From the plugin's {@code onDisable}. */
    public void stop() {
        if (ticker != null) {
            ticker.cancel();
        }
        HandlerList.unregisterAll(this);
        if (listener != null) {
            PacketEvents.getAPI().getEventManager().unregisterListener(listener);
        }
        players.clear();
        if (initialized) {
            PacketEvents.getAPI().terminate();
            initialized = false;
        }
    }

    private CheckConfig readConfig() {
        File file = new File(plugin.getDataFolder(), CONFIG_FILE);
        if (!file.exists()) {
            plugin.saveResource(CONFIG_FILE, false);
        }
        CheckConfig read = CheckConfig.from(YamlConfiguration.loadConfiguration(file),
                problem -> plugin.getLogger().warning(CONFIG_FILE + ": " + problem));
        Set<Check.Category> covered = EnumSet.noneOf(Check.Category.class);
        for (Check.Category category : Check.Category.values()) {
            for (String other : read.offWith(category)) {
                if (plugin.getServer().getPluginManager().getPlugin(other) != null) {
                    covered.add(category);
                    plugin.getLogger().info("Own " + category.key() + " checks are off, " + other + " covers them");
                }
            }
        }
        return covered.isEmpty() ? read : read.without(covered);
    }

    private void tick() {
        tick++;
        long now = System.currentTimeMillis();
        Map<Integer, TargetHistory.Box> boxes = new HashMap<>();
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            BoundingBox box = player.getBoundingBox();
            boxes.put(player.getEntityId(), new TargetHistory.Box(box.getMinX(), box.getMinY(), box.getMinZ(),
                    box.getMaxX(), box.getMaxY(), box.getMaxZ()));
        }
        history.record(tick, boxes);
        List<CheckPlayer> gone = new ArrayList<>();
        for (CheckPlayer checked : players.values()) {
            Player player = plugin.getServer().getPlayer(checked.id);
            if (player == null) {
                gone.add(checked);
                continue;
            }
            checked.exempt = exempt(player);
            checked.inVehicle = player.isInsideVehicle();
            if (movement) {
                checked.moveState = Surroundings.of(player);
            }
            checked.entityRange = Ranges.entity(player);
            if (pings) {
                int id = checked.transactions.next(now, tick);
                try {
                    PacketEvents.getAPI().getPlayerManager().sendPacket(player, new WrapperPlayServerPing(id));
                } catch (RuntimeException e) {
                    // The connection is closing.
                }
            }
        }
        gone.forEach(checked -> players.remove(checked.id, checked));
    }

    private static boolean exempt(Player player) {
        GameMode mode = player.getGameMode();
        return mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        join(event.getPlayer());
    }

    private void join(Player player) {
        if (Bedrock.is(player.getUniqueId())) {
            // Geyser translates their movement; Java's rules do not fit it.
            return;
        }
        players.put(player.getUniqueId(), new CheckPlayer(player.getUniqueId(), player.getName(),
                player.getEntityId(), config, history, host, task -> plugin.getServer().getScheduler()
                .runTask(plugin, task)));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        players.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(BlockDamageEvent event) {
        CheckPlayer checked = players.get(event.getPlayer().getUniqueId());
        if (checked != null && !exempt(event.getPlayer())) {
            Block block = event.getBlock();
            checked.breaking.started(block.getX(), block.getY(), block.getZ(), System.currentTimeMillis());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        CheckPlayer checked = players.get(player.getUniqueId());
        if (checked == null || exempt(player)) {
            return;
        }
        long now = System.currentTimeMillis();
        Block block = event.getBlock();
        Location centre = block.getLocation().add(0.5, 0.5, 0.5);
        double distance = player.getEyeLocation().distance(centre);
        checked.breaking.broke(block.getX(), block.getY(), block.getZ(), breakSpeed(block, player), distance,
                Ranges.block(player), tick, now);
        String material = block.getType().name();
        if (DIGGING.contains(material)) {
            checked.breaking.dug(now);
        }
        String ore = RARE_ORES.get(material);
        if (ore != null) {
            List<int[]> open = new ArrayList<>();
            for (BlockFace side : SIDES) {
                Block next = block.getRelative(side);
                if (!next.getType().isOccluding()) {
                    open.add(new int[] {next.getX(), next.getY(), next.getZ()});
                }
            }
            checked.breaking.brokeOre(ore, block.getX(), block.getY(), block.getZ(), open, now);
        }
    }

    /** 0 when the server cannot tell; FastBreak then skips the block. */
    private static float breakSpeed(Block block, Player player) {
        try {
            return block.getBreakSpeed(player);
        } catch (LinkageError | RuntimeException e) {
            return 0;
        }
    }

    /** What the movement checks need to know about the blocks and effects around a player. Main thread only. */
    private static final class Surroundings {

        private static final Set<String> SPECIAL = Set.of("COBWEB", "POWDER_SNOW", "BUBBLE_COLUMN", "SCAFFOLDING",
                "HONEY_BLOCK", "SWEET_BERRY_BUSH", "LADDER", "VINE", "TWISTING_VINES", "TWISTING_VINES_PLANT",
                "WEEPING_VINES", "WEEPING_VINES_PLANT", "CAVE_VINES", "CAVE_VINES_PLANT");
        private static final Set<String> SLIPPERY = Set.of("ICE", "PACKED_ICE", "BLUE_ICE", "FROSTED_ICE",
                "SOUL_SAND", "SOUL_SOIL");
        /** Below the feet, how far down ground still counts, and how far down bouncy blocks matter. */
        private static final double GROUND_DEPTH = 1.5;
        private static final int BOUNCE_DEPTH = 4;
        private static final PotionEffectType LEVITATION = effect("levitation");
        private static final PotionEffectType SLOW_FALLING = effect("slow_falling");
        private static final PotionEffectType JUMP_BOOST = effect("jump_boost");
        private static final Attribute MOVEMENT_SPEED = attribute("MOVEMENT_SPEED", "GENERIC_MOVEMENT_SPEED");
        /** Only since Minecraft 1.20.5; before, every player steps 0.6 blocks. */
        private static final Attribute STEP_HEIGHT = attribute("STEP_HEIGHT", "GENERIC_STEP_HEIGHT");

        static MovementChecks.State of(Player player) {
            boolean exempt = player.getAllowFlight() || player.isFlying() || player.isGliding() || player.isRiptiding()
                    || player.isInsideVehicle() || player.isDead() || player.isClimbing() || has(player, LEVITATION)
                    || has(player, SLOW_FALLING);
            BoundingBox box = player.getBoundingBox();
            World world = player.getWorld();
            double[][] corners = {{box.getMinX(), box.getMinZ()}, {box.getMaxX(), box.getMinZ()},
                    {box.getMinX(), box.getMaxZ()}, {box.getMaxX(), box.getMaxZ()}};
            boolean ground = false;
            boolean liquidBelow = true;
            boolean slippery = false;
            boolean bouncy = false;
            boolean special = false;
            boolean liquid = player.isInWater() || player.isSwimming();
            for (double[] corner : corners) {
                int x = (int) Math.floor(corner[0]);
                int z = (int) Math.floor(corner[1]);
                for (double depth = 0.01; depth <= GROUND_DEPTH; depth += 0.5) {
                    if (!world.getBlockAt(x, (int) Math.floor(box.getMinY() - depth), z).isPassable()) {
                        ground = true;
                    }
                }
                Block below = world.getBlockAt(x, (int) Math.floor(box.getMinY() - 0.01), z);
                liquidBelow &= below.isLiquid();
                slippery |= SLIPPERY.contains(below.getType().name());
                for (int down = 1; down <= BOUNCE_DEPTH && !bouncy; down++) {
                    String type = world.getBlockAt(x, (int) Math.floor(box.getMinY()) - down, z).getType().name();
                    bouncy = type.equals("SLIME_BLOCK") || type.endsWith("_BED");
                }
                for (int y = (int) Math.floor(box.getMinY()); y <= (int) Math.floor(box.getMaxY()); y++) {
                    Block inside = world.getBlockAt(x, y, z);
                    special |= SPECIAL.contains(inside.getType().name());
                    liquid |= inside.isLiquid();
                }
            }
            return new MovementChecks.State(exempt || special, ground, liquid, liquidBelow && !ground(corners, world, box),
                    slippery, bouncy, has(player, JUMP_BOOST), speedFactor(player), player.isHandRaised(),
                    walled(world, box), stepHeight(player));
        }

        /** Whether a block stands right beside the player at feet or head height, where it can stop knockback. */
        private static boolean walled(World world, BoundingBox box) {
            int minX = (int) Math.floor(box.getMinX() - 0.5);
            int maxX = (int) Math.floor(box.getMaxX() + 0.5);
            int minZ = (int) Math.floor(box.getMinZ() - 0.5);
            int maxZ = (int) Math.floor(box.getMaxZ() + 0.5);
            int feet = (int) Math.floor(box.getMinY() + 0.01);
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int y = feet; y <= feet + 1; y++) {
                        if (!world.getBlockAt(x, y, z).isPassable()) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }

        private static double stepHeight(Player player) {
            if (STEP_HEIGHT == null) {
                return 0.6;
            }
            AttributeInstance step = player.getAttribute(STEP_HEIGHT);
            return step == null ? 0.6 : step.getValue();
        }

        /** Whether anything solid is level with the feet, e.g. the edge of a pool the player stands on. */
        private static boolean ground(double[][] corners, World world, BoundingBox box) {
            for (double[] corner : corners) {
                Block below = world.getBlockAt((int) Math.floor(corner[0]), (int) Math.floor(box.getMinY() - 0.01),
                        (int) Math.floor(corner[1]));
                if (!below.isPassable() && !below.isLiquid()) {
                    return true;
                }
            }
            return false;
        }

        /** Movement speed against a normal one; sprinting is already in the limit. */
        private static double speedFactor(Player player) {
            if (MOVEMENT_SPEED == null) {
                return 1;
            }
            AttributeInstance speed = player.getAttribute(MOVEMENT_SPEED);
            if (speed == null) {
                return 1;
            }
            return speed.getValue() / (player.isSprinting() ? 0.13 : 0.1);
        }

        private static boolean has(Player player, PotionEffectType type) {
            return type != null && player.hasPotionEffect(type);
        }

        @SuppressWarnings("deprecation")
        private static PotionEffectType effect(String key) {
            try {
                return PotionEffectType.getByKey(NamespacedKey.minecraft(key));
            } catch (LinkageError | RuntimeException e) {
                return null;
            }
        }

        private static Attribute attribute(String... names) {
            for (String name : names) {
                try {
                    return (Attribute) Attribute.class.getField(name).get(null);
                } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
                    // Renamed in 1.21.3; try the next name.
                }
            }
            return null;
        }
    }

    /** The interaction ranges of a player; the attributes for them only exist since Minecraft 1.20.5. */
    private static final class Ranges {

        private static final Attribute ENTITY = attribute("ENTITY_INTERACTION_RANGE");
        private static final Attribute BLOCK = attribute("BLOCK_INTERACTION_RANGE");

        static double entity(Player player) {
            return value(player, ENTITY, 3.0);
        }

        static double block(Player player) {
            return value(player, BLOCK, 4.5);
        }

        private static double value(Player player, Attribute attribute, double fallback) {
            if (attribute == null) {
                return fallback;
            }
            AttributeInstance instance = player.getAttribute(attribute);
            return instance == null ? fallback : instance.getValue();
        }

        private static Attribute attribute(String name) {
            try {
                return (Attribute) Attribute.class.getField(name).get(null);
            } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
                return null;
            }
        }
    }

    /** Bedrock players joining through Geyser and Floodgate. */
    private static final class Bedrock {

        private static final Method IS_FLOODGATE_PLAYER = floodgate();
        private static final Object API = api();

        static boolean is(UUID id) {
            if (IS_FLOODGATE_PLAYER != null && API != null) {
                try {
                    return (boolean) IS_FLOODGATE_PLAYER.invoke(API, id);
                } catch (ReflectiveOperationException | RuntimeException e) {
                    plugin().log(Level.FINE, "Floodgate could not tell whether " + id + " plays on Bedrock", e);
                }
            }
            // Floodgate gives Bedrock players without a linked Java account a UUID with zeros in front.
            return id.getMostSignificantBits() == 0;
        }

        private static java.util.logging.Logger plugin() {
            return java.util.logging.Logger.getLogger("Argos");
        }

        private static Method floodgate() {
            try {
                return Class.forName("org.geysermc.floodgate.api.FloodgateApi").getMethod("isFloodgatePlayer",
                        UUID.class);
            } catch (ReflectiveOperationException | LinkageError e) {
                return null;
            }
        }

        private static Object api() {
            try {
                return Class.forName("org.geysermc.floodgate.api.FloodgateApi").getMethod("getInstance").invoke(null);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                return null;
            }
        }
    }
}
