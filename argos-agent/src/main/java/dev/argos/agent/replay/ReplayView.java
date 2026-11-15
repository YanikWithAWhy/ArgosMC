package dev.argos.agent.replay;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemSwingAnimation;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.pose.EntityPose;
import com.github.retrooper.packetevents.protocol.entity.type.EntityType;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.player.Equipment;
import com.github.retrooper.packetevents.protocol.player.EquipmentSlot;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.player.InteractionHand;
import com.github.retrooper.packetevents.protocol.player.TextureProperty;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerCamera;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerCollectItem;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityAnimation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEquipment;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityHeadLook;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerHurtAnimation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoRemove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSwingAnimation;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import io.github.retrooper.packetevents.util.SpigotReflectionUtil;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/**
 * Shows the recorded players and entities to one viewer only, with packets: nothing is spawned on the server, so
 * other players never see them and two staff members can watch different replays side by side.
 *
 * <p>Entity data uses the slots every version since 1.14 shares (flags, name, gravity, pose). The slots for a
 * player's skin layers and a mob's baby flag move between versions; they are looked up from the server itself
 * and left out where that fails, so a version Argos does not know yet shows plain skins instead of kicking the
 * viewer.
 */
final class ReplayView {

    private static final int FLAGS = 0;
    private static final int CUSTOM_NAME = 2;
    private static final int NAME_VISIBLE = 3;
    private static final int NO_GRAVITY = 5;
    private static final int POSE = 6;
    private static final int SKIN_LAYERS = dataSlot("DATA_PLAYER_MODE_CUSTOMISATION",
            "net.minecraft.world.entity.Avatar", "net.minecraft.world.entity.player.Player");
    private static final int AGEABLE_BABY = dataSlot("DATA_BABY_ID", "net.minecraft.world.entity.AgeableMob");
    private static final int ITEM = dataSlot("DATA_ITEM", "net.minecraft.world.entity.item.ItemEntity");
    private static final int ZOMBIE_BABY = dataSlot("DATA_BABY_ID", "net.minecraft.world.entity.monster.zombie.Zombie",
            "net.minecraft.world.entity.monster.Zombie");

    /** Vanilla's swing takes six ticks. */
    private static final int SWING_TICKS = 6;
    private static final Set<String> BROKEN = ConcurrentHashMap.newKeySet();

    private final Player viewer;
    private final Logger logger;

    ReplayView(Player viewer, Logger logger) {
        this.viewer = viewer;
        this.logger = logger;
    }

    static int newEntityId() {
        return SpigotReflectionUtil.generateEntityId();
    }

    /** @param glowing outlined through walls, for the recorded player */
    void spawnPlayer(int entityId, UUID profileId, ReplayData.Track track, double[] pose, int state, boolean glowing) {
        List<TextureProperty> textures = new ArrayList<>();
        if (track.skin != null) {
            textures.add(new TextureProperty("textures", track.skin[0], track.skin[1]));
        }
        UserProfile profile = new UserProfile(profileId, track.name, textures);
        WrapperPlayServerPlayerInfoUpdate.PlayerInfo info = new WrapperPlayServerPlayerInfoUpdate.PlayerInfo(profile,
                false, 0, GameMode.SURVIVAL, null, null);
        send(new WrapperPlayServerPlayerInfoUpdate(EnumSet.of(WrapperPlayServerPlayerInfoUpdate.Action.ADD_PLAYER,
                WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_LISTED), info));
        send(new WrapperPlayServerSpawnEntity(entityId, Optional.of(profileId), EntityTypes.PLAYER,
                new Vector3d(pose[0], pose[1], pose[2]), (float) pose[4], (float) pose[3], (float) pose[3], 0,
                Optional.empty()));
        state(entityId, state, glowing);
        if (SKIN_LAYERS >= 0) {
            optional("skin layers", () -> send(new WrapperPlayServerEntityMetadata(entityId,
                    List.of(new EntityData<>(SKIN_LAYERS, EntityDataTypes.BYTE, (byte) 0x7F)))));
        }
    }

    /** @return false when this server does not know the entity type */
    boolean spawnEntity(int entityId, ReplayData.Track track, double[] pose) {
        EntityType type = EntityTypes.getByName(track.type);
        if (type == null) {
            return false;
        }
        int extra = 0;
        if (track.block != null) {
            try {
                extra = WrappedBlockState.getByString(track.block).getGlobalId();
            } catch (RuntimeException e) {
                extra = 0;
            }
        }
        send(new WrapperPlayServerSpawnEntity(entityId, Optional.of(UUID.randomUUID()), type,
                new Vector3d(pose[0], pose[1], pose[2]), (float) pose[4], (float) pose[3], (float) pose[3], extra,
                Optional.empty()));
        List<EntityData<?>> data = new ArrayList<>();
        data.add(new EntityData<>(NO_GRAVITY, EntityDataTypes.BOOLEAN, true));
        if (track.name != null) {
            data.add(new EntityData<>(CUSTOM_NAME, EntityDataTypes.OPTIONAL_ADV_COMPONENT,
                    Optional.of(Component.text(track.name))));
            data.add(new EntityData<>(NAME_VISIBLE, EntityDataTypes.BOOLEAN, true));
        }
        if (track.item != null && ITEM >= 0) {
            ItemStack shown = item(track.item);
            if (!shown.isEmpty()) {
                shown.setAmount(track.amount);
                data.add(new EntityData<>(ITEM, EntityDataTypes.ITEMSTACK, shown));
            }
        }
        if (track.baby) {
            int slot = babySlot(track.type);
            if (slot >= 0) {
                data.add(new EntityData<>(slot, EntityDataTypes.BOOLEAN, true));
            }
        }
        optional("entity names and baby mobs", () -> send(new WrapperPlayServerEntityMetadata(entityId, data)));
        return true;
    }

    void move(int entityId, double[] pose, boolean onGround, boolean living) {
        send(new WrapperPlayServerEntityTeleport(entityId, new Vector3d(pose[0], pose[1], pose[2]), (float) pose[3],
                (float) pose[4], onGround));
        if (living) {
            send(new WrapperPlayServerEntityHeadLook(entityId, (float) pose[3]));
        }
    }

    void state(int entityId, int state, boolean glowing) {
        optional("poses", () -> send(new WrapperPlayServerEntityMetadata(entityId, playerState(state, glowing))));
    }

    void gear(int entityId, String[] items) {
        EquipmentSlot[] slots = {EquipmentSlot.MAIN_HAND, EquipmentSlot.OFF_HAND, EquipmentSlot.HELMET,
                EquipmentSlot.CHEST_PLATE, EquipmentSlot.LEGGINGS, EquipmentSlot.BOOTS};
        List<Equipment> equipment = new ArrayList<>();
        for (int i = 0; i < slots.length; i++) {
            equipment.add(new Equipment(slots[i], item(items == null || i >= items.length ? null : items[i])));
        }
        optional("held items and armour", () -> send(new WrapperPlayServerEntityEquipment(entityId, equipment)));
    }

    /** The item flies to whoever picked it up, as in the game. */
    void collect(int itemId, int collectorId, int amount) {
        optional("item pickups", () -> send(new WrapperPlayServerCollectItem(itemId, collectorId, amount)));
    }

    void swing(int entityId) {
        optional("swings", () -> {
            if (PacketEvents.getAPI().getServerManager().getVersion().isNewerThanOrEquals(ServerVersion.V_26_3)) {
                // Since 26.3 a swing is a packet of its own, with the item's kind of swing.
                send(new WrapperPlayServerSwingAnimation(entityId, InteractionHand.MAIN_HAND,
                        new ItemSwingAnimation(ItemSwingAnimation.Type.WHACK, SWING_TICKS)));
            } else {
                send(new WrapperPlayServerEntityAnimation(entityId,
                        WrapperPlayServerEntityAnimation.EntityAnimationType.SWING_MAIN_ARM));
            }
        });
    }

    void flinch(int entityId, float yaw) {
        optional("flinches", () -> send(new WrapperPlayServerHurtAnimation(entityId, yaw)));
    }

    /**
     * Something a replay can do without: if this server's version refuses it, it is left out from then on, with one
     * line in the log, instead of ending the replay.
     */
    void optional(String what, Runnable action) {
        if (BROKEN.contains(what)) {
            return;
        }
        try {
            action.run();
        } catch (RuntimeException | LinkageError e) {
            if (BROKEN.add(what)) {
                logger.warning("Replays show no " + what + " on this server: " + e);
            }
        }
    }

    void remove(int entityId, UUID profileId) {
        send(new WrapperPlayServerDestroyEntities(entityId));
        if (profileId != null) {
            send(new WrapperPlayServerPlayerInfoRemove(profileId));
        }
    }

    /** Sees through the entity's eyes; the viewer's own id gives the view back. */
    void camera(int entityId) {
        send(new WrapperPlayServerCamera(entityId));
    }

    private static List<EntityData<?>> playerState(int state, boolean glowing) {
        byte flags = 0;
        if ((state & 4) != 0) {
            flags |= 0x02;
        }
        if ((state & 2) != 0) {
            flags |= 0x08;
        }
        if ((state & 64) != 0) {
            flags |= 0x10;
        }
        if (glowing) {
            flags |= 0x40;
        }
        if ((state & 16) != 0) {
            flags |= (byte) 0x80;
        }
        EntityPose pose = (state & 16) != 0 ? EntityPose.FALL_FLYING
                : (state & 64) != 0 ? EntityPose.SWIMMING
                : (state & 4) != 0 ? EntityPose.CROUCHING
                : EntityPose.STANDING;
        return List.of(new EntityData<>(FLAGS, EntityDataTypes.BYTE, flags),
                new EntityData<>(POSE, EntityDataTypes.ENTITY_POSE, pose));
    }

    private static ItemStack item(String key) {
        Material material = key == null ? null : Material.matchMaterial(key);
        if (material == null || material.isAir() || !material.isItem()) {
            return ItemStack.EMPTY;
        }
        return SpigotConversionUtil.fromBukkitItemStack(new org.bukkit.inventory.ItemStack(material));
    }

    private static int babySlot(String type) {
        String path = type.substring(type.indexOf(':') + 1);
        if (path.equals("zombie") || path.equals("husk") || path.equals("drowned") || path.equals("zombie_villager")) {
            return ZOMBIE_BABY;
        }
        return path.contains("piglin") || path.equals("zoglin") ? -1 : AGEABLE_BABY;
    }

    private void send(PacketWrapper<?> packet) {
        PacketEvents.getAPI().getPlayerManager().sendPacket(viewer, packet);
    }

    /** The id of an entity data slot as the server's own code has it, or -1. */
    private static int dataSlot(String field, String... classes) {
        for (String name : classes) {
            try {
                Field accessor = Class.forName(name).getDeclaredField(field);
                accessor.setAccessible(true);
                Object value = accessor.get(null);
                Method id = value.getClass().getMethod("id");
                return (int) id.invoke(value);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                // Not this class in this version.
            }
        }
        return -1;
    }

    /** Whether the entity turns its head, which only living ones do; unknown types count as living. */
    static boolean isLiving(String type) {
        try {
            org.bukkit.entity.EntityType bukkit = org.bukkit.entity.EntityType.fromName(
                    type.substring(type.indexOf(':') + 1));
            return bukkit == null || bukkit.getEntityClass() == null
                    || org.bukkit.entity.LivingEntity.class.isAssignableFrom(bukkit.getEntityClass());
        } catch (RuntimeException | LinkageError e) {
            return true;
        }
    }
}
