package dev.argos.agent.anticheat;

/**
 * Packets the game never sends in this form or order. A vanilla client cannot trip these; each flag is a modified
 * client or a bug in a mod. Confined to the player's packet thread.
 */
final class PacketChecks {

    private static final float MAX_PITCH = 90.0f;
    private static final int HOTBAR_SLOTS = 9;

    private final Flagger flagger;
    private final CheckConfig config;
    /** The slot the client last told us; -1 until it said one. */
    private int slot = -1;
    /** The sprint state the client last told us; {@code null} until it said one. */
    private Boolean sprinting;

    PacketChecks(Flagger flagger, CheckConfig config) {
        this.flagger = flagger;
        this.config = config;
    }

    void rotation(float pitch) {
        if (config.active(Check.BAD_PITCH) && (Math.abs(pitch) > MAX_PITCH || !Float.isFinite(pitch))) {
            flagger.flag(Check.BAD_PITCH, 1, () -> "pitch " + pitch);
        }
    }

    void attack(int targetEntityId, int ownEntityId) {
        if (config.active(Check.SELF_HIT) && targetEntityId == ownEntityId) {
            flagger.flag(Check.SELF_HIT, 1, () -> "entity " + targetEntityId);
        }
    }

    /** The client selected a hotbar slot; it only says so when the slot changes. */
    void heldSlot(int newSlot) {
        if (config.active(Check.SAME_SLOT)) {
            if (newSlot < 0 || newSlot >= HOTBAR_SLOTS) {
                flagger.flag(Check.SAME_SLOT, 1, () -> "slot " + newSlot + " does not exist");
            } else if (newSlot == slot) {
                flagger.flag(Check.SAME_SLOT, 1, () -> "slot " + newSlot + " again");
            }
        }
        slot = newSlot;
    }

    /** The client started or stopped sprinting; it only says so when that changes. */
    void sprint(boolean start) {
        if (config.active(Check.DOUBLE_SPRINT) && sprinting != null && sprinting == start) {
            flagger.flag(Check.DOUBLE_SPRINT, 1, () -> (start ? "started" : "stopped") + " twice");
        }
        sprinting = start;
    }

    /** After a respawn or a world change the client has a new player and forgets its sprint state. */
    void respawned() {
        sprinting = null;
    }
}
