package io.github.jayessdeesea.minecraft.bot.world;

import io.github.jayessdeesea.minecraft.command.Kit;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
}
