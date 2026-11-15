package dev.argos.agent.replay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.argos.common.Messages;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.profile.PlayerProfile;

/**
 * One staff member watching one recording: the clock, what is shown to them, and the hotbar they control it with,
 * laid out like a video player: play and pause in the middle, back and forward next to it by a length the viewer
 * picks, the speed and the jump to the flag beside those, the players at the start and the way out at the end.
 * Main thread only.
 */
final class ReplaySession {

    static final double[] SPEEDS = {0.1, 0.25, 0.5, 1, 2, 4};
    /** How far back and forward jump, in milliseconds; a right-click on either picks the next. */
    static final int[] JUMPS = {100, 500, 1_000, 2_000, 5_000, 10_000};
    private static final int TICK_MILLIS = 50;
    /** Steps up to this long play their swings, hits and sounds; longer jumps skip them. */
    private static final int EFFECT_STEP_MILLIS = 1_000;
    /** Blocks walked between two step sounds. */
    private static final double STEP_BLOCKS = 1.6;
    private static final String[] NO_SOUNDS = {null, null};
    /** The sounds of a projectile when it appears and when it is gone. */
    private static final Map<String, String[]> PROJECTILES = Map.ofEntries(
            Map.entry("arrow", new String[] {"minecraft:entity.arrow.shoot", "minecraft:entity.arrow.hit"}),
            Map.entry("spectral_arrow", new String[] {"minecraft:entity.arrow.shoot", "minecraft:entity.arrow.hit"}),
            Map.entry("trident", new String[] {"minecraft:item.trident.throw", "minecraft:item.trident.hit"}),
            Map.entry("snowball", new String[] {"minecraft:entity.snowball.throw", null}),
            Map.entry("egg", new String[] {"minecraft:entity.egg.throw", null}),
            Map.entry("ender_pearl", new String[] {"minecraft:entity.ender_pearl.throw", null}),
            Map.entry("splash_potion", new String[] {"minecraft:entity.splash_potion.throw",
                    "minecraft:entity.splash_potion.break"}),
            Map.entry("potion", new String[] {"minecraft:entity.splash_potion.throw",
                    "minecraft:entity.splash_potion.break"}),
            Map.entry("firework_rocket", new String[] {"minecraft:entity.firework_rocket.launch",
                    "minecraft:entity.firework_rocket.blast"}),
            Map.entry("wind_charge", new String[] {"minecraft:entity.wind_charge.throw",
                    "minecraft:entity.wind_charge.wind_burst"}),
            Map.entry("tnt", new String[] {"minecraft:entity.tnt.primed", null}));
    /** Mobs that make a sound now and then on their own. */
    private static final Set<String> AMBIENT = Set.of("zombie", "husk", "drowned", "zombie_villager", "skeleton",
            "stray", "wither_skeleton", "spider", "cave_spider", "enderman", "witch", "cow", "pig", "sheep",
            "chicken", "wolf", "cat", "villager", "horse", "donkey", "fox", "goat", "llama", "parrot", "piglin",
            "zombified_piglin", "blaze", "ghast", "phantom", "pillager", "vindicator", "evoker", "ravager");

    private final Messages messages;
    private final NamespacedKey controlKey;
    final Player viewer;
    final Replays.Prepared prepared;
    private final ReplayWorld.Area area;
    private final ReplayData data;
    private final World world;
    private final ReplayView view;
    private final List<Actor> actors = new ArrayList<>();
    private final Actor subject;
    private final BossBar bar;
    private final String label;
    private double time;
    /** Starts paused, at the beginning; the viewer looks around first and plays when ready. */
    private boolean playing;
    private int speed = 3;
    private int jump = 4;
    private int applied;
    private Actor eyes;
    private int ticks;
    private long lastControl;

    /** A recorded player or entity as this viewer sees it. */
    private static final class Actor {

        final ReplayData.Track track;
        final int entityId = ReplayView.newEntityId();
        final UUID profileId;
        final boolean living;
        boolean spawned;
        boolean unsupported;
        double[] pose;
        int state = -1;
        int gear = -2;
        /** Blocks walked since the last step sound. */
        double walked;
        /** The highest point since leaving the ground, for the landing sound. */
        double airPeak = Double.NaN;
        double lastFlinch = -1e9;
        double nextAmbient;

        Actor(ReplayData.Track track) {
            this.track = track;
            this.profileId = track.isPlayer() ? UUID.randomUUID() : null;
            this.living = track.isPlayer() || ReplayView.isLiving(track.type);
            this.nextAmbient = 2_000 + new Random(entityId).nextInt(10_000);
        }

        /** The entity type without its namespace, e.g. {@code zombie}; players are {@code player}. */
        String kind() {
            return track.isPlayer() ? "player" : track.type.substring(track.type.indexOf(':') + 1);
        }
    }

    ReplaySession(Messages messages, NamespacedKey controlKey, Logger logger, Player viewer, Replays.Prepared prepared,
            String label) {
        this.messages = messages;
        this.controlKey = controlKey;
        this.viewer = viewer;
        this.prepared = prepared;
        this.data = prepared.data;
        this.area = prepared.area;
        this.world = prepared.world;
        this.view = new ReplayView(viewer, logger);
        this.label = label;
        Actor found = null;
        for (ReplayData.Track track : data.players) {
            Actor actor = new Actor(track);
            actors.add(actor);
            if (data.subject.equals(track.id)) {
                found = actor;
            }
        }
        for (ReplayData.Track track : data.entities) {
            actors.add(new Actor(track));
        }
        this.subject = found;
        this.bar = viewer.getServer().createBossBar(subject.track.name, BarColor.RED, BarStyle.SOLID);
    }

    /** Takes the viewer into the replay, at its beginning; their own things are already saved. */
    void start(boolean nightVision) {
        // A replay watched before may have left the blocks of a later moment.
        for (int i = data.changes.size() - 1; i >= 0; i--) {
            place(i, false);
        }
        applied = 0;
        double[] pose = shifted(subject.track.pose(0));
        double yaw = Math.toRadians(pose[3]);
        Location at = new Location(world, pose[0] + Math.sin(yaw) * 4, pose[1] + 2, pose[2] - Math.cos(yaw) * 4,
                (float) pose[3], 20);
        viewer.teleport(at);
        viewer.setGameMode(GameMode.ADVENTURE);
        viewer.setAllowFlight(true);
        viewer.setFlying(true);
        viewer.setInvulnerable(true);
        viewer.setFallDistance(0);
        if (nightVision) {
            viewer.addPotionEffect(ViewerState.nightVision());
        }
        viewer.getInventory().clear();
        items();
        viewer.getInventory().setHeldItemSlot(4);
        bar.addPlayer(viewer);
        hud(true);
    }

    void tick() {
        ticks++;
        if (ticks < 3) {
            // The client first settles into the world, then gets the actors.
            return;
        }
        double previous = time;
        if (playing) {
            time = Math.min(data.length, time + TICK_MILLIS * SPEEDS[speed]);
            if (time >= data.length) {
                playing = false;
                items();
                viewer.sendMessage(messages.get("replay.end"));
            }
        }
        update(previous, time, ticks > 3 && time > previous && time - previous <= EFFECT_STEP_MILLIS);
        if (eyes != null && ticks % 20 == 0) {
            keepNear(eyes);
        }
        if (viewer.getLocation().getY() < world.getMinHeight() - 16) {
            goTo(subject);
        }
        hud(ticks % 10 == 0);
    }

    /** What the hotbar item with this action does; right or left click. */
    void control(String action, boolean right) {
        long now = System.currentTimeMillis();
        if (now - lastControl < 120) {
            return;
        }
        lastControl = now;
        view.optional("click sounds", () -> viewer.playSound(viewer.getLocation(), "minecraft:ui.button.click",
                SoundCategory.MASTER, 0.3f, 1.6f));
        switch (action) {
            case "rewind" -> jumpOrChange(-1, right);
            case "forward" -> jumpOrChange(1, right);
            case "play" -> {
                if (!playing && time >= data.length) {
                    seek(0);
                }
                playing = !playing;
            }
            case "speed" -> speed = Math.clamp(speed + (right ? 1 : -1), 0, SPEEDS.length - 1);
            case "moment" -> seek(Math.max(0, data.length - 5_000));
            case "players" -> openPlayers();
            default -> {
                return;
            }
        }
        items();
        hud(true);
    }

    /** A click in the players menu. */
    void menuClick(PlayersMenu menu, int slot, boolean right) {
        int index = menu.actor(slot);
        if (index < 0) {
            return;
        }
        viewer.closeInventory();
        Actor actor = actors.get(index);
        if (right) {
            watchThrough(actor);
        } else {
            leaveEyes();
            goTo(actor);
        }
    }

    void leaveEyes() {
        if (eyes != null) {
            eyes = null;
            view.camera(viewer.getEntityId());
        }
    }

    /** A chunk of the area loaded, maybe with the blocks of another moment. */
    void reconcile(int chunkX, int chunkZ) {
        List<Integer> here = new ArrayList<>();
        for (int i = 0; i < data.changes.size(); i++) {
            ReplayData.Change change = data.changes.get(i);
            if ((change.x() + area.offsetX) >> 4 == chunkX && (change.z() + area.offsetZ) >> 4 == chunkZ) {
                here.add(i);
            }
        }
        for (int k = here.size() - 1; k >= 0; k--) {
            place(here.get(k), false);
        }
        for (int i : here) {
            if (i < applied) {
                place(i, true);
            }
        }
    }

    /** Takes back everything shown; the caller gives the viewer their things back. */
    void end() {
        leaveEyes();
        for (Actor actor : actors) {
            if (actor.spawned) {
                view.remove(actor.entityId, actor.profileId);
                actor.spawned = false;
            }
        }
        bar.removeAll();
        if (viewer.getOpenInventory().getTopInventory().getHolder() instanceof PlayersMenu) {
            viewer.closeInventory();
        }
    }

    String action(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(controlKey, PersistentDataType.STRING);
    }

    /** A left-click jumps by the chosen length; a right-click on either button picks the next length. */
    private void jumpOrChange(int direction, boolean right) {
        if (right) {
            jump = (jump + 1) % JUMPS.length;
        } else {
            seek(time + direction * JUMPS[jump]);
        }
    }

    private void seek(double target) {
        double previous = time;
        time = Math.clamp(target, 0, data.length);
        update(previous, time, time > previous && time - previous <= EFFECT_STEP_MILLIS);
    }

    private void update(double previous, double now, boolean effects) {
        while (applied < data.changes.size() && data.changes.get(applied).time() <= now) {
            if (effects) {
                int index = applied;
                view.optional("block particles", () -> breakEffect(index));
                view.optional("block sounds", () -> blockSound(index));
            }
            place(applied++, true);
        }
        while (applied > 0 && data.changes.get(applied - 1).time() > now) {
            place(--applied, false);
        }
        boolean moveEntities = ticks % 2 == 0 || !effects;
        for (Actor actor : actors) {
            if (actor.unsupported) {
                continue;
            }
            if (!actor.track.present(now)) {
                if (actor.spawned) {
                    if (effects) {
                        goneSound(actor, now);
                    }
                    view.remove(actor.entityId, actor.profileId);
                    actor.spawned = false;
                    if (actor == eyes) {
                        leaveEyes();
                    }
                }
                continue;
            }
            double[] pose = shifted(actor.track.pose(now));
            if (!actor.spawned) {
                spawn(actor, pose, now);
                if (effects && actor.spawned) {
                    sound(pose, PROJECTILES.getOrDefault(actor.kind(), NO_SOUNDS)[0], SoundCategory.NEUTRAL, 1f, 1f);
                }
                continue;
            }
            if (effects && actor.track.isPlayer()) {
                movementSounds(actor, pose, actor.track.stateAt(now));
            }
            if ((actor.track.isPlayer() || moveEntities) && moved(actor.pose, pose)) {
                boolean onGround = actor.track.isPlayer() && (actor.track.stateAt(now) & 1) != 0;
                view.move(actor.entityId, pose, onGround, actor.living);
                actor.pose = pose;
            }
            if (actor.track.isPlayer()) {
                int state = actor.track.stateAt(now) & 0x7F;
                if (state != actor.state) {
                    view.state(actor.entityId, state, actor == subject);
                    actor.state = state;
                }
                int gear = actor.track.gearAt(now);
                if (gear != actor.gear) {
                    view.gear(actor.entityId, gear < 0 ? null : actor.track.gear[gear]);
                    actor.gear = gear;
                }
            }
            if (effects) {
                if (any(actor.track.swings, previous, now)) {
                    view.swing(actor.entityId);
                }
                if (any(actor.track.flinches, previous, now)) {
                    view.flinch(actor.entityId, (float) pose[3]);
                    actor.lastFlinch = now;
                    sound(pose, "minecraft:entity." + actor.kind() + ".hurt", category(actor), 1f, 1f);
                }
                if (!actor.track.isPlayer() && AMBIENT.contains(actor.kind()) && now >= actor.nextAmbient) {
                    actor.nextAmbient = now + 6_000 + new Random((long) now ^ actor.entityId).nextInt(8_000);
                    if (viewer.getLocation().distanceSquared(location(pose)) < 24 * 24) {
                        sound(pose, "minecraft:entity." + actor.kind() + ".ambient", category(actor), 0.8f, 1f);
                    }
                }
            }
        }
        if (effects) {
            markers(previous, now);
        }
    }

    private void spawn(Actor actor, double[] pose, double now) {
        try {
            if (actor.track.isPlayer()) {
                int state = actor.track.stateAt(now) & 0x7F;
                view.spawnPlayer(actor.entityId, actor.profileId, actor.track, pose, state, actor == subject);
                int gear = actor.track.gearAt(now);
                view.gear(actor.entityId, gear < 0 ? null : actor.track.gear[gear]);
                actor.state = state;
                actor.gear = gear;
            } else if (!view.spawnEntity(actor.entityId, actor.track, pose)) {
                actor.unsupported = true;
                return;
            }
        } catch (RuntimeException | LinkageError e) {
            // One entity this server cannot show leaves the others in the replay.
            actor.unsupported = true;
            return;
        }
        actor.spawned = true;
        actor.pose = pose;
        if (actor == eyes) {
            view.camera(actor.entityId);
        }
    }

    private void markers(double previous, double now) {
        for (ReplayData.Chat line : data.chat) {
            if (line.time() > previous && line.time() <= now) {
                viewer.sendMessage(messages.get("replay.chat", seconds(line.time()), line.name(), line.message()));
            }
        }
        for (ReplayData.Hit hit : data.hits) {
            if (hit.time() > previous && hit.time() <= now) {
                viewer.sendMessage(messages.get("replay.hit", seconds(hit.time()), who(hit), decimal(hit.distance()),
                        decimal(hit.damage())));
                Actor victim = hit.other() == null ? null : player(hit.other());
                if (victim != null && victim.spawned) {
                    view.optional("hit particles", () -> viewer.spawnParticle(Particle.CRIT, victim.pose[0],
                            victim.pose[1] + 1.2, victim.pose[2], 10, 0.3, 0.4, 0.3, 0.2));
                }
                if (subject.spawned) {
                    sound(subject.pose, "minecraft:entity.player.attack.strong", SoundCategory.PLAYERS, 0.8f, 1f);
                }
            }
        }
        for (ReplayData.Hit hit : data.hurt) {
            if (hit.time() > previous && hit.time() <= now) {
                viewer.sendMessage(messages.get("replay.hurt", seconds(hit.time()), who(hit),
                        hit.distance() < 0 ? "?" : decimal(hit.distance()), decimal(hit.damage())));
            }
        }
        for (ReplayData.Explosion explosion : data.explosions) {
            if (explosion.time() > previous && explosion.time() <= now) {
                Location at = new Location(world, explosion.x() + area.offsetX, explosion.y(),
                        explosion.z() + area.offsetZ);
                view.optional("explosions", () -> viewer.spawnParticle(Particle.EXPLOSION_EMITTER, at, 1));
                sound(new double[] {at.getX(), at.getY(), at.getZ()}, "minecraft:entity.generic.explode",
                        SoundCategory.BLOCKS, 4f, 1f);
            }
        }
    }

    /** Steps on the block below, and the thud of a landing after a fall. */
    private void movementSounds(Actor actor, double[] pose, int state) {
        boolean onGround = (state & 1) != 0;
        if (!onGround || (state & (8 | 16 | 32)) != 0) {
            actor.walked = 0;
            if (!onGround && (state & (8 | 16)) == 0) {
                actor.airPeak = Double.isNaN(actor.airPeak) ? pose[1] : Math.max(actor.airPeak, pose[1]);
            }
            return;
        }
        if (!Double.isNaN(actor.airPeak)) {
            double fall = actor.airPeak - pose[1];
            actor.airPeak = Double.NaN;
            if (fall > 3.5) {
                sound(pose, "minecraft:entity.player.big_fall", SoundCategory.PLAYERS, 1f, 1f);
            } else if (fall > 1.5) {
                sound(pose, "minecraft:entity.player.small_fall", SoundCategory.PLAYERS, 1f, 1f);
            }
        }
        if (actor.pose == null || (state & 4) != 0) {
            return;
        }
        actor.walked += Math.hypot(pose[0] - actor.pose[0], pose[2] - actor.pose[2]);
        if (actor.walked < STEP_BLOCKS) {
            return;
        }
        actor.walked = 0;
        view.optional("step sounds", () -> {
            Block below = world.getBlockAt((int) Math.floor(pose[0]), (int) Math.floor(pose[1] - 0.2),
                    (int) Math.floor(pose[2]));
            if (!below.getType().isAir()) {
                viewer.playSound(location(pose), below.getBlockData().getSoundGroup().getStepSound(),
                        SoundCategory.PLAYERS, 0.3f, pitch(1f));
            }
        });
    }

    /** A mob that took damage and then vanished died; a projectile that vanished hit something. */
    private void goneSound(Actor actor, double now) {
        if (actor.track.isPlayer()) {
            return;
        }
        if (actor.track.pickedBy != null && Math.abs(now - actor.track.pickedAt) < 1_000) {
            Actor picker = player(actor.track.pickedBy);
            if (picker != null && picker.spawned) {
                view.collect(actor.entityId, picker.entityId, actor.track.amount);
                sound(picker.pose, "minecraft:entity.item.pickup", SoundCategory.PLAYERS, 0.3f,
                        1.4f + new Random(actor.entityId).nextFloat() * 0.4f);
            }
            return;
        }
        String[] projectile = PROJECTILES.get(actor.kind());
        if (projectile != null) {
            sound(actor.pose, projectile[1], SoundCategory.NEUTRAL, 1f, 1f);
        } else if (actor.living && now - actor.lastFlinch < 2_000) {
            sound(actor.pose, "minecraft:entity." + actor.kind() + ".death", category(actor), 1f, 1f);
            view.optional("death particles", () -> viewer.spawnParticle(Particle.POOF, actor.pose[0],
                    actor.pose[1] + 0.5, actor.pose[2], 12, 0.3, 0.4, 0.3, 0.02));
        }
    }

    private void blockSound(int index) {
        BlockData before = area.before[index];
        BlockData after = area.after[index];
        ReplayData.Change change = data.changes.get(index);
        Location at = new Location(world, change.x() + area.offsetX + 0.5, change.y() + 0.5,
                change.z() + area.offsetZ + 0.5);
        if (after == null && before != null) {
            viewer.playSound(at, before.getSoundGroup().getBreakSound(), SoundCategory.BLOCKS, 1f, pitch(0.8f));
        } else if (after != null) {
            viewer.playSound(at, after.getSoundGroup().getPlaceSound(), SoundCategory.BLOCKS, 1f, pitch(0.8f));
        }
    }

    /** A sound at a pose, its pitch following the speed: slow motion sounds deeper. */
    private void sound(double[] pose, String key, SoundCategory category, float volume, float pitch) {
        if (key == null || pose == null) {
            return;
        }
        view.optional("sounds", () -> viewer.playSound(location(pose), key, category, volume, pitch(pitch)));
    }

    private float pitch(float base) {
        return (float) Math.clamp(base * Math.clamp(SPEEDS[speed], 0.5, 2.0), 0.5, 2.0);
    }

    private static SoundCategory category(Actor actor) {
        return actor.track.isPlayer() ? SoundCategory.PLAYERS : SoundCategory.HOSTILE;
    }

    private void breakEffect(int index) {
        BlockData before = area.before[index];
        if (before == null || area.after[index] != null) {
            return;
        }
        ReplayData.Change change = data.changes.get(index);
        viewer.spawnParticle(Particle.BLOCK, change.x() + area.offsetX + 0.5, change.y() + 0.5,
                change.z() + area.offsetZ + 0.5, 16, 0.25, 0.25, 0.25, before);
    }

    private void place(int index, boolean after) {
        ReplayData.Change change = data.changes.get(index);
        int x = change.x() + area.offsetX;
        int z = change.z() + area.offsetZ;
        if (change.y() < world.getMinHeight() || change.y() >= world.getMaxHeight()
                || !world.isChunkLoaded(x >> 4, z >> 4)) {
            // Set when the chunk loads.
            return;
        }
        BlockData state = after ? area.after[index] : area.before[index];
        Block block = world.getBlockAt(x, change.y(), z);
        if (state == null) {
            block.setType(Material.AIR, false);
        } else {
            block.setBlockData(state, false);
        }
    }

    private void openPlayers() {
        List<Integer> players = new ArrayList<>();
        for (int i = 0; i < actors.size(); i++) {
            if (actors.get(i).track.isPlayer()) {
                players.add(i);
            }
        }
        // The recorded player first.
        players.sort((a, b) -> Boolean.compare(actors.get(b) == subject, actors.get(a) == subject));
        PlayersMenu menu = new PlayersMenu(this, messages.get("replay.players.title"), players.size());
        for (int index : players) {
            menu.add(index, head(actors.get(index)));
        }
        viewer.openInventory(menu.getInventory());
    }

    private ItemStack head(Actor actor) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        ItemMeta meta = head.getItemMeta();
        textured(meta, actor.track.skin == null ? null : skinUrl(actor.track.skin[0]), actor.track.name);
        boolean recorded = actor == subject;
        meta.setDisplayName(messages.get(recorded ? "replay.players.recorded" : "replay.players.other",
                actor.track.name));
        List<String> lore = new ArrayList<>();
        if (recorded) {
            lore.add(messages.get("replay.players.recorded-lore", label));
        }
        lore.add(messages.get("replay.players.lore-go"));
        lore.add(messages.get("replay.players.lore-eyes"));
        meta.setLore(lore);
        head.setItemMeta(meta);
        return head;
    }

    private void watchThrough(Actor actor) {
        if (!actor.spawned) {
            viewer.sendMessage(messages.get("replay.not-here", actor.track.name));
            return;
        }
        eyes = actor;
        goTo(actor);
        view.camera(actor.entityId);
        viewer.sendMessage(messages.get("replay.eyes", actor.track.name));
    }

    /** The view follows someone only as far as the viewer's chunks reach; stay close to them. */
    private void keepNear(Actor actor) {
        if (actor.spawned && viewer.getLocation().distanceSquared(location(actor.pose)) > 20 * 20) {
            goTo(actor);
        }
    }

    private void goTo(Actor actor) {
        double[] pose = actor.spawned ? actor.pose : shifted(actor.track.pose(time));
        Location at = location(pose).add(0, 1.5, 0);
        at.setYaw(viewer.getLocation().getYaw());
        at.setPitch(viewer.getLocation().getPitch());
        viewer.teleport(at);
        viewer.setFlying(true);
    }

    private void hud(boolean actionBar) {
        bar.setTitle(messages.get("replay.bar", subject.track.name, label, clock(time), clock(data.length)));
        bar.setProgress(data.length == 0 ? 1 : Math.clamp(time / data.length, 0, 1));
        if (actionBar) {
            Actor shown = eyes != null ? eyes : subject;
            viewer.spigot().sendMessage(ChatMessageType.ACTION_BAR, new TextComponent(messages.get("replay.actionbar",
                    playing ? "▶" : "❚❚", speedLabel(SPEEDS[speed]), seconds(time), shown.track.name,
                    Integer.toString(shown.track.pingAt(time)))));
        }
    }

    private void items() {
        var inventory = viewer.getInventory();
        String skin = subject.track.skin == null ? null : skinUrl(subject.track.skin[0]);
        inventory.setItem(0, item(skin, "players", messages.get("replay.item.players"),
                messages.get("replay.item.players-lore")));
        String length = jumpLabel(JUMPS[jump]);
        inventory.setItem(2, item(ReplayIcons.SPEED, "speed", messages.get("replay.item.speed",
                speedLabel(SPEEDS[speed])), messages.get("replay.item.speed-lore")));
        inventory.setItem(3, item(ReplayIcons.REWIND, "rewind", messages.get("replay.item.rewind", length),
                messages.get("replay.item.rewind-lore", length), messages.get("replay.item.jump-lore")));
        inventory.setItem(4, playing
                ? item(ReplayIcons.PAUSE, "play", messages.get("replay.item.pause"),
                        messages.get("replay.item.play-lore"))
                : item(ReplayIcons.PLAY, "play", messages.get("replay.item.play"),
                        messages.get("replay.item.play-lore")));
        inventory.setItem(5, item(ReplayIcons.FORWARD, "forward", messages.get("replay.item.forward", length),
                messages.get("replay.item.forward-lore", length), messages.get("replay.item.jump-lore")));
        inventory.setItem(6, item(ReplayIcons.MOMENT, "moment", messages.get("replay.item.moment"),
                messages.get("replay.item.moment-lore")));
        inventory.setItem(7, null);
        inventory.setItem(8, item(ReplayIcons.LEAVE, "leave", messages.get("replay.item.leave"),
                messages.get("replay.item.leave-lore")));
    }

    /** A head with this texture, or a plain one when the texture is {@code null} or does not take. */
    private ItemStack item(String texture, String action, String name, String... lore) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        ItemMeta meta = item.getItemMeta();
        textured(meta, texture, null);
        meta.setDisplayName(name);
        meta.setLore(List.of(lore));
        meta.addItemFlags(ItemFlag.values());
        meta.getPersistentDataContainer().set(controlKey, PersistentDataType.STRING, action);
        item.setItemMeta(meta);
        return item;
    }

    private static String jumpLabel(int millis) {
        return (millis < 1_000 ? Double.toString(millis / 1000.0) : Integer.toString(millis / 1000)) + " s";
    }

    /** Puts the texture on a head; the same texture always gets the same profile, so the client keeps it. */
    private void textured(ItemMeta meta, String texture, String name) {
        if (texture == null || !(meta instanceof SkullMeta skull)) {
            return;
        }
        view.optional("textured heads", () -> {
            PlayerProfile profile = viewer.getServer().createPlayerProfile(
                    UUID.nameUUIDFromBytes(texture.getBytes(StandardCharsets.UTF_8)), name);
            try {
                profile.getTextures().setSkin(URI.create(texture).toURL());
            } catch (java.net.MalformedURLException e) {
                return;
            }
            skull.setOwnerProfile(profile);
        });
    }

    private Actor player(String name) {
        for (Actor actor : actors) {
            if (actor.track.isPlayer() && name.equals(actor.track.name)) {
                return actor;
            }
        }
        return null;
    }

    private double[] shifted(double[] pose) {
        return new double[] {pose[0] + area.offsetX, pose[1], pose[2] + area.offsetZ, pose[3], pose[4]};
    }

    /** A place, with the direction when the pose has one. */
    private Location location(double[] pose) {
        return pose.length >= 5 ? new Location(world, pose[0], pose[1], pose[2], (float) pose[3], (float) pose[4])
                : new Location(world, pose[0], pose[1], pose[2]);
    }

    private static boolean moved(double[] before, double[] now) {
        return before == null || Math.abs(before[0] - now[0]) > 0.003 || Math.abs(before[1] - now[1]) > 0.003
                || Math.abs(before[2] - now[2]) > 0.003 || Math.abs(before[3] - now[3]) > 0.5
                || Math.abs(before[4] - now[4]) > 0.5;
    }

    private static boolean any(int[] times, double previous, double now) {
        for (int t : times) {
            if (t > previous && t <= now) {
                return true;
            }
        }
        return false;
    }

    /** The texture address inside a signed skin value, or {@code null}. */
    private static String skinUrl(String value) {
        try {
            JsonObject textures = JsonParser.parseString(new String(Base64.getDecoder().decode(value),
                    StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("textures");
            String url = textures.getAsJsonObject("SKIN").get("url").getAsString();
            return url.startsWith("http://textures.minecraft.net/") || url.startsWith("https://textures.minecraft.net/")
                    ? url : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String who(ReplayData.Hit hit) {
        return hit.other() != null ? hit.other() : hit.entity().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static String speedLabel(double value) {
        return (value == Math.rint(value) ? Integer.toString((int) value) : Double.toString(value)) + "×";
    }

    /** Seconds before the moment of the flag or report, e.g. "-12.4 s". */
    private String seconds(double at) {
        double before = (data.length - at) / 1000;
        return before < 0.05 ? "0.0 s" : String.format(Locale.ROOT, "−%.1f s", before);
    }

    private static String clock(double millis) {
        int seconds = (int) (millis / 1000);
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    private static String decimal(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
