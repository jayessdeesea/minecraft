package io.github.jayessdeesea.minecraft.bot.world;

import io.github.jayessdeesea.minecraft.command.Kit;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InventoryTest {

    private static final int IRON_SWORD = 1045;
    private static final int ARROW = 1009;
    private static final int IRON_HELMET = 1080;
    private static final int ROTTEN_FLESH = 1264;

    /** Each full Contents answer counted, a slot's own update not: a container click is answered by a new one. */
    @Test
    void countsTheFullContentsAnswers() {
        Inventory inventory = new Inventory();
        inventory.setSlot(36, new int[]{ARROW, 1});
        assertEquals(0, inventory.replaced());

        inventory.replaceAll(List.of());
        inventory.replaceAll(List.of());
        assertEquals(2, inventory.replaced());
    }

    @Test
    void anEmptyInventoryIsABareHandedSoldier() {
        assertEquals(new Kit(Optional.empty(), 0, 0), new Inventory().kit());
    }

    @Test
    void countsTheHeldWeaponArmourWornAndArrowsAnywhere() {
        Inventory inventory = new Inventory();
        List<int[]> slots = new ArrayList<>();
        for (int i = 0; i < Inventory.SLOTS; i++) {
            slots.add(null);
        }
        slots.set(5, new int[]{IRON_HELMET, 1});   // worn
        slots.set(20, new int[]{IRON_HELMET, 1});  // carried, not worn
        slots.set(12, new int[]{ARROW, 16});
        slots.set(40, new int[]{ARROW, 5});
        slots.set(37, new int[]{IRON_SWORD, 1});   // hotbar slot 1
        slots.set(36, new int[]{ROTTEN_FLESH, 3}); // hotbar slot 0
        slots.set(15, new int[]{IRON_SWORD, 1});   // main inventory: not at hand

        Kit twoSwords = new Kit(Optional.of("iron_sword"), 21, 1, 0, 0, 0, 0, false, false, 0, false, 1);
        assertEquals(twoSwords, inventory.replaceAll(slots), "holding rotten flesh, sword on the hotbar, and a spare");
        assertEquals(twoSwords, inventory.selectHotbar(1));
        assertEquals(new Kit(Optional.empty(), 21, 1), inventory.setSlot(37, null), "the one at hand dropped");
    }

    @Test
    void theSpareGivenAwayIsTheWorstWeaponNotTheBest() {
        Inventory inventory = new Inventory();
        int woodenSword = IntStream.range(0, 4096).filter(id -> ItemClassRegistry.nameOf(id).equals(Optional.of("wooden_sword")))
                .findFirst().orElseThrow();
        inventory.setSlot(36, new int[]{IRON_SWORD, 1});
        assertEquals(-1, inventory.spareWeaponSlot(), "one weapon is none to spare");
        inventory.setSlot(20, new int[]{woodenSword, 1});

        assertEquals(20, inventory.spareWeaponSlot());
        assertEquals(1, inventory.kit().spareWeapons());
    }

    @Test
    void featherFallingAndProtectionOnWornArmourProtectFromFalls() {
        Inventory inventory = new Inventory();
        inventory.setSlot(8, new int[]{IRON_HELMET, 1}, Map.of("minecraft:feather_falling", 4, "minecraft:protection", 2));
        inventory.setSlot(20, new int[]{IRON_HELMET, 1}, Map.of("minecraft:protection", 4)); // carried: doesn't count

        Kit kit = inventory.kit();

        assertEquals(14, kit.fallProtection());
        assertEquals(1 - 14 / 25.0, kit.fallDamageFactor(), 1e-9);
        inventory.setSlot(8, null);
        assertEquals(0, inventory.kit().fallProtection());
    }

    /**
     * A hotbar of nine weapons and tools still has a slot to swap food or a block into: a second of
     * a kind carried, not the one in hand. Live, a soldier with such a hotbar couldn't eat or build.
     */
    @Test
    void aHotbarFullOfToolsGivesUpASecondOfAKindForAMoment() {
        Inventory inventory = new Inventory();
        int sword = java.util.stream.IntStream.range(0, 4096).filter(id -> ItemClassRegistry.classOf(id)
                .equals(java.util.Optional.of(ItemClassRegistry.ItemClass.WEAPON))).findFirst().orElseThrow();
        int pickaxe = java.util.stream.IntStream.range(0, 4096).filter(id -> ItemClassRegistry.classOf(id)
                .equals(java.util.Optional.of(ItemClassRegistry.ItemClass.PICKAXE))).findFirst().orElseThrow();
        for (int hotbar = 0; hotbar < 9; hotbar++) {
            inventory.setSlot(Inventory.HOTBAR_FIRST + hotbar, new int[]{hotbar == 0 ? sword : pickaxe, 1});
        }
        inventory.selectHotbar(0);

        int spare = inventory.spareHotbarSlot();
        org.junit.jupiter.api.Assertions.assertTrue(spare != 0, "not the sword in hand");
        org.junit.jupiter.api.Assertions.assertEquals(pickaxe, inventory.itemAt(Inventory.HOTBAR_FIRST + spare), "a second pickaxe");
    }

    /** Each click's answer keeps the inventory as its Contents left it, by its count: a later update never changes it. */
    @Test
    void anAnswersSnapshotIsStableAfterLaterUpdates() {
        Inventory inventory = new Inventory();
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{ARROW, 5});
        inventory.contentsAnswered(1);
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{ARROW, 9});
        inventory.contentsAnswered(2);

        assertEquals(5, inventory.answer(1).orElseThrow().countAt(Inventory.MAIN_FIRST));
        assertEquals(9, inventory.answer(2).orElseThrow().countAt(Inventory.MAIN_FIRST));
        assertEquals(java.util.Optional.empty(), inventory.answer(3), "not yet answered");
    }

    /** The last 512 answers are kept - more than a tick of any routine's clicks: one older is gone. */
    @Test
    void theLast512AnswersAreKept() {
        Inventory inventory = new Inventory();
        for (int i = 1; i <= 513; i++) {
            inventory.contentsAnswered(i);
        }

        assertEquals(java.util.Optional.empty(), inventory.answer(1));
        assertTrue(inventory.answer(2).isPresent());
        assertTrue(inventory.answer(513).isPresent());
    }

    /** A Contents no click is owed is counted for none; a re-align never lowers the count, and raises it only to what it's given. */
    @Test
    void theCountIsOnlyClicksAnsweredAndARealignNeverLowersIt() {
        Inventory inventory = new Inventory();
        inventory.contentsAnswered(0);
        assertEquals(0, inventory.replaced(), "at login: no click owed");
        inventory.contentsAnswered(3);
        inventory.contentsAnswered(3);
        inventory.contentsAnswered(3);

        inventory.realign(2);
        assertEquals(3, inventory.replaced(), "never lowered");
        inventory.realign(5);
        assertEquals(5, inventory.replaced(), "raised to the click it was owed, no further");
        assertEquals(java.util.Optional.empty(), inventory.answer(5), "a click re-aligned past has no answer kept");
    }
}
