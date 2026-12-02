package io.github.jayessdeesea.minecraft.bot.supply;

import io.github.jayessdeesea.minecraft.bot.FakeSession;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.protocol.BlockFace;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FootingTest {

    private final PlaySession session = FakeSession.proxy((proxy, method, args) -> null);

    @Test
    void aStepIsBuiltOfDirtBeforeCobblestone() {
        Inventory inventory = new Inventory();
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{item(ItemClass.COBBLESTONE), 64});
        inventory.setSlot(Inventory.MAIN_FIRST + 1, new int[]{item(ItemClass.DIRT), 8});

        assertEquals(Optional.of(ItemClass.DIRT), new Footing(session, inventory).placeStep(new BlockPos(0, 64, 0), BlockFace.DOWN),
                "scaffolding of dirt: the cobblestone is the floor's and the wall's");
    }

    @Test
    void aStepOnAWallLineOrInASlabIsCobblestone() {
        Inventory inventory = new Inventory();
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{item(ItemClass.COBBLESTONE), 64});
        inventory.setSlot(Inventory.MAIN_FIRST + 1, new int[]{item(ItemClass.DIRT), 8});

        assertEquals(Optional.of(ItemClass.COBBLESTONE), new Footing(session, inventory).placeStep(new BlockPos(0, 64, 0), BlockFace.DOWN, true),
                "the structure's own: a dirt step there is dirt in the wall");
    }

    /**
     * A block that needs swapping into the hotbar while a window is open isn't placed: the swap would be dropped by the
     * server unanswered. Nothing is sent - not the clearing dig either - and the step says it didn't place.
     */
    @Test
    void aStepNeedingASwapWithAWindowOpenIsntPlaced() {
        Inventory inventory = new Inventory();
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{item(ItemClass.DIRT), 8});
        java.util.List<String> sent = new java.util.ArrayList<>();
        PlaySession windowOpen = FakeSession.proxy((proxy, method, args) -> {
            if (method.getName().equals("inventoryClickable")) {
                return false;
            }
            sent.add(method.getName());
            return null;
        });
        Footing footing = new Footing(windowOpen, inventory);

        assertEquals(false, footing.place(new BlockPos(0, 64, 0), ItemClass.DIRT, BlockFace.DOWN));
        assertEquals(false, footing.placeClearing(new BlockPos(0, 64, 0), ItemClass.DIRT, BlockFace.DOWN));
        assertEquals(java.util.List.of(), sent);
    }

    /**
     * The base lighter's torch at its feet ({@code footing.place(feet, TORCH)}), its torches in the pack, while its crafting
     * table is open: no click in the inventory's window goes - the server would drop it unanswered - and the torch isn't
     * placed this tick.
     */
    @Test
    void theLightersTorchWithACraftingTableOpenSendsNoInventoryClick() {
        Inventory inventory = new Inventory();
        inventory.setSlot(Inventory.MAIN_FIRST + 4, new int[]{item(ItemClass.TORCH), 16});
        java.util.List<String> sent = new java.util.ArrayList<>();
        PlaySession tableOpen = FakeSession.proxy((proxy, method, args) -> {
            if (method.getName().equals("inventoryClickable")) {
                return false; // the crafting table's window is open
            }
            sent.add(method.getName());
            return null;
        });

        assertEquals(false, new Footing(tableOpen, inventory).place(new BlockPos(0, 64, 0), ItemClass.TORCH));
        assertEquals(java.util.List.of(), sent);
    }

    /** One already in the hotbar needs no swap: placed with a window open all the same. */
    @Test
    void aStepInTheHotbarIsPlacedWithAWindowOpen() {
        Inventory inventory = new Inventory();
        inventory.setSlot(Inventory.HOTBAR_FIRST + inventory.heldHotbarSlot(), new int[]{item(ItemClass.DIRT), 8});
        PlaySession windowOpen = FakeSession.proxy((proxy, method, args) -> method.getName().equals("inventoryClickable") ? false : null);

        assertEquals(true, new Footing(windowOpen, inventory).place(new BlockPos(0, 64, 0), ItemClass.DIRT, BlockFace.DOWN));
    }

    private static int item(ItemClass itemClass) {
        return IntStream.range(0, 4096).filter(i -> ItemClassRegistry.classOf(i).equals(Optional.of(itemClass))).findFirst().orElseThrow();
    }
}
