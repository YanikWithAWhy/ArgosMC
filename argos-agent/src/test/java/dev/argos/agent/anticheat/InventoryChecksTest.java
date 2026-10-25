package dev.argos.agent.anticheat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class InventoryChecksTest {

    private final Recorder flags = new Recorder();
    private final Transactions transactions = new Transactions();
    private final InventoryChecks inventory = new InventoryChecks(flags, CheckConfig.defaults(), transactions);

    /** The server sends a ping and the client answers it. */
    private void roundTrip() {
        int id = transactions.next(0, 0);
        transactions.encoded(id);
        transactions.answered(id, 0);
    }

    @Test
    void aClickThatCrossedTheCloseIsFine() {
        inventory.serverOpened(3);
        roundTrip();
        inventory.serverClosed(3);
        // The click left the client before the close arrived there.
        inventory.click(3, false);

        assertTrue(flags.checks.isEmpty());
    }

    @Test
    void aClickAfterTheClientSawTheCloseIsFlagged() {
        inventory.serverOpened(3);
        roundTrip();
        inventory.serverClosed(3);
        roundTrip();
        inventory.click(3, false);

        assertEquals(1, flags.count(Check.CLOSED_INVENTORY));
    }

    @Test
    void turningTheHeadWhileClickingInTheOwnInventoryIsFlagged() {
        inventory.click(0, false);
        inventory.movement(true);

        assertEquals(1, flags.count(Check.CLOSED_INVENTORY));
    }

    @Test
    void closingTheInventoryBeforeTurningIsFine() {
        inventory.click(0, false);
        inventory.clientClosed(0);
        inventory.movement(true);
        inventory.click(0, false);
        inventory.movement(false);

        assertTrue(flags.checks.isEmpty());
    }

    @Test
    void attackingWithAContainerOnScreenIsFlagged() {
        inventory.serverOpened(5);
        inventory.attack();
        assertTrue(flags.checks.isEmpty(), "the client may not have it open yet");

        roundTrip();
        inventory.attack();
        inventory.clientClosed(5);
        inventory.attack();

        assertEquals(1, flags.count(Check.INVENTORY_ATTACK));
    }

    @Test
    void emptyingAChestRightAfterItAppearsIsFlagged() {
        inventory.serverOpened(7);
        roundTrip();
        inventory.tickEnd();
        inventory.click(7, true);
        inventory.click(7, true);
        inventory.click(7, true);

        assertEquals(1, flags.count(Check.CHEST_STEALER));
    }

    @Test
    void takingItemsAfterLookingIsFine() {
        inventory.serverOpened(7);
        roundTrip();
        for (int i = 0; i < 5; i++) {
            inventory.tickEnd();
        }
        for (int i = 0; i < 10; i++) {
            inventory.click(7, true);
            inventory.tickEnd();
        }

        assertTrue(flags.checks.isEmpty());
    }

    @Test
    void twoShiftClicksInOneTickAreAutoArmor() {
        inventory.click(0, true);
        inventory.tickEnd();
        inventory.click(0, true);
        inventory.click(0, true);

        assertEquals(1, flags.count(Check.AUTO_ARMOR));
    }
}
