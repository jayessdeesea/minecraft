package io.github.jayessdeesea.minecraft.command;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** A kit's counts, as the telemetry's columns: each count and flag by its name, the weapon left out. */
class KitTest {

    @Test
    void aKitsCountsAreEachCountAndFlagByNameTheWeaponLeftOut() {
        Kit kit = new Kit(Optional.of("stone_sword"), 5, 4, 0, 0, 0, 0, false, true, 0, false, 1);
        Map<String, Integer> counts = kit.counts();
        assertEquals(5, counts.get("arrows"));
        assertEquals(4, counts.get("armour"));
        assertEquals(0, counts.get("fall_protection"));
        assertEquals(0, counts.get("shield"), "a flag is 1 or 0");
        assertEquals(1, counts.get("pickaxe"));
        assertEquals(0, counts.get("bow"));
        assertEquals(1, counts.get("spare_weapons"));
        assertEquals(1, counts.get("pickaxes"));
        assertFalse(counts.containsKey("weapon"), "the weapon is a column of its own");
        assertEquals(List.of("arrows", "armour", "fall_protection", "logs", "stone", "rations", "shield", "pickaxe", "dirt", "bow",
                "spare_weapons", "pickaxes", "shovels", "saplings"), List.copyOf(counts.keySet()), "every component, in the record's order");
    }
}
