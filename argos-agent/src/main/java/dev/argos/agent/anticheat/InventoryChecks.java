package dev.argos.agent.anticheat;

/**
 * Inventory clicks a person with the screen in front of them cannot make. Confined to the player's packet thread.
 *
 * <ul>
 *   <li>ClosedInventory: a click in a container the client has seen closed, or a click in the own inventory in the
 *       same tick as the player turns their head. While an inventory screen is open the mouse moves the cursor, not
 *       the head; the client tells the server when it closes the screen.</li>
 *   <li>InventoryAttack: an attack while the client has a container open.</li>
 *   <li>ChestStealer: several items taken out within two ticks of the container appearing on the client.</li>
 *   <li>AutoArmor: several items shift-clicked within one tick of the own inventory.</li>
 * </ul>
 */
final class InventoryChecks {

    static final int PLAYER_INVENTORY = 0;
    static final int STEAL_TICKS = 2;
    static final int STEAL_CLICKS = 3;
    static final int QUICK_MOVES_PER_TICK = 2;

    private final Flagger flagger;
    private final CheckConfig config;
    private final Transactions transactions;

    /** The container the server opened last, 0 when none is open. */
    private int openWindow;
    /** The ping after which the client has the open container on screen. */
    private long openSequence;
    /** The container the server closed last, and the ping after which the client knows. */
    private int closedWindow = -1;
    private long closedSequence;
    /** Client ticks since the client saw the container, -1 until it did. */
    private int ticksSinceOpenSeen = -1;
    private int quickMovesSinceOpen;
    private boolean stealFlagged;

    private boolean clickedOwnInventory;
    private int quickMovesThisTick;

    InventoryChecks(Flagger flagger, CheckConfig config, Transactions transactions) {
        this.flagger = flagger;
        this.config = config;
        this.transactions = transactions;
    }

    /** The server opens a container; called in the order the client receives it. */
    void serverOpened(int windowId) {
        openWindow = windowId;
        openSequence = transactions.nextEncoded();
        ticksSinceOpenSeen = -1;
        quickMovesSinceOpen = 0;
        stealFlagged = false;
    }

    /** The server closes a container; called in the order the client receives it. */
    void serverClosed(int windowId) {
        closedWindow = openWindow != 0 ? openWindow : windowId;
        closedSequence = transactions.nextEncoded();
        openWindow = 0;
    }

    void clientClosed(int windowId) {
        if (windowId != PLAYER_INVENTORY && windowId == openWindow) {
            closedWindow = openWindow;
            // The client closed it itself, so it knows at once.
            closedSequence = 0;
            openWindow = 0;
        }
        clickedOwnInventory = false;
    }

    /** @param quickMove a shift-click */
    void click(int windowId, boolean quickMove) {
        if (windowId == PLAYER_INVENTORY) {
            clickedOwnInventory = true;
            if (quickMove && ++quickMovesThisTick == QUICK_MOVES_PER_TICK && config.active(Check.AUTO_ARMOR)) {
                flagger.flag(Check.AUTO_ARMOR, 1, () -> QUICK_MOVES_PER_TICK + " shift-clicks in one tick");
            }
            return;
        }
        if (windowId == closedWindow && windowId != openWindow && transactions.answeredSince(closedSequence)) {
            if (config.active(Check.CLOSED_INVENTORY)) {
                flagger.flag(Check.CLOSED_INVENTORY, 1, () -> "click in container " + windowId + " after it closed");
            }
            return;
        }
        if (windowId == openWindow && quickMove && ticksSinceOpenSeen >= 0 && ticksSinceOpenSeen <= STEAL_TICKS) {
            quickMovesSinceOpen++;
            if (quickMovesSinceOpen >= STEAL_CLICKS && !stealFlagged) {
                stealFlagged = true;
                int ticks = ticksSinceOpenSeen;
                if (config.active(Check.CHEST_STEALER)) {
                    flagger.flag(Check.CHEST_STEALER, 1, () -> quickMovesSinceOpen + " items taken " + ticks * 50
                            + " ms after the container appeared");
                }
            }
        }
    }

    void attack() {
        if (openWindow != 0 && transactions.answeredSince(openSequence) && config.active(Check.INVENTORY_ATTACK)) {
            int window = openWindow;
            flagger.flag(Check.INVENTORY_ATTACK, 1, () -> "attack with container " + window + " open");
        }
    }

    /**
     * The client sent its movement for the tick.
     *
     * @param turned whether the head turned, not counting turns the server forced with a teleport
     */
    void movement(boolean turned) {
        if (turned && clickedOwnInventory && config.active(Check.CLOSED_INVENTORY)) {
            flagger.flag(Check.CLOSED_INVENTORY, 1, () -> "turned while clicking in the own inventory");
        }
        clickedOwnInventory = false;
    }

    void tickEnd() {
        quickMovesThisTick = 0;
        clickedOwnInventory = false;
        if (openWindow != 0) {
            if (ticksSinceOpenSeen >= 0) {
                ticksSinceOpenSeen++;
            } else if (transactions.answeredSince(openSequence)) {
                ticksSinceOpenSeen = 0;
            }
        }
    }
}
