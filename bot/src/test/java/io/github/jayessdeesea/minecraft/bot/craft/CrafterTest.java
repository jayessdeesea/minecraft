package io.github.jayessdeesea.minecraft.bot.craft;

import io.github.jayessdeesea.minecraft.bot.Acts;
import io.github.jayessdeesea.minecraft.bot.Hands;
import io.github.jayessdeesea.minecraft.bot.craft.Crafter.Outcome;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.bot.world.Workstation;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.telemetry.Act;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntPredicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Crafter against a server that answers as the real one does (FakeCraftingServer). */
class CrafterTest {

    private static final Position SOLDIER = new Position(0.5, 64, 0.5);

    private final FakeCraftingServer server = new FakeCraftingServer();
    private final Acts.Kept acts = new Acts.Kept(Hands.Routine.TORCHMAKER);
    private final Crafter crafter = new Crafter("Dana", server.session, server.inventory, new HashMap<>(), acts);
    private int tick;

    CrafterTest() {
        server.client = crafter::onContainer;
        server.give(Inventory.HOTBAR_FIRST, ItemClass.WEAPON, 1);
    }

    /** A workshop's table and furnace, standing within reach of the soldier. */
    private void workshop() {
        server.stations.put(new BlockPos(2, 64, 0), Workstation.CRAFTING_TABLE);
        server.stations.put(new BlockPos(-2, 64, 0), Workstation.FURNACE);
    }

    @Test
    void twentyTorchesAtAWorkshopTakeOneFurnaceLoadAndOneRoundOfTorches() {
        workshop();
        server.give(9, ItemClass.LOG, 7);

        Outcome outcome = run(Map.of(Recipe.TORCHES, 20), t -> false, 3000);

        assertEquals(Outcome.MADE, outcome, crafter.failure().orElse(""));
        assertEquals(20, server.count(ItemClass.TORCH));
        assertEquals(0, server.logged("opened CRAFTING_TABLE"), "planks, sticks and torches are all made in the grid");
        assertEquals(1, server.logged("opened FURNACE"));
        assertEquals(5, server.logged("crafted torches"), "five crafts, from one shift-click");
        assertEquals(0, server.logged("placed"), "nothing put down");
        assertTrue(tick > 5 * 200, "five smelts, 200 ticks each - nothing moved on early");
        assertEquals(0, server.inventory.heldHotbarSlot(), "its weapon back in hand");
        java.util.List<Act.Note> made = acts.takeActs();
        assertEquals(java.util.List.of(FakeCraftingServer.itemOf(ItemClass.PLANKS, 0), FakeCraftingServer.itemOf(ItemClass.STICK, 0),
                        FakeCraftingServer.itemOf(ItemClass.TORCH, 0)).stream().map(io.github.jayessdeesea.minecraft.bot.Acts::itemName).toList(),
                made.stream().map(Act.Note::item).distinct().toList(), "each craft an act, by the item's registry name: " + made);
        assertEquals(20, made.stream().filter(n -> n.item().equals("torch")).mapToInt(Act.Note::count).sum(), "the torches it made: " + made);
        assertTrue(made.stream().allMatch(n -> n.kind() == Act.Kind.CRAFT && n.routine().equals("TORCHMAKER") && n.at().isEmpty()
                && n.detail().containsKey("recipe")), "crafts of the routine it crafts for: " + made);
    }

    /**
     * Fuel is taken from whatever stack of one kind covers it, logs too: live, a soldier with two
     * kinds of planks, two of each, and ten logs gave up four copper smelts - and the bread asked
     * with them - "not enough planks to burn".
     */
    @Test
    void smeltsAreFuelledFromAnyStackThatCoversThemLogsToo() {
        workshop();
        server.give(9, FakeCraftingServer.itemOf(ItemClass.RAW_COPPER, 0), 4);
        server.give(10, FakeCraftingServer.itemOf(ItemClass.PLANKS, 0), 2);
        server.give(11, FakeCraftingServer.itemOf(ItemClass.PLANKS, 1), 2);
        server.give(12, ItemClass.LOG, 10);

        Outcome outcome = run(Map.of(Recipe.COPPER_INGOT, 4), t -> false, 3000);

        assertEquals(Outcome.MADE, outcome, crafter.failure().orElse(""));
        assertEquals(4, server.count(ItemClass.COPPER_INGOT));
    }

    /**
     * With no one stack to burn for every smelt, as many as the biggest burns for go in, the rest
     * after: live, a soldier with seven planks of two kinds gave up eight copper smelts.
     */
    @Test
    void smeltsNoOneStackCanFuelGoInLoadByLoad() {
        workshop();
        server.give(9, FakeCraftingServer.itemOf(ItemClass.RAW_COPPER, 0), 8);
        server.give(10, FakeCraftingServer.itemOf(ItemClass.PLANKS, 0), 4);
        server.give(11, FakeCraftingServer.itemOf(ItemClass.PLANKS, 1), 3);

        Outcome outcome = run(Map.of(Recipe.COPPER_INGOT, 8), t -> false, 6000);

        assertEquals(Outcome.MADE, outcome, crafter.failure().orElse(""));
        assertEquals(8, server.count(ItemClass.COPPER_INGOT));
    }

    @Test
    void aFurnaceLeftLoadedAndColdIsBurnedFreeForTheTorches() {
        workshop();
        server.leftSmelting(new BlockPos(-2, 64, 0), ItemClass.LOG, 2); // a squadmate's, its fuel spent
        server.give(9, ItemClass.LOG, 4);

        Outcome outcome = run(Map.of(Recipe.TORCHES, 8), t -> false, 3000);

        assertEquals(Outcome.MADE, outcome, crafter.failure().orElse(""));
        assertTrue(server.count(ItemClass.TORCH) >= 8, server.count(ItemClass.TORCH) + " torches");
    }

    @Test
    void aSquadmatesCopperLeftInTheFurnaceComesOutOnTheWayToTheTorches() {
        workshop();
        server.leftSmelting(new BlockPos(-2, 64, 0), ItemClass.RAW_COPPER, 1); // as live: someone's ore, cold
        server.give(9, ItemClass.LOG, 4); // no planks to spare: the copper comes out raw

        Outcome outcome = run(Map.of(Recipe.TORCHES, 8), t -> false, 3000);

        assertEquals(Outcome.MADE, outcome, crafter.failure().orElse(""));
        assertTrue(server.count(ItemClass.TORCH) >= 8, server.count(ItemClass.TORCH) + " torches");
        assertEquals(1, server.count(ItemClass.RAW_COPPER), "the copper taken out, not left in the way");
    }

    /**
     * A pack with no slot free takes nothing made: in the squad simulation a mine's cutter with every slot full crafted
     * a pickaxe with nowhere for it to go. Not begun, and said why.
     */
    @Test
    void withNoSlotFreeNothingIsMadeAndItSaysSo() {
        workshop();
        for (int slot = Inventory.MAIN_FIRST; slot <= Inventory.HOTBAR_LAST; slot++) {
            server.give(slot, ItemClass.LOG, 64);
        }

        Outcome outcome = run(Map.of(Recipe.WOODEN_PICKAXE, 1), t -> false, 400);

        assertEquals(Outcome.FAILED, outcome);
        assertEquals("can't make 1 wooden pickaxe: no room in its pack for it", crafter.failure().orElse(""));
        assertEquals(0, server.logged("opened CRAFTING_TABLE"));
    }

    @Test
    void aSwordAndAPickaxeAtOneOpeningOfTheTable() {
        workshop();
        server.give(Inventory.HOTBAR_FIRST, ItemClass.LOG, 5); // bare-handed: the weapon slot holds logs

        Outcome outcome = run(Map.of(Recipe.WOODEN_SWORD, 1, Recipe.WOODEN_PICKAXE, 1), t -> false, 400);

        assertEquals(Outcome.MADE, outcome, crafter.failure().orElse(""));
        assertEquals(1, server.count(ItemClass.WEAPON));
        assertEquals(1, server.count(ItemClass.PICKAXE));
        assertEquals(1, server.logged("opened CRAFTING_TABLE"));
    }

    @Test
    void aTableAlreadyStandingInReachIsUsed() {
        server.stations.put(new BlockPos(2, 64, 0), Workstation.CRAFTING_TABLE);
        server.give(9, ItemClass.LOG, 2);

        Outcome outcome = run(Map.of(Recipe.WOODEN_PICKAXE, 1), t -> false, 400);

        assertEquals(Outcome.MADE, outcome, crafter.failure().orElse(""));
        assertEquals(0, server.logged("placed CRAFTING_TABLE"));
        assertEquals(1, server.logged("opened CRAFTING_TABLE"));
    }

    @Test
    void aFurnaceASquadmateHoldsIsLeftAloneAndItsOwnIsFreedOnceEmptied() {
        Map<BlockPos, String> claims = new HashMap<>();
        BlockPos theirs = new BlockPos(2, 64, 0);
        claims.put(theirs, "Eli");
        server.stations.put(theirs, Workstation.FURNACE);
        server.stations.put(new BlockPos(-2, 64, 0), Workstation.FURNACE);
        Crafter dana = new Crafter("Dana", server.session, server.inventory, claims, new Acts.Kept(Hands.Routine.ARMOURER));
        server.client = dana::onContainer;
        server.give(9, ItemClass.LOG, 4);

        Outcome outcome = Outcome.IDLE;
        for (tick = 0; tick < 3000 && outcome != Outcome.MADE && outcome != Outcome.FAILED; tick++) {
            server.tick();
            outcome = dana.tick(SOLDIER, server.world, Map.of(Recipe.TORCHES, 4), false);
        }

        assertEquals(Outcome.MADE, outcome, dana.failure().orElse(""));
        assertEquals(1, server.logged("opened FURNACE"), "the free one, not the squadmate's");
        assertEquals(Map.of(theirs, "Eli"), claims, "the squadmate's hold stands; its own, emptied, is let go");
    }

    @Test
    void withNoTableInReachItMakesNothingAndPutsNoTableDown() {
        server.give(9, ItemClass.LOG, 3);

        Outcome outcome = run(Map.of(Recipe.WOODEN_PICKAXE, 1), t -> false, 400);

        assertEquals(Outcome.IDLE, outcome);
        assertEquals(0, server.logged("placed"));
        assertEquals(Set.of(Workstation.CRAFTING_TABLE),
                crafter.plan(Map.of(Recipe.WOODEN_PICKAXE, 1), server.world, SOLDIER).missing(), "the workshop's to provide");
    }

    @Test
    void aHostileNearInterruptsWithoutBackoffAndTheNextRunPicksUpWhereItStopped() {
        workshop();
        server.give(9, ItemClass.LOG, 4);
        int[] threatAt = {-1};

        // A hostile turns up mid-smelt and goes away 100 ticks later.
        Outcome outcome = run(Map.of(Recipe.TORCHES, 8), t -> {
            if (threatAt[0] < 0 && server.logged("opened FURNACE") == 1 && server.count(ItemClass.COAL) == 0) {
                threatAt[0] = t + 50;
            }
            return threatAt[0] >= 0 && t >= threatAt[0] && t < threatAt[0] + 100;
        }, 3000);

        assertEquals(Outcome.MADE, outcome, crafter.failure().orElse(""));
        assertEquals(8, server.count(ItemClass.TORCH));
        assertEquals(2, server.logged("opened FURNACE"));
        assertEquals(Optional.empty(), crafter.failure(), "an interruption isn't a failure");
    }

    @Test
    void aSoldierWithNoWeaponFinishesItsSwordAtTheOpenTableBeforeTurningToFight() {
        workshop();
        server.give(Inventory.HOTBAR_FIRST, ItemClass.LOG, 2);

        Outcome outcome = run(Map.of(Recipe.WOODEN_SWORD, 1), t -> server.logged("opened CRAFTING_TABLE") > 0, 400);

        assertEquals(Outcome.MADE, outcome, crafter.failure().orElse(""));
        assertEquals(1, server.count(ItemClass.WEAPON));
    }

    /** Asked for less partway - the fences made, the chest still wanted - it keeps on: the chest made in the same run. */
    @Test
    void askedForLessPartwayItKeepsOn() {
        workshop();
        server.give(9, ItemClass.LOG, 8);
        Map<Recipe, Integer> both = Map.of(Recipe.FENCE, 1, Recipe.CHEST, 1);
        Map<Recipe, Integer> chest = Map.of(Recipe.CHEST, 1);
        Outcome last = Outcome.IDLE;
        int interrupted = 0;
        for (tick = 0; tick < 1500 && last != Outcome.MADE; tick++) {
            server.tick();
            last = crafter.tick(SOLDIER, server.world, server.count(ItemClass.FENCE) > 0 ? chest : both, false);
            interrupted += last == Outcome.INTERRUPTED ? 1 : 0;
        }

        assertEquals(Outcome.MADE, last, crafter.failure().orElse(""));
        assertEquals(1, server.count(ItemClass.CHEST));
        assertEquals(0, interrupted, "not dropped for being asked for less");
    }

    @Test
    void anArmedSoldierLeavesTheTableToFight() {
        workshop();
        server.give(9, ItemClass.LOG, 3);

        Outcome outcome = run(Map.of(Recipe.WOODEN_PICKAXE, 1), t -> server.logged("opened CRAFTING_TABLE") > 0, 400);

        assertEquals(Outcome.INTERRUPTED, outcome);
        assertEquals(0, server.count(ItemClass.PICKAXE));
    }

    @Test
    void aFurnaceThatNeverOpensFailsLoudlySayingWhatItWaitedFor() {
        workshop();
        server.give(9, ItemClass.LOG, 4);
        server.silent.add(Workstation.FURNACE);

        Outcome outcome = run(Map.of(Recipe.TORCHES, 4), t -> false, 400);

        assertEquals(Outcome.FAILED, outcome);
        assertEquals("can't make 4 torches: open the furnace: expected the furnace's window within " + Crafter.ANSWER_TICKS
                + " ticks; it didn't come", crafter.failure().orElseThrow());
    }

    /**
     * A window the crafter didn't ask for - opened mid-run, its furnace already open and smelting, by a step put against a
     * chest's face - isn't its: unclaimed, for the dispatch to close, and its own window kept.
     */
    @Test
    void aWindowOpenedMidRunThatItDidntAskForIsntClaimed() {
        workshop();
        server.give(9, ItemClass.LOG, 7);
        for (tick = 0; tick < 3000 && server.logged("opened FURNACE") == 0; tick++) {
            server.tick();
            crafter.tick(SOLDIER, server.world, Map.of(Recipe.TORCHES, 20), false);
        }
        for (int more = 0; more < 5; more++) {
            server.tick();
            crafter.tick(SOLDIER, server.world, Map.of(Recipe.TORCHES, 20), false);
        }

        assertEquals(false, crafter.onContainer(new io.github.jayessdeesea.minecraft.protocol.ContainerUpdate.Opened(99, 2)));
        Outcome outcome = run(Map.of(Recipe.TORCHES, 20), t -> false, 3000);
        assertEquals(Outcome.MADE, outcome, "its own run goes on: " + crafter.failure().orElse(""));
    }

    /** Ticks until a run ends - made or failed, or interrupted when nothing restarts it. */
    private Outcome run(Map<Recipe, Integer> wanted, IntPredicate threatened, int ticks) {
        Outcome last = Outcome.IDLE;
        for (tick = 0; tick < ticks; tick++) {
            server.tick();
            Outcome outcome = crafter.tick(SOLDIER, server.world, wanted, threatened.test(tick));
            if (outcome == Outcome.MADE || outcome == Outcome.FAILED) {
                return outcome;
            }
            if (outcome != Outcome.IDLE) {
                last = outcome;
            }
        }
        return last;
    }
}
