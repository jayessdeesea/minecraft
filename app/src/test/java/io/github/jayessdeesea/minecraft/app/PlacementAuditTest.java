package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.FakeSession;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.telemetry.Act;
import io.github.jayessdeesea.minecraft.protocol.BlockFace;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Every block a soldier digs or places, at any height, and every blow it strikes or arrow it looses, is an act of the
 * soldier's - with what was in hand and the routine with its hands; a tool used on a block, a dig on an empty cell or a
 * bow let go of with none in hand is none. Every call still reaches the server.
 */
class PlacementAuditTest {

    private final List<String> passed = new ArrayList<>();
    private final PlaySession server = FakeSession.proxy(
            (proxy, method, args) -> {
                passed.add(method.getName());
                return null;
            });
    private final List<Act.Note> acts = new ArrayList<>();
    private final Inventory inventory = new Inventory();
    private final long[] now = {0};

    /** An audit whose world holds {@code block} everywhere and whose entity 42 is a zombie. */
    private PlacementAudit audit(String block) {
        return new PlacementAudit(() -> now[0], (x, y, z) -> block, id -> id == 42 ? "zombie" : "", (soldier, act) -> {
            assertEquals("Ann", soldier);
            acts.add(act);
        });
    }

    private static Act.Note note(Act.Kind kind, String item, String tool, String target, Optional<Position> at, String routine, Map<String, Object> detail) {
        return new Act.Note(kind, item, tool, target, 1, at, routine, detail);
    }

    /** A dig in the mine, a pickaxe in hand, is an act there; one over the sea by hand too - and nothing said of an empty cell. */
    @Test
    void aBlockDugAtAnyHeightIsAnActWithTheToolInHand() {
        PlacementAudit audit = audit("stone");
        PlaySession session = audit.wrap("Ann", server, inventory);
        hold(inventory, "stone_pickaxe");
        audit.routine("Ann", Optional.of("MINER"));
        session.finishDigging(32, 20, 56);
        inventory.setSlot(Inventory.HOTBAR_FIRST + inventory.heldHotbarSlot(), null);
        audit.routine("Ann", Optional.empty());
        session.finishDigging(32, 70, 56);
        PlaySession onAir = audit("air").wrap("Ann", server, inventory);
        onAir.finishDigging(32, 71, 56); // an empty cell: the server ignores the dig, and nothing was broken

        assertEquals(List.of(note(Act.Kind.DIG, "stone", "stone_pickaxe", "", Optional.of(new Position(32, 20, 56)), "MINER", Map.of()),
                note(Act.Kind.DIG, "stone", "hand", "", Optional.of(new Position(32, 70, 56)), "none", Map.of())), acts);
        assertEquals(3, passed.stream().filter("finishDigging"::equals).count(), "every dig still reaches the server");
    }

    /** A block put at any height is an act at the face's cell, a walk's step with its why; seeds or a hoe used on a block are none. */
    @Test
    void aBlockPutAtAnyHeightIsAnActAtTheFacesCell() {
        PlacementAudit audit = audit("grass_block");
        PlaySession session = audit.wrap("Ann", server, inventory);
        hold(inventory, "cobblestone");
        audit.routine("Ann", Optional.empty());
        session.useBlockFace(0, SoldierRunner.SEA_LEVEL - 30, 0, BlockFace.UP); // in a mine
        audit.routeStep("Ann", "to (0, 70, 0)");
        hold(inventory, "dirt");
        session.useBlockFace(0, SoldierRunner.SEA_LEVEL + 4, 0, BlockFace.NORTH);
        hold(inventory, "wheat_seeds");
        session.useBlockFace(0, SoldierRunner.SEA_LEVEL, 0, BlockFace.UP); // sown, not put
        hold(inventory, "iron_hoe");
        session.useBlockFace(0, SoldierRunner.SEA_LEVEL + 4, 0, BlockFace.UP); // a tool, nothing put

        assertEquals(List.of(note(Act.Kind.PLACE, "cobblestone", "", "", Optional.of(new Position(0, SoldierRunner.SEA_LEVEL - 29, 0)), "none",
                        Map.of("class", "cobblestone")),
                note(Act.Kind.PLACE, "dirt", "", "", Optional.of(new Position(0, SoldierRunner.SEA_LEVEL + 4, -1)), "route step",
                        Map.of("class", "dirt", "why", "to (0, 70, 0)"))), acts);
        assertEquals(4, passed.stream().filter("useBlockFace"::equals).count(), "every use still reaches the server");
    }

    /** A block swapped into the hotbar and selected is the one put, before the server's answer moves it in the inventory. */
    @Test
    void theBlockSwappedIntoHandIsTheOnePut() {
        hold(inventory, "oak_sapling");
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{ItemClassRegistry.idOf("dirt").orElseThrow(), 16});
        PlacementAudit audit = audit("grass_block");
        PlaySession session = audit.wrap("Ann", server, inventory);
        audit.routeStep("Ann", "to (0, 70, 0)");
        session.swapWithHotbar(0, 0, Inventory.MAIN_FIRST, 0);
        session.selectHotbarSlot(0);
        session.useBlockFace(0, SoldierRunner.SEA_LEVEL + 2, 0, BlockFace.UP);
        assertEquals(List.of("dirt"), acts.stream().map(Act.Note::item).toList(), "field611: dirt read as the sapling it swapped out");
    }

    /**
     * A swap the session refused - a window opened between the check and the click - moved nothing: the block put after is
     * still the one in hand, not the one the swap would have brought.
     */
    @Test
    void aSwapThatThrewIsntRecorded() {
        hold(inventory, "cobblestone");
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{ItemClassRegistry.idOf("dirt").orElseThrow(), 16});
        PlacementAudit audit = audit("grass_block");
        PlaySession refusing = FakeSession.proxy((proxy, method, args) -> {
            if (method.getName().equals("swapWithHotbar")) {
                throw new IllegalStateException("window 3 is open");
            }
            return null;
        });
        PlaySession session = audit.wrap("Ann", refusing, inventory);
        audit.routeStep("Ann", "to (0, 70, 0)");
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> session.swapWithHotbar(0, 0, Inventory.MAIN_FIRST, 0));
        session.selectHotbarSlot(0);
        session.useBlockFace(0, SoldierRunner.SEA_LEVEL + 2, 0, BlockFace.UP);

        assertEquals(List.of("cobblestone"), acts.stream().map(Act.Note::item).toList(), "the swap never went");
    }

    /**
     * A blow is an act on the kind struck, with the weapon in hand; an arrow loosed from a bow drawn three ticks or more is
     * one at nothing named. A sword let go of, a bow let go of with no draw, or a draw let go of a tick on, loose none.
     */
    @Test
    void aBlowStruckAndAnArrowLoosedAreActs() {
        PlacementAudit audit = audit("grass_block");
        PlaySession session = audit.wrap("Ann", server, inventory);
        hold(inventory, "stone_sword");
        audit.routine("Ann", Optional.empty());
        session.attack(42);
        session.releaseUseItem(); // a sword: nothing loosed
        hold(inventory, "bow");
        session.releaseUseItem(); // never drawn
        session.useItem(0, 0);
        now[0] += 50;
        session.releaseUseItem(); // a tick's draw: the bow fires nothing
        session.useItem(0, 0);
        now[0] += PlacementAudit.DRAW_MILLIS;
        session.releaseUseItem();

        assertEquals(List.of(note(Act.Kind.ATTACK, "", "stone_sword", "zombie", Optional.empty(), "none", Map.of()),
                note(Act.Kind.ATTACK, "", "bow", "", Optional.empty(), "none", Map.of())), acts);
        assertEquals(List.of("attack", "releaseUseItem", "releaseUseItem", "useItem", "releaseUseItem", "useItem", "releaseUseItem"), passed,
                "every call still reaches the server");
    }

    /** A dig on a fluid - water, lava, a bubble column - breaks nothing, as one on air: no act. */
    @Test
    void aDigOnAFluidIsNoAct() {
        for (String fluid : List.of("water", "lava", "bubble_column", "cave_air")) {
            audit(fluid).wrap("Ann", server, inventory).finishDigging(3, 40, 3);
        }
        assertEquals(List.of(), acts);
    }

    /** A dig at sea level or over it is a loop's, whatever it broke: one on an air cell still counts toward the cell's loop. */
    @Test
    void aDigOnAnEmptyCellAtSeaLevelStillCountsTowardItsLoop() {
        PlacementAudit audit = audit("air");
        PlaySession session = audit.wrap("Ann", server, inventory);
        audit.routine("Ann", Optional.of("FARMER"));
        session.finishDigging(5, SoldierRunner.SEA_LEVEL, 5);
        session.finishDigging(5, SoldierRunner.SEA_LEVEL, 5);
        assertEquals(LoopReports.SAME_CELL, audit.loops.cell("Ann", "breaks", 5, SoldierRunner.SEA_LEVEL, 5, "FARMER", 0), "the third dig of the cell");
        assertEquals(List.of(), acts, "and no act");
    }

    private static void hold(Inventory inventory, String item) {
        int id = ItemClassRegistry.idOf(item).orElseThrow();
        inventory.setSlot(Inventory.HOTBAR_FIRST + inventory.heldHotbarSlot(), new int[]{id, 16});
    }
}
