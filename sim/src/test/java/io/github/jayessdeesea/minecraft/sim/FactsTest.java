package io.github.jayessdeesea.minecraft.sim;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FactsTest {

    private final Facts facts = Facts.read("777");

    @Test
    void everyTableReadsAndHasRows() {
        assertFalse(facts.items().isEmpty());
        assertFalse(facts.digs().isEmpty());
        assertFalse(facts.hostiles().isEmpty());
        assertFalse(facts.furnace().isEmpty());
        assertFalse(facts.constants().isEmpty());
    }

    @Test
    void anItemReadsAsItsReportSaysAndATableKnowsItsSource() {
        Facts.Item pickaxe = facts.items().get(1027);
        assertEquals(new Facts.Item(1027, "wooden_pickaxe", 1, 59, 2, 1.2, Facts.Source.REPORT), pickaxe);
        assertEquals(16, facts.items().get(1128).maxStack(), "an empty bucket");
        assertEquals(15, facts.digs().get(new Facts.Dig.Key("dirt", "hand")).ticks());
    }

    @Test
    void everyNumberIsUsable() {
        facts.items().values().forEach(i -> assertTrue(i.maxStack() >= 1 && i.maxStack() <= 99, i::toString));
        facts.digs().values().forEach(d -> assertTrue(d.ticks() >= 1, d::toString));
        facts.hostiles().values().forEach(h -> assertTrue(h.speed() > 0 && h.health() > 0, h::toString));
        facts.furnace().values().forEach(f -> assertTrue(f.ticks() > 0, f::toString));
    }

    @Test
    void aProtocolWithNoTablesIsAnError() {
        assertThrows(IllegalArgumentException.class, () -> Facts.read("0"));
    }

    /** Tables under this test's resources: facts/blank's items have an empty cell, facts/short's a row cut short,
     * facts/dup's one key twice. */
    @Test
    void aBlankCellOrAShortRowIsAnErrorNotAZero() {
        assertThrows(java.io.UncheckedIOException.class, () -> Facts.read("blank"));
        assertThrows(java.io.UncheckedIOException.class, () -> Facts.read("short"));
    }

    @Test
    void aKeyTwiceIsAnError() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Facts.read("dup"));
        assertTrue(e.getMessage().endsWith("items.csv: 62 twice"), e::getMessage);
    }
}
