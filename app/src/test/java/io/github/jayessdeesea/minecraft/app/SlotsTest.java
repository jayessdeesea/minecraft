package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.protocol.ItemSlot;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The inventory's full Contents, as the runner applies one: every slot, then counted once. */
class SlotsTest {

    private static final int ARROW = 1009;

    @Test
    void aContentsIsAppliedThenCountedOnce() {
        Inventory inventory = new Inventory();
        List<Optional<ItemSlot>> slots = new ArrayList<>();
        for (int i = 0; i < Inventory.SLOTS; i++) {
            slots.add(Optional.empty());
        }
        slots.set(Inventory.HOTBAR_LAST, Optional.of(new ItemSlot(ARROW, 16, 0, false, Map.of())));

        Slots.setContents(inventory, slots, List.of(), 1);

        assertEquals(ARROW, inventory.itemAt(Inventory.HOTBAR_LAST), "the last slot in");
        assertEquals(1, inventory.replaced());
    }

    /**
     * A Contents no click asked for - the one at login, a respawn's - answers none: counted only while the clicks sent
     * outnumber the answers, so the count never runs ahead of them and every later click's answer is its own.
     */
    @Test
    void aContentsNoClickAskedForAnswersNone() {
        Inventory inventory = new Inventory();
        List<Optional<ItemSlot>> slots = new ArrayList<>();
        for (int i = 0; i < Inventory.SLOTS; i++) {
            slots.add(Optional.empty());
        }

        Slots.setContents(inventory, slots, List.of(), 0); // at login
        assertEquals(0, inventory.replaced());
        Slots.setContents(inventory, slots, List.of(), 2); // two clicks' answers
        Slots.setContents(inventory, slots, List.of(), 2);
        Slots.setContents(inventory, slots, List.of(), 2); // a respawn's
        assertEquals(2, inventory.replaced());
    }
}
