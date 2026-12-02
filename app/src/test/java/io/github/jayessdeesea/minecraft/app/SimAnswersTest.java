package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.app.SimAnswers.Kind;
import io.github.jayessdeesea.minecraft.app.SimServerAcksTest.OneSoldier;
import io.github.jayessdeesea.minecraft.protocol.BlockFace;
import io.github.jayessdeesea.minecraft.protocol.ContainerUpdate;
import org.junit.jupiter.api.Test;

import java.util.List;

import static io.github.jayessdeesea.minecraft.app.SquadSimulationTest.GROUND;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * How a scenario has the simulated server answer each kind of act: at once (the default), late by some server ticks -
 * the act handled then, its update and its ack together - or never, from then on.
 */
class SimAnswersTest {

    private static final String PLACED = "2," + (GROUND + 1) + ",0=" + SimServer.COBBLESTONE;

    @Test
    void atOnceByDefault() {
        OneSoldier alice = new OneSoldier();

        int seq = alice.session().useBlockFace(2, GROUND, 0, BlockFace.UP);

        assertEquals(List.of(PLACED + " acked 0"), alice.updates);
        assertEquals(seq, alice.session().acknowledged());
        assertEquals(SimServer.COBBLESTONE, alice.server.block(2, GROUND + 1, 0));
    }

    /** Late by 3: nothing on the first two ticks - not the block, its update or its ack - and all of it on the third. */
    @Test
    void lateByNServerTicks() {
        OneSoldier alice = new OneSoldier();
        alice.server.answers.set(Kind.BLOCK, new SimAnswers.Late(3));

        int seq = alice.session().useBlockFace(2, GROUND, 0, BlockFace.UP);
        for (int tick = 1; tick < 3; tick++) {
            alice.tick();
            assertEquals(List.of(), alice.updates, "tick " + tick);
            assertEquals(0, alice.session().acknowledged(), "tick " + tick);
            assertEquals(SimServer.AIR, alice.server.block(2, GROUND + 1, 0), "tick " + tick);
        }
        alice.tick();

        assertEquals(List.of(PLACED + " acked 0"), alice.updates);
        assertEquals(seq, alice.session().acknowledged());
    }

    /**
     * Every click in the inventory's own window answered by exactly one full Contents of it, and counted as sent, as the
     * live session counts them: the count says which Contents answers which click.
     */
    @Test
    void eachInventoryClickIsAnsweredByOneContents() {
        OneSoldier alice = new OneSoldier();

        alice.session().swapWithHotbar(0, 0, 9, 1);
        alice.session().click(0, 0, 37, false);
        alice.session().click(0, 0, 37, false);
        alice.session().throwOne(0, 0, 36);
        alice.session().throwStack(0, 0, 36);

        assertEquals(5, alice.session().clicksSent());
        assertEquals(5, alice.inventory.stream().filter(u -> u instanceof io.github.jayessdeesea.minecraft.protocol.InventoryUpdate.Contents).count());
    }

    /**
     * A soldier with a chest open sends no click in its inventory's window - the server would drop it unanswered - and
     * once the chest is closed its click is answered by its one Contents.
     */
    @Test
    void aChestOpenGatesTheInventorysClicksTillItCloses() {
        OneSoldier alice = new OneSoldier();
        alice.server.stockedChest(4, GROUND + 1, 0, SimServer.ITEM_DIRT, 1);
        alice.session().useBlock(4, GROUND + 1, 0);
        int window = alice.containers.stream().filter(u -> u instanceof ContainerUpdate.Opened).map(u -> ((ContainerUpdate.Opened) u).containerId())
                .findFirst().orElseThrow();
        alice.inventory.clear();

        assertFalse(alice.session().inventoryClickable());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> alice.session().swapWithHotbar(0, 0, 9, 1));
        assertEquals(0, alice.session().clicksSent());
        alice.session().closeContainer(window);
        assertTrue(alice.session().inventoryClickable());
        alice.session().swapWithHotbar(0, 0, 9, 1);

        assertEquals(1, alice.session().clicksSent());
        assertEquals(1, alice.inventory.stream().filter(u -> u instanceof io.github.jayessdeesea.minecraft.protocol.InventoryUpdate.Contents).count());
    }

    /** A soldier that dies with a chest open respawns on its own inventory: its clicks go, and are answered. */
    @Test
    void aRespawnWithAChestOpenLeavesTheInventoryClickable() {
        OneSoldier alice = new OneSoldier();
        alice.server.stockedChest(4, GROUND + 1, 0, SimServer.ITEM_DIRT, 1);
        alice.session().useBlock(4, GROUND + 1, 0);
        alice.session().respawn();
        alice.inventory.clear();

        assertTrue(alice.session().inventoryClickable());
        alice.session().swapWithHotbar(0, 0, 36, 1);
        assertEquals(1, alice.inventory.stream().filter(u -> u instanceof io.github.jayessdeesea.minecraft.protocol.InventoryUpdate.Contents).count());
    }

    /**
     * A click in the inventory's window the server takes with a window open there - its open sent first and late, the click
     * sent before its window was heard of - is dropped unanswered, as the server drops it: counted as sent, never answered.
     */
    @Test
    void anInventoryClickTheServerTakesWithAWindowOpenIsDropped() {
        OneSoldier alice = new OneSoldier();
        alice.server.stockedChest(4, GROUND + 1, 0, SimServer.ITEM_DIRT, 1);
        alice.server.answers.set(Kind.WINDOW, new SimAnswers.Late(2));

        alice.session().useBlock(4, GROUND + 1, 0);
        alice.session().swapWithHotbar(0, 0, 9, 1);
        for (int tick = 0; tick < 3; tick++) {
            alice.tick();
        }

        assertEquals(1, alice.session().clicksSent());
        assertEquals(0, alice.inventory.stream().filter(u -> u instanceof io.github.jayessdeesea.minecraft.protocol.InventoryUpdate.Contents).count());
        assertEquals(SimServer.ITEM_DIRT, alice.server.itemAt("Alice", 9), "not swapped");
    }

    /** A slot late by 2: the swap's inventory answer on the second tick, not before. */
    @Test
    void aSlotLate() {
        OneSoldier alice = new OneSoldier();
        alice.server.answers.set(Kind.SLOT, new SimAnswers.Late(2));

        alice.session().swapWithHotbar(0, 0, 9, 1);
        alice.tick();
        assertEquals(List.of(), alice.inventory);
        alice.tick();

        assertFalse(alice.inventory.isEmpty(), "answered on the second tick");
        assertEquals(SimServer.ITEM_DIRT, alice.server.itemAt("Alice", 37));
    }

    /**
     * Never: the server has stopped answering - the act and everything sent after it, of any kind, never handled or
     * acknowledged; an act sent before it is answered as ever.
     */
    @Test
    void neverHoldsEverythingSentAfterIt() {
        OneSoldier alice = new OneSoldier();
        alice.server.answers.set(Kind.BLOCK, SimAnswers.NEVER);
        alice.server.stockedChest(4, GROUND + 1, 0, SimServer.ITEM_DIRT, 1);
        alice.updates.clear();

        alice.session().swapWithHotbar(0, 0, 9, 1);
        assertFalse(alice.inventory.isEmpty(), "a slot sent before it answered at once");
        alice.inventory.clear();
        int held = alice.session().useBlockFace(2, GROUND, 0, BlockFace.UP);
        int window = alice.session().useBlock(4, GROUND + 1, 0); // a window's act, at once by itself
        alice.session().swapWithHotbar(0, 0, 9, 2);
        for (int tick = 0; tick < 20; tick++) {
            alice.tick();
        }

        assertEquals(List.of(), alice.updates);
        assertEquals(List.of(), alice.containers, "the chest never opened");
        assertEquals(List.of(), alice.inventory, "the swap never answered");
        assertTrue(alice.session().acknowledged() < held, "acked " + alice.session().acknowledged() + ", the held act " + held
                + ", the window's after it " + window);
    }

    /** Select a, place, select b in one tick, blocks late by 2: the placement is handled with the hand it was sent with. */
    @Test
    void aHeldPlacementReadsTheStateItWasSentInto() {
        OneSoldier alice = new OneSoldier();
        alice.server.answers.set(Kind.BLOCK, new SimAnswers.Late(2));

        alice.session().selectHotbarSlot(1); // the oak log
        alice.session().useBlockFace(2, GROUND, 0, BlockFace.UP);
        alice.session().selectHotbarSlot(0); // the cobblestone
        alice.tick();
        alice.tick();

        assertEquals(SimServer.OAK_LOG, alice.server.block(2, GROUND + 1, 0));
    }

    /** A chest's open late by 1, and its close sent after it: opened, then closed - not closed before it was open. */
    @Test
    void aLateOpenIsFollowedByTheCloseSentAfterIt() {
        OneSoldier alice = new OneSoldier();
        alice.server.stockedChest(4, GROUND + 1, 0, SimServer.ITEM_DIRT, 1);
        alice.server.answers.set(Kind.WINDOW, new SimAnswers.Late(1));

        alice.session().useBlock(4, GROUND + 1, 0);
        alice.session().closeContainer(1); // the first window opened
        alice.tick();

        assertEquals(List.of("Opened", "Closed"), alice.containers.stream()
                .filter(u -> u instanceof ContainerUpdate.Opened || u instanceof ContainerUpdate.Closed)
                .map(u -> u.getClass().getSimpleName()).toList());
    }

    /** Using a chest is a window's act: late by 1, it opens on the next tick. */
    @Test
    void aWindowLate() {
        OneSoldier alice = new OneSoldier();
        alice.server.stockedChest(4, GROUND + 1, 0, SimServer.ITEM_DIRT, 1);
        alice.server.answers.set(Kind.WINDOW, new SimAnswers.Late(1));

        int seq = alice.session().useBlock(4, GROUND + 1, 0);
        assertEquals(List.of(), alice.containers);
        alice.tick();

        assertInstanceOf(ContainerUpdate.Opened.class, alice.containers.getFirst());
        assertEquals(seq, alice.session().acknowledged());
    }
}
