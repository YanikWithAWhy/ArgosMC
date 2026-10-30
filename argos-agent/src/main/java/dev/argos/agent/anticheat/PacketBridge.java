package dev.argos.agent.anticheat;

import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.world.BlockFace;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientClickWindow;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientCloseWindow;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientEntityAction;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientHeldItemChange;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerBlockPlacement;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerDigging;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPong;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerCloseWindow;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityVelocity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenHorseWindow;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenWindow;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPing;
import java.util.Map;
import java.util.UUID;

/**
 * Turns packets into calls to the checks of their player. PacketEvents calls it on the player's packet thread, for
 * packets in both directions, in the order they pass the connection.
 */
final class PacketBridge implements PacketListener {

    /** Movement packets after a teleport whose head turn came from the server. */
    private static final int FORCED_TURN_PACKETS = 3;
    private static final long RESPAWN_GRACE_MILLIS = 5_000;
    private static final long TELEPORT_GRACE_MILLIS = 1_000;
    /** Knockback and explosions push a player around for a while. */
    private static final long VELOCITY_GRACE_MILLIS = 2_500;

    private final Map<UUID, CheckPlayer> players;

    PacketBridge(Map<UUID, CheckPlayer> players) {
        this.players = players;
    }

    private CheckPlayer player(UUID id) {
        return id == null ? null : players.get(id);
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        CheckPlayer player = player(event.getUser().getUUID());
        if (player == null) {
            return;
        }
        long now = System.currentTimeMillis();
        PacketTypeCommon type = event.getPacketType();
        if (WrapperPlayClientPlayerFlying.isFlying(type)) {
            movement(player, new WrapperPlayClientPlayerFlying(event), event.getClientVersion(), now);
        } else if (type == PacketType.Play.Client.CLIENT_TICK_END) {
            player.tickEnds = true;
            player.tickEnd(now);
        } else if (type == PacketType.Play.Client.PONG) {
            int id = new WrapperPlayClientPong(event).getId();
            if (Transactions.isOurs(id)) {
                event.setCancelled(true);
                player.transactions.answered(id, now);
                player.timer.answered(now);
            }
        } else if (type == PacketType.Play.Client.INTERACT_ENTITY) {
            interact(player, new WrapperPlayClientInteractEntity(event));
        } else if (type == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT) {
            placement(player, new WrapperPlayClientPlayerBlockPlacement(event));
        } else if (type == PacketType.Play.Client.USE_ITEM) {
            player.clicks.used();
        } else if (type == PacketType.Play.Client.PLAYER_DIGGING) {
            switch (new WrapperPlayClientPlayerDigging(event).getAction()) {
                case START_DIGGING -> player.clicks.digging(true);
                case CANCELLED_DIGGING, FINISHED_DIGGING -> player.clicks.digging(false);
                default -> {
                }
            }
        } else if (type == PacketType.Play.Client.ANIMATION) {
            player.aura.swing();
            if (!player.exempt) {
                player.clicks.swing();
            }
        } else if (type == PacketType.Play.Client.ENTITY_ACTION) {
            switch (new WrapperPlayClientEntityAction(event).getAction()) {
                case START_SPRINTING -> player.packets.sprint(true);
                case STOP_SPRINTING -> player.packets.sprint(false);
                default -> {
                }
            }
        } else if (type == PacketType.Play.Client.HELD_ITEM_CHANGE) {
            player.packets.heldSlot(new WrapperPlayClientHeldItemChange(event).getSlot());
        } else if (type == PacketType.Play.Client.CLICK_WINDOW) {
            WrapperPlayClientClickWindow click = new WrapperPlayClientClickWindow(event);
            player.inventory.click(click.getWindowId(),
                    click.getWindowClickType() == WrapperPlayClientClickWindow.WindowClickType.QUICK_MOVE);
        } else if (type == PacketType.Play.Client.CLOSE_WINDOW) {
            player.inventory.clientClosed(new WrapperPlayClientCloseWindow(event).getWindowId());
        } else if (type == PacketType.Play.Client.TELEPORT_CONFIRM) {
            player.forcedTurns = FORCED_TURN_PACKETS;
        }
    }

    private static void movement(CheckPlayer player, WrapperPlayClientPlayerFlying flying, ClientVersion version,
            long now) {
        if (flying.hasPositionChanged() && !player.inVehicle) {
            player.x = flying.getLocation().getX();
            player.y = flying.getLocation().getY();
            player.z = flying.getLocation().getZ();
            player.hasPosition = true;
            MovementChecks.State state = player.exempt ? MovementChecks.State.UNKNOWN : player.moveState;
            player.movement.moved(player.x, player.y, player.z, flying.isOnGround(), state, now);
            player.velocity.moved(player.x, player.z, state, now);
        }
        boolean turned = false;
        if (flying.hasRotationChanged()) {
            float yaw = flying.getLocation().getYaw();
            float pitch = flying.getLocation().getPitch();
            player.packets.rotation(pitch);
            turned = yaw != player.yaw || pitch != player.pitch;
            player.yaw = yaw;
            player.pitch = pitch;
        }
        if (player.forcedTurns > 0) {
            player.forcedTurns--;
            turned = false;
        }
        player.inventory.movement(turned);
        if (!player.tickEnds && version != null && version.isOlderThan(ClientVersion.V_1_21_2)) {
            // Clients before 1.21.2 send no packet at the end of a tick; their movement packet comes closest.
            player.tickEnd(now);
        }
    }

    private static void interact(CheckPlayer player, WrapperPlayClientInteractEntity interact) {
        if (interact.getAction() != WrapperPlayClientInteractEntity.InteractAction.ATTACK) {
            player.clicks.used();
            return;
        }
        player.packets.attack(interact.getEntityId(), player.entityId);
        player.inventory.attack();
        player.aura.attack(interact.getEntityId());
        if (!player.exempt && !player.inVehicle && player.hasPosition) {
            player.movement.attacked(player.moveState);
        }
        if (!player.exempt && !player.inVehicle && player.hasPosition) {
            player.combat.attack(interact.getEntityId(), player.x, player.y, player.z, player.entityRange);
        }
    }

    private static void placement(CheckPlayer player, WrapperPlayClientPlayerBlockPlacement placement) {
        player.clicks.used();
        BlockFace face = placement.getFace();
        if (face == null || face == BlockFace.OTHER || player.exempt || player.inVehicle || !player.hasPosition
                || placement.getCursorPosition() == null) {
            return;
        }
        player.place.placed(new PlaceChecks.Placement(placement.getBlockPosition().getX(),
                placement.getBlockPosition().getY(), placement.getBlockPosition().getZ(), face.getModX(),
                face.getModY(), face.getModZ(), placement.getCursorPosition().getX(),
                placement.getCursorPosition().getY(), placement.getCursorPosition().getZ(), player.x, player.y,
                player.z));
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        CheckPlayer player = player(event.getUser().getUUID());
        if (player == null) {
            return;
        }
        long now = System.currentTimeMillis();
        PacketTypeCommon type = event.getPacketType();
        if (type == PacketType.Play.Server.PING) {
            player.transactions.encoded(new WrapperPlayServerPing(event).getId());
        } else if (type == PacketType.Play.Server.OPEN_WINDOW) {
            player.inventory.serverOpened(new WrapperPlayServerOpenWindow(event).getContainerId());
        } else if (type == PacketType.Play.Server.OPEN_HORSE_WINDOW) {
            player.inventory.serverOpened(new WrapperPlayServerOpenHorseWindow(event).getWindowId());
        } else if (type == PacketType.Play.Server.CLOSE_WINDOW) {
            player.inventory.serverClosed(new WrapperPlayServerCloseWindow(event).getWindowId());
        } else if (type == PacketType.Play.Server.PLAYER_POSITION_AND_LOOK) {
            player.timer.grace(now, TELEPORT_GRACE_MILLIS);
            player.movement.grace(now, TELEPORT_GRACE_MILLIS);
        } else if (type == PacketType.Play.Server.ENTITY_VELOCITY) {
            WrapperPlayServerEntityVelocity velocity = new WrapperPlayServerEntityVelocity(event);
            if (velocity.getEntityId() == player.entityId) {
                player.movement.grace(now, VELOCITY_GRACE_MILLIS);
                if (player.hasPosition && !player.exempt && !player.inVehicle) {
                    player.velocity.pushed(velocity.getVelocity().getX(), velocity.getVelocity().getZ(), player.x,
                            player.z, player.transactions.ping(), now);
                }
            }
        } else if (type == PacketType.Play.Server.EXPLOSION) {
            player.movement.grace(now, VELOCITY_GRACE_MILLIS);
        } else if (type == PacketType.Play.Server.PLAYER_ROTATION) {
            // Turns the head without a teleport, so no confirmation comes back.
            player.forcedTurns = FORCED_TURN_PACKETS;
        } else if (type == PacketType.Play.Server.RESPAWN || type == PacketType.Play.Server.JOIN_GAME) {
            player.packets.respawned();
            player.timer.grace(now, RESPAWN_GRACE_MILLIS);
            player.movement.grace(now, RESPAWN_GRACE_MILLIS);
        }
    }
}
