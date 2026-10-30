package dev.argos.agent.anticheat;

import java.util.Locale;

/**
 * The own checks of Argos. The name is what the Core and the Console show; the key names the check in
 * {@code checks.yml}.
 */
public enum Check {

    BAD_PITCH("BadPitch", Category.PACKETS, 2, "Looks further up or down than the game allows"),
    SELF_HIT("SelfHit", Category.PACKETS, 2, "Attacks itself"),
    SAME_SLOT("SameSlot", Category.PACKETS, 2, "Selects the hotbar slot it already holds, or one that does not exist"),
    DOUBLE_SPRINT("DoubleSprint", Category.PACKETS, 2, "Starts or stops sprinting twice in a row"),

    CLOSED_INVENTORY("ClosedInventory", Category.INVENTORY, 2,
            "Clicks in an inventory that is closed, or looks around while clicking in its own inventory"),
    INVENTORY_ATTACK("InventoryAttack", Category.INVENTORY, 2, "Attacks while a container is open"),
    CHEST_STEALER("ChestStealer", Category.INVENTORY, 2, "Empties a container faster than anyone can react"),
    AUTO_ARMOR("AutoArmor", Category.INVENTORY, 2, "Moves several items within a single tick"),

    TIMER("Timer", Category.TIMER, 4, "Runs the game faster than 20 ticks per second"),
    BLINK("Blink", Category.TIMER, 4, "Holds its movement back while it keeps answering the server"),

    FAST_PLACE("FastPlace", Category.BUILDING, 4, "Places blocks faster than anyone can click"),
    FAST_BREAK("FastBreak", Category.BUILDING, 4, "Breaks blocks faster than its tool allows"),
    NUKER("Nuker", Category.BUILDING, 4, "Breaks several blocks at once, or out of reach"),
    SCAFFOLD_AIM("ScaffoldAim", Category.BUILDING, 4, "Places blocks against a spot it does not look at"),
    HIDDEN_FACE("HiddenFace", Category.BUILDING, 4, "Places blocks against a side of a block it cannot see"),

    X_RAY("XRay", Category.XRAY, 0.05, "Finds hidden ores far more often than by chance"),

    REACH("Reach", Category.COMBAT, 2, "Hits from further away than the game allows"),
    CRITICALS("Criticals", Category.COMBAT, 2, "Fakes critical hits with tiny hops that never really leave the ground"),
    HITBOX("Hitbox", Category.COMBAT, 2, "Hits a player it does not look at"),
    AUTO_CLICKER_CPS("AutoClickerCps", Category.COMBAT, 2, "Clicks more often per second than a person can"),
    AUTO_CLICKER_PATTERN("AutoClickerPattern", Category.COMBAT, 2, "Clicks in a rhythm too even for a person"),

    MULTI_AURA("MultiAura", Category.KILL_AURA, 2, "Attacks several targets within one tick"),
    NO_SWING("NoSwing", Category.KILL_AURA, 2, "Attacks without swinging its arm"),
    AIM_SNAP("AimSnap", Category.KILL_AURA, 2, "Turns its head onto a target within a single tick as it attacks"),

    FLY("Fly", Category.MOVEMENT, 4, "Stays in the air without falling"),
    SPEED("Speed", Category.MOVEMENT, 4, "Moves faster than sprint-jumping allows"),
    NO_FALL("NoFall", Category.MOVEMENT, 4, "Tells the server it stands on the ground while it falls"),
    JESUS("Jesus", Category.MOVEMENT, 4, "Walks on water or lava"),
    STEP("Step", Category.MOVEMENT, 4, "Steps up higher than the game allows, without jumping"),
    NO_SLOW("NoSlow", Category.MOVEMENT, 4, "Moves at full speed while eating, drinking, blocking or drawing a bow"),
    VELOCITY("Velocity", Category.MOVEMENT, 2, "Takes far less knockback than the game gives");

    private final String displayName;
    private final Category category;
    private final double defaultDecay;
    private final String description;

    Check(String displayName, Category category, double defaultDecay, String description) {
        this.displayName = displayName;
        this.category = category;
        this.defaultDecay = defaultDecay;
        this.description = description;
    }

    /** As the Core and the Console show it, e.g. {@code Reach}. */
    public String displayName() {
        return displayName;
    }

    public Category category() {
        return category;
    }

    /** Violation level lost per minute unless the config says otherwise. */
    public double defaultDecay() {
        return defaultDecay;
    }

    public String description() {
        return description;
    }

    /** The key in {@code checks.yml}, e.g. {@code auto-clicker-cps}. */
    public String key() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /** Groups of checks; each can be switched off while another anticheat that covers it is installed. */
    public enum Category {
        PACKETS, INVENTORY, TIMER, BUILDING, XRAY, COMBAT, KILL_AURA, MOVEMENT;

        /** The anticheats that cover this category, when {@code checks.yml} does not say. */
        public java.util.List<String> defaultOffWith() {
            return switch (this) {
                case PACKETS, TIMER, MOVEMENT -> java.util.List.of("GrimAC", "Vulcan");
                default -> java.util.List.of();
            };
        }

        public String key() {
            return name().toLowerCase(Locale.ROOT).replace('_', '-');
        }
    }
}
