package io.github.jayessdeesea.minecraft.bot.supply;

import io.github.jayessdeesea.minecraft.bot.FakeSession;
import io.github.jayessdeesea.minecraft.bot.Hands;
import io.github.jayessdeesea.minecraft.bot.script.Timed;
import io.github.jayessdeesea.minecraft.bot.script.Timings;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackTest {

    private static int item(ItemClass itemClass) {
        return IntStream.range(0, 4096).filter(id -> ItemClassRegistry.classOf(id).equals(Optional.of(itemClass))).findFirst().orElseThrow();
    }

    /** An item no routine uses: one of no class. */
    private static final int JUNK = IntStream.range(1, 4096).filter(id -> ItemClassRegistry.classOf(id).isEmpty()).findFirst().orElseThrow();

    /** Minerals aren't junk: a nearly full pack sheds rotten flesh, never redstone or lapis (operator, 2026-11-15). */
    @Test
    void aNearlyFullPackKeepsItsMinerals() {
        Inventory inventory = new Inventory();
        for (int slot = Inventory.MAIN_FIRST; slot <= Inventory.HOTBAR_LAST; slot++) {
            inventory.setSlot(slot, new int[]{item(ItemClass.TORCH), 16});
        }
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{item(ItemClass.MINERAL), 1});

        assertEquals(Optional.empty(), Pack.unused(inventory), "the redstone kept");
    }

    @Test
    void aNearlyFullPackShedsTheSmallestStackOfWhatNothingUses() {
        Inventory inventory = new Inventory();
        for (int slot = Inventory.MAIN_FIRST; slot <= Inventory.HOTBAR_LAST; slot++) {
            inventory.setSlot(slot, new int[]{item(ItemClass.TORCH), 16});
        }
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{JUNK, 12});
        inventory.setSlot(Inventory.MAIN_FIRST + 1, new int[]{JUNK, 3});
        inventory.setSlot(Inventory.HOTBAR_FIRST + inventory.heldHotbarSlot(), new int[]{JUNK, 1}); // in hand: kept

        assertEquals(0, Pack.freeSlots(inventory));
        assertEquals(Optional.of(Inventory.MAIN_FIRST + 1), Pack.unused(inventory), "the three, not the torches, nor what's in hand");
    }

    /**
     * Full, a pack sheds dirt beyond two stacks before anything else it carries - never the iron
     * (operator, 2026-11-15: a soldier with twelve raw iron carried 586 dirt); with the dirt down to
     * its keep, cobblestone beyond five stacks.
     */
    @Test
    void aFullPackShedsDirtBeforeCobblestoneAndNeverTheIron() {
        Inventory inventory = new Inventory();
        for (int slot = Inventory.MAIN_FIRST; slot <= Inventory.HOTBAR_LAST; slot++) {
            inventory.setSlot(slot, new int[]{item(ItemClass.COBBLESTONE), 64});
        }
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{item(ItemClass.RAW_IRON), 12});
        for (int slot = Inventory.MAIN_FIRST + 1; slot <= Inventory.MAIN_FIRST + 3; slot++) {
            inventory.setSlot(slot, new int[]{item(ItemClass.DIRT), 64});
        }

        Optional<Integer> first = Pack.surplus(inventory, ItemClass.DIRT, Pack.DIRT_KEPT);
        assertTrue(first.isPresent() && inventory.itemAt(first.get()) == item(ItemClass.DIRT), "a stack of the three of dirt");
        inventory.setSlot(first.get(), null);
        assertEquals(Optional.empty(), Pack.surplus(inventory, ItemClass.DIRT, Pack.DIRT_KEPT), "two stacks kept");
        Optional<Integer> next = Pack.surplus(inventory, ItemClass.COBBLESTONE, Pack.COBBLESTONE_KEPT);
        assertTrue(next.isPresent() && inventory.itemAt(next.get()) == item(ItemClass.COBBLESTONE));
        assertTrue(inventory.itemAt(next.get()) != item(ItemClass.RAW_IRON) && inventory.itemAt(first.get()) != item(ItemClass.RAW_IRON),
                "the iron stays");
    }

    /** Two part-stacks of dirt merge, the smaller onto the larger; two pickaxes, which don't stack, never do. */
    @Test
    void partStacksMergeAndToolsAreLeftAlone() {
        Inventory inventory = new Inventory();
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{item(ItemClass.DIRT), 1});
        inventory.setSlot(Inventory.MAIN_FIRST + 5, new int[]{item(ItemClass.DIRT), 40});
        inventory.setSlot(Inventory.MAIN_FIRST + 2, new int[]{item(ItemClass.PICKAXE), 1});
        inventory.setSlot(Inventory.MAIN_FIRST + 3, new int[]{item(ItemClass.PICKAXE), 1});
        inventory.setSlot(Inventory.MAIN_FIRST + 4, new int[]{item(ItemClass.COBBLESTONE), 64});
        inventory.setSlot(Inventory.MAIN_FIRST + 6, new int[]{item(ItemClass.COBBLESTONE), 64});

        int[] merge = Pack.mergeable(inventory, (a, b) -> false).orElseThrow();
        assertEquals(Inventory.MAIN_FIRST, merge[0], "the one dirt");
        assertEquals(Inventory.MAIN_FIRST + 5, merge[1], "onto the forty");
        assertEquals(Optional.empty(), Pack.mergeable(inventory, (a, b) -> a == Inventory.MAIN_FIRST),
                "nothing else: the pickaxes don't stack, the cobblestone's stacks are full");
    }

    /** Dirt thrown from a full pack and picked straight back up isn't thrown again for a while. */
    @Test
    void bulkThrownAndPickedBackUpIsntThrownAgainForAWhile() {
        Inventory inventory = new Inventory();
        for (int slot = Inventory.MAIN_FIRST; slot <= Inventory.HOTBAR_LAST; slot++) {
            inventory.setSlot(slot, new int[]{item(ItemClass.DIRT), 64});
        }
        java.util.List<Integer> throws_ = new java.util.ArrayList<>();
        io.github.jayessdeesea.minecraft.protocol.PlaySession session = FakeSession.proxy(
                        (proxy, method, args) -> {
                            if (method.getName().equals("throwStack")) {
                                int slot = (Integer) args[2];
                                throws_.add(slot);
                                int[] stack = {inventory.itemAt(slot), inventory.countAt(slot)};
                                inventory.setSlot(slot, null);
                                inventory.contentsAnswered(); // thrown: its answer confirms it
                                inventory.setSlot(slot, stack); // and picked straight back up: the pack as it was
                            }
                            return method.getName().equals("clicksSent") ? throws_.size() : null;
                        });
        Pack pack = new Pack("Dana", session, inventory, new Timings.Kept(Hands.Routine.RATIONS));

        for (int tick = 0; tick < 2000; tick++) {
            pack.tick(true);
        }

        assertTrue(throws_.size() <= 2, "thrown once or so in 100 s, not every time it came back: " + throws_.size());
    }

    /**
     * Seeds past what it keeps, thrown and picked straight back up, aren't thrown again for a while: live (field617), Pete
     * stood farming and threw 62 seeds every 3 to 6 s, 22 times, picking each throw back up where it fell.
     */
    @Test
    void surplusSeedsThrownAndPickedBackUpArentThrownAgainForAWhile() {
        Inventory inventory = new Inventory();
        for (int slot = Inventory.MAIN_FIRST; slot < Inventory.MAIN_FIRST + 5; slot++) {
            inventory.setSlot(slot, new int[]{item(ItemClass.SEEDS), 64});
        }
        java.util.List<Integer> throws_ = new java.util.ArrayList<>();
        io.github.jayessdeesea.minecraft.protocol.PlaySession session = FakeSession.proxy(
                        (proxy, method, args) -> {
                            if (method.getName().equals("throwStack")) {
                                int slot = (Integer) args[2];
                                throws_.add(slot);
                                int[] stack = {inventory.itemAt(slot), inventory.countAt(slot)};
                                inventory.setSlot(slot, null);
                                inventory.contentsAnswered(); // thrown: its answer confirms it
                                inventory.setSlot(slot, stack); // and picked straight back up: the pack as it was
                            }
                            return method.getName().equals("clicksSent") ? throws_.size() : null;
                        });
        Pack pack = new Pack("Pete", session, inventory, new Timings.Kept(Hands.Routine.RATIONS));

        for (int tick = 0; tick < 2000; tick++) {
            pack.tick(true);
        }

        assertTrue(throws_.size() <= 2, "thrown once or so in 100 s, not every time it came back: " + throws_.size());
    }

    /**
     * The hotbar as the operator keeps it: the sword first, the pickaxe second, food second to
     * last, torches last; an emerald in the slots between goes to the pack.
     */
    /**
     * The tools of the trade a switch away (operator, 2026-11-22): from a pack in no order, the sword, the pickaxe, the
     * shovel and the axe each in its slot, dirt - before cobblestone - in the blocks' slot, and the layout then kept.
     */
    @Test
    void theHotbarHoldsTheToolsOfTheTradeAndBlocksToStopAFlow() {
        Inventory inventory = new Inventory();
        int sword = DiggerTest.item("stone_sword"), pickaxe = DiggerTest.item("stone_pickaxe"), shovel = DiggerTest.item("stone_shovel"),
                axe = DiggerTest.item("stone_axe");
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{axe, 1});
        inventory.setSlot(Inventory.MAIN_FIRST + 1, new int[]{item(ItemClass.COBBLESTONE), 64});
        inventory.setSlot(Inventory.MAIN_FIRST + 2, new int[]{shovel, 1});
        inventory.setSlot(Inventory.MAIN_FIRST + 3, new int[]{item(ItemClass.DIRT), 12});
        inventory.setSlot(Inventory.MAIN_FIRST + 4, new int[]{pickaxe, 1});
        inventory.setSlot(Inventory.MAIN_FIRST + 5, new int[]{sword, 1});
        inventory.setSlot(Inventory.MAIN_FIRST + 6, new int[]{DiggerTest.item("bow"), 1});
        inventory.setSlot(Inventory.HOTBAR_FIRST + Hotbar.BOW, new int[]{DiggerTest.item("stone_hoe"), 1}); // a quick tool where the bow goes

        int swaps = 0;
        for (; swaps < 20; swaps++) {
            Optional<Hotbar.Swap> swap = Hotbar.next(inventory);
            if (swap.isEmpty()) {
                break;
            }
            int a = swap.get().slot(), b = Inventory.HOTBAR_FIRST + swap.get().hotbar();
            int[] at = inventory.itemAt(a) < 0 ? null : new int[]{inventory.itemAt(a), inventory.countAt(a)};
            int[] to = inventory.itemAt(b) < 0 ? null : new int[]{inventory.itemAt(b), inventory.countAt(b)};
            inventory.setSlot(a, to);
            inventory.setSlot(b, at);
        }

        assertTrue(swaps < 20, "the layout settles");
        assertEquals(sword, inventory.itemAt(Inventory.HOTBAR_FIRST + Hotbar.WEAPON));
        assertEquals(pickaxe, inventory.itemAt(Inventory.HOTBAR_FIRST + Hotbar.PICKAXE));
        assertEquals(shovel, inventory.itemAt(Inventory.HOTBAR_FIRST + Hotbar.SHOVEL));
        assertEquals(axe, inventory.itemAt(Inventory.HOTBAR_FIRST + Hotbar.AXE));
        assertEquals(DiggerTest.item("bow"), inventory.itemAt(Inventory.HOTBAR_FIRST + Hotbar.BOW), "the bow fifth (operator, 2026-11-22)");
        assertEquals(item(ItemClass.DIRT), inventory.itemAt(Inventory.HOTBAR_FIRST + Hotbar.BLOCKS), "dirt before cobblestone");
    }

    /** With no sword, the axe is the weapon and stays in the weapon's slot: the axe's slot doesn't take it, back and forth. */
    @Test
    void anAxeThatIsTheWeaponStaysInTheWeaponsSlot() {
        Inventory inventory = new Inventory();
        int axe = DiggerTest.item("stone_axe");
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{axe, 1});

        Hotbar.Swap first = Hotbar.next(inventory).orElseThrow();
        inventory.setSlot(first.slot(), null);
        inventory.setSlot(Inventory.HOTBAR_FIRST + first.hotbar(), new int[]{axe, 1});

        assertEquals(Hotbar.WEAPON, first.hotbar());
        assertEquals(Optional.empty(), Hotbar.next(inventory), "kept there");
    }

    @Test
    void theHotbarIsLaidOutSwordPickaxeFoodTorchesAndNothingElse() {
        Inventory inventory = new Inventory();
        int sword = IntStream.range(0, 4096).filter(id -> ItemClassRegistry.meleeRank(id).isPresent()).findFirst().orElseThrow();
        int pickaxe = IntStream.range(0, 4096).filter(id -> ItemClassRegistry.miningTier(id).isPresent()).findFirst().orElseThrow();
        int emerald = IntStream.range(1, 4096).filter(id -> ItemClassRegistry.classOf(id).isEmpty()).findFirst().orElseThrow();
        inventory.setSlot(Inventory.HOTBAR_FIRST, new int[]{item(ItemClass.TORCH), 16});
        inventory.setSlot(Inventory.HOTBAR_FIRST + 3, new int[]{emerald, 1});
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{sword, 1});
        inventory.setSlot(Inventory.MAIN_FIRST + 1, new int[]{pickaxe, 1});
        inventory.setSlot(Inventory.MAIN_FIRST + 2, new int[]{item(ItemClass.FOOD), 8});

        for (int i = 0; i < 10; i++) {
            Optional<Hotbar.Swap> swap = Hotbar.next(inventory);
            if (swap.isEmpty()) {
                break;
            }
            int a = swap.get().slot(), b = Inventory.HOTBAR_FIRST + swap.get().hotbar();
            int[] at = inventory.itemAt(a) < 0 ? null : new int[]{inventory.itemAt(a), inventory.countAt(a)};
            int[] to = inventory.itemAt(b) < 0 ? null : new int[]{inventory.itemAt(b), inventory.countAt(b)};
            inventory.setSlot(a, to);
            inventory.setSlot(b, at);
        }

        assertEquals(sword, inventory.itemAt(Inventory.HOTBAR_FIRST + Hotbar.WEAPON));
        assertEquals(pickaxe, inventory.itemAt(Inventory.HOTBAR_FIRST + Hotbar.PICKAXE));
        assertEquals(item(ItemClass.FOOD), inventory.itemAt(Inventory.HOTBAR_FIRST + Hotbar.FOOD));
        assertEquals(item(ItemClass.TORCH), inventory.itemAt(Inventory.HOTBAR_FIRST + Hotbar.TORCHES));
        assertTrue(IntStream.rangeClosed(2, 6).noneMatch(h -> inventory.itemAt(Inventory.HOTBAR_FIRST + h) == emerald), "the emerald in the pack");
        assertEquals(Optional.empty(), Hotbar.next(inventory), "kept: nothing more to swap");
    }

    @Test
    void whatItThrewAndPickedBackUpIsntThrownAgainForAWhile() {
        Inventory inventory = new Inventory();
        for (int slot = Inventory.MAIN_FIRST; slot <= Inventory.HOTBAR_LAST; slot++) {
            inventory.setSlot(slot, new int[]{item(ItemClass.TORCH), 16});
        }
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{JUNK, 3});
        java.util.List<Integer> throws_ = new java.util.ArrayList<>();
        io.github.jayessdeesea.minecraft.protocol.PlaySession session = FakeSession.proxy(
                        (proxy, method, args) -> {
                            if (method.getName().equals("throwStack")) {
                                int slot = (Integer) args[2];
                                throws_.add(slot);
                                int[] stack = {inventory.itemAt(slot), inventory.countAt(slot)};
                                inventory.setSlot(slot, null);
                                inventory.contentsAnswered(); // thrown: its answer confirms it
                                inventory.setSlot(slot, stack); // and picked straight back up: the pack as it was
                            }
                            return method.getName().equals("clicksSent") ? throws_.size() : null;
                        });
        Pack pack = new Pack("Carol", session, inventory, new Timings.Kept(Hands.Routine.RATIONS));

        for (int tick = 0; tick < 2000; tick++) {
            pack.tick(true);
        }

        assertEquals(1, throws_.size(), "thrown once in 100 s, not every time it came back");
    }

    /**
     * A pack's clicks, by the tick each was sent: what the fake server was sent, the test answering as it chooses. Every
     * click here is the inventory's own (window 0), counted as the session counts them.
     */
    private static final class Clicks {
        final List<String> sent = new ArrayList<>();
        int tick;

        io.github.jayessdeesea.minecraft.protocol.PlaySession session() {
            return FakeSession.proxy((proxy, method, args) -> {
                if (method.getName().equals("swapWithHotbar") || method.getName().equals("throwStack") || method.getName().equals("click")) {
                    sent.add(tick + " " + method.getName() + " " + args[2]);
                }
                return method.getName().equals("clicksSent") ? sent.size() : null;
            });
        }

        long of(String method) {
            return sent.stream().filter(s -> s.contains(" " + method + " ")).count();
        }
    }

    /** A sword and a pickaxe in the pack: two swaps to make, the sword's first. */
    private static Inventory twoToSwap() {
        Inventory inventory = new Inventory();
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{DiggerTest.item("stone_sword"), 1});
        inventory.setSlot(Inventory.MAIN_FIRST + 1, new int[]{DiggerTest.item("stone_pickaxe"), 1});
        return inventory;
    }

    /** The server's answer to the sword's swap: the sword in the weapon's slot, then the full Contents counted. */
    private static void swapped(Inventory inventory) {
        inventory.setSlot(Inventory.HOTBAR_FIRST + Hotbar.WEAPON, new int[]{inventory.itemAt(Inventory.MAIN_FIRST), 1});
        inventory.setSlot(Inventory.MAIN_FIRST, null);
        inventory.contentsAnswered();
    }

    private static void tickTo(Pack pack, Clicks clicks, int last) {
        while (clicks.tick < last) {
            clicks.tick++;
            pack.tick(true);
        }
    }

    /**
     * A swap is done when the server's inventory shows it, never after a wait (backlog/confirmed-acts.md, G3): answered
     * by the next tick, it is a confirmed step row of 1 tick, and the next swap goes on the tick after.
     */
    @Test
    void aSwapConfirmedIsTimedAndTheNextGoesOnTheTickAfter() {
        Inventory inventory = twoToSwap();
        Clicks clicks = new Clicks();
        Timings.Kept timings = new Timings.Kept(Hands.Routine.RATIONS);
        Pack pack = new Pack("Alice", clicks.session(), inventory, timings);

        tickTo(pack, clicks, 1);
        swapped(inventory);
        tickTo(pack, clicks, 3);

        assertEquals(List.of("1 swapWithHotbar " + Inventory.MAIN_FIRST, "3 swapWithHotbar " + (Inventory.MAIN_FIRST + 1)), clicks.sent);
        assertEquals(List.of(new Timed("RATIONS", "swap", "slot", 3, 1, Timed.Outcome.CONFIRMED)), timings.takeTimings());
    }

    /** A swap the server's inventory came back without is refused at once, timed, and not sent again at once. */
    @Test
    void aSwapRefusedFailsAtOnceAndIsntSentAgainAtOnce() {
        Inventory inventory = twoToSwap();
        Clicks clicks = new Clicks();
        Timings.Kept timings = new Timings.Kept(Hands.Routine.RATIONS);
        Pack pack = new Pack("Alice", clicks.session(), inventory, timings);

        tickTo(pack, clicks, 1);
        inventory.contentsAnswered(); // a full Contents, the sword where it was
        tickTo(pack, clicks, 40);

        assertEquals(List.of("1 swapWithHotbar " + Inventory.MAIN_FIRST), clicks.sent, "not the same swap again at once");
        assertEquals(List.of(new Timed("RATIONS", "swap", "slot", 3, 1, Timed.Outcome.REFUSED)), timings.takeTimings());
    }

    /** A swap answered 5 ticks on is waited for, sent once, and confirmed late: an overrun of its 3 expected. */
    @Test
    void aSwapAnsweredLateIsWaitedForAndAnOverrun() {
        Inventory inventory = twoToSwap();
        Clicks clicks = new Clicks();
        Timings.Kept timings = new Timings.Kept(Hands.Routine.RATIONS);
        Pack pack = new Pack("Alice", clicks.session(), inventory, timings);

        tickTo(pack, clicks, 5);
        swapped(inventory);
        tickTo(pack, clicks, 6);

        assertEquals(List.of("1 swapWithHotbar " + Inventory.MAIN_FIRST), clicks.sent);
        List<Timed> timed = timings.takeTimings();
        assertEquals(List.of(new Timed("RATIONS", "swap", "slot", 3, 5, Timed.Outcome.CONFIRMED)), timed);
        assertTrue(timed.getFirst().note().overrun().isPresent(), "5 ticks is over 1.25 x 3");
    }

    /** A swap never answered fails at its deadline - 40 ticks - and isn't sent again at once: never a second swap on a stale inventory. */
    @Test
    void aSwapNeverAnsweredFailsAtItsDeadlineAndIsntSentAgainAtOnce() {
        Inventory inventory = twoToSwap();
        Clicks clicks = new Clicks();
        Timings.Kept timings = new Timings.Kept(Hands.Routine.RATIONS);
        Pack pack = new Pack("Alice", clicks.session(), inventory, timings);

        tickTo(pack, clicks, 79);

        assertEquals(List.of("1 swapWithHotbar " + Inventory.MAIN_FIRST), clicks.sent, "one swap in flight, then held off");
        assertEquals(List.of(new Timed("RATIONS", "swap", "slot", 3, 40, Timed.Outcome.UNANSWERED)), timings.takeTimings());
    }

    /**
     * A merge is three clicks, each answered by a full Contents: the first two, showing the stack picked up and not yet
     * put down, don't refuse it; the stacks merged confirm it.
     */
    @Test
    void aMergeIsConfirmedByTheStacksMergedNotRefusedByItsFirstClicksAnswers() {
        Inventory inventory = new Inventory();
        int dirt = item(ItemClass.DIRT);
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{dirt, 10});
        inventory.setSlot(Inventory.HOTBAR_FIRST + Hotbar.BLOCKS, new int[]{dirt, 20}); // the blocks' slot holds the bigger stack: no swap first
        Clicks clicks = new Clicks();
        Timings.Kept timings = new Timings.Kept(Hands.Routine.RATIONS);
        Pack pack = new Pack("Alice", clicks.session(), inventory, timings);

        tickTo(pack, clicks, 1);
        assertEquals(3, clicks.of("click"), clicks.sent.toString());
        inventory.setSlot(Inventory.MAIN_FIRST, null); // the first click's answer: the 10 on the cursor
        inventory.contentsAnswered();
        tickTo(pack, clicks, 2);
        inventory.setSlot(Inventory.HOTBAR_FIRST + Hotbar.BLOCKS, new int[]{dirt, 30}); // the second's: put onto the 20
        inventory.contentsAnswered();
        inventory.contentsAnswered(); // the third's: nothing left to put back
        tickTo(pack, clicks, 3);

        assertEquals(List.of(new Timed("RATIONS", "merge", "slot", 3, 2, Timed.Outcome.CONFIRMED)), timings.takeTimings());
    }

    /** A pack full of torches but for a little junk: the junk to throw. */
    private static Inventory junkToThrow() {
        Inventory inventory = new Inventory();
        for (int slot = Inventory.MAIN_FIRST; slot <= Inventory.HOTBAR_LAST; slot++) {
            inventory.setSlot(slot, new int[]{item(ItemClass.TORCH), 64});
        }
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{JUNK, 3});
        return inventory;
    }

    /** A stack thrown away counts once the server's inventory shows it gone, never as it is sent. */
    @Test
    void aThrowCountsWhenTheServerShowsItGone() {
        Inventory inventory = junkToThrow();
        Clicks clicks = new Clicks();
        Timings.Kept timings = new Timings.Kept(Hands.Routine.RATIONS);
        Pack pack = new Pack("Alice", clicks.session(), inventory, timings);

        tickTo(pack, clicks, 1);
        long sent = pack.thrown();
        inventory.setSlot(Inventory.MAIN_FIRST, null);
        inventory.contentsAnswered();
        tickTo(pack, clicks, 2);

        assertEquals(List.of("1 throwStack " + Inventory.MAIN_FIRST), clicks.sent);
        assertEquals(0, sent, "not counted as sent");
        assertEquals(1, pack.thrown(), "counted as confirmed");
        assertEquals(List.of(new Timed("RATIONS", "throw", "slot", 3, 1, Timed.Outcome.CONFIRMED)), timings.takeTimings());
    }

    /** A throw the server's inventory came back without is refused, never counted. */
    @Test
    void aThrowRefusedIsntCounted() {
        Inventory inventory = junkToThrow();
        Clicks clicks = new Clicks();
        Timings.Kept timings = new Timings.Kept(Hands.Routine.RATIONS);
        Pack pack = new Pack("Alice", clicks.session(), inventory, timings);

        tickTo(pack, clicks, 1);
        inventory.contentsAnswered();
        tickTo(pack, clicks, 2);

        assertEquals(0, pack.thrown());
        assertEquals(List.of(new Timed("RATIONS", "throw", "slot", 3, 1, Timed.Outcome.REFUSED)), timings.takeTimings());
    }

    /**
     * A swap of one stack of an item onto another of the same - 64 dirt into the blocks' slot over 20 - shows nothing new
     * till the server answers: it waits for its own Contents, never confirmed by the slot it already looked like, nor
     * sent again on the stale inventory to swap the stacks back.
     */
    @Test
    void aSameItemSwapWaitsForItsOwnContents() {
        Inventory inventory = new Inventory();
        int dirt = item(ItemClass.DIRT);
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{dirt, 64});
        inventory.setSlot(Inventory.HOTBAR_FIRST + Hotbar.BLOCKS, new int[]{dirt, 20});
        Clicks clicks = new Clicks();
        Timings.Kept timings = new Timings.Kept(Hands.Routine.RATIONS);
        Pack pack = new Pack("Alice", clicks.session(), inventory, timings);

        tickTo(pack, clicks, 5);
        assertEquals(List.of(), timings.takeTimings(), "nothing decided before its answer");
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{dirt, 20});
        inventory.setSlot(Inventory.HOTBAR_FIRST + Hotbar.BLOCKS, new int[]{dirt, 64});
        inventory.contentsAnswered();
        tickTo(pack, clicks, 6);

        assertEquals(List.of("1 swapWithHotbar " + Inventory.MAIN_FIRST), clicks.sent);
        assertEquals(List.of(new Timed("RATIONS", "swap", "slot", 3, 5, Timed.Outcome.CONFIRMED)), timings.takeTimings());
    }

    /** A merge into one stack holds after its second click's answer, and is still decided only at its third's. */
    @Test
    void aOneStackMergeIsntDecidedBeforeItsThirdClicksAnswer() {
        Inventory inventory = new Inventory();
        int dirt = item(ItemClass.DIRT);
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{dirt, 10});
        inventory.setSlot(Inventory.HOTBAR_FIRST + Hotbar.BLOCKS, new int[]{dirt, 20});
        Clicks clicks = new Clicks();
        Timings.Kept timings = new Timings.Kept(Hands.Routine.RATIONS);
        Pack pack = new Pack("Alice", clicks.session(), inventory, timings);

        tickTo(pack, clicks, 1);
        inventory.setSlot(Inventory.MAIN_FIRST, null); // the first click's answer
        inventory.contentsAnswered();
        inventory.setSlot(Inventory.HOTBAR_FIRST + Hotbar.BLOCKS, new int[]{dirt, 30}); // the second's: merged
        inventory.contentsAnswered();
        tickTo(pack, clicks, 3);
        assertEquals(List.of(), timings.takeTimings(), "the third click not yet answered");
        inventory.contentsAnswered(); // the third's
        tickTo(pack, clicks, 4);

        assertEquals(List.of(new Timed("RATIONS", "merge", "slot", 3, 3, Timed.Outcome.CONFIRMED)), timings.takeTimings());
    }

    /** A throw's slot going down by a Set Slot - something else used from it - before its Contents doesn't confirm it. */
    @Test
    void aThrowIsntConfirmedByASetSlotBeforeItsContents() {
        Inventory inventory = junkToThrow();
        Clicks clicks = new Clicks();
        Timings.Kept timings = new Timings.Kept(Hands.Routine.RATIONS);
        Pack pack = new Pack("Alice", clicks.session(), inventory, timings);

        tickTo(pack, clicks, 1);
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{JUNK, 2}); // a Set Slot, no Contents
        tickTo(pack, clicks, 3);
        assertEquals(0, pack.thrown(), "not on a Set Slot");
        inventory.setSlot(Inventory.MAIN_FIRST, null);
        inventory.contentsAnswered();
        tickTo(pack, clicks, 4);

        assertEquals(1, pack.thrown());
        assertEquals(List.of(new Timed("RATIONS", "throw", "slot", 3, 3, Timed.Outcome.CONFIRMED)), timings.takeTimings());
    }

    private static final io.github.jayessdeesea.minecraft.command.Position SENT_FROM = new io.github.jayessdeesea.minecraft.command.Position(3.5, 64, -2.5);

    /** Its pack shed where the thrown stack lies: ticked, the first tick, from {@link #SENT_FROM}, marked there; then from elsewhere. */
    private static void tickMarking(Pack pack, Clicks clicks, int last) {
        while (clicks.tick < last) {
            clicks.tick++;
            pack.tick(true, Pack.FULL_AT, java.util.Map.of(), Optional.of(clicks.tick == 1 ? SENT_FROM
                    : new io.github.jayessdeesea.minecraft.command.Position(40.5, 64, 40.5)));
        }
    }

    /**
     * A throw marks the ground it was sent from as it is sent - where the stack lies, whatever the answer, so nobody fetches
     * it back meanwhile - and counts once confirmed.
     */
    @Test
    void aThrowIsMarkedWhereItWasSentAsItIsSent() {
        Inventory inventory = junkToThrow();
        Clicks clicks = new Clicks();
        Pack pack = new Pack("Alice", clicks.session(), inventory, new Timings.Kept(Hands.Routine.RATIONS));

        tickMarking(pack, clicks, 1);
        assertEquals(List.of(SENT_FROM), pack.takeMarked(), "as it is sent");
        inventory.setSlot(Inventory.MAIN_FIRST, null);
        inventory.contentsAnswered();
        tickMarking(pack, clicks, 2);

        assertEquals(List.of(), pack.takeMarked(), "once only");
        assertEquals(1, pack.thrown());
    }

    /**
     * A throw refused lies nowhere: not counted, and its stack not taken for one picked back up - after the hold-off it may
     * be thrown again, not passed over for five minutes.
     */
    @Test
    void aRefusedThrowIsntCountedNorTakenForPickedBackUp() {
        Inventory inventory = junkToThrow();
        Clicks clicks = new Clicks();
        Pack pack = new Pack("Alice", clicks.session(), inventory, new Timings.Kept(Hands.Routine.RATIONS));

        tickTo(pack, clicks, 1);
        inventory.contentsAnswered(); // the stack where it was
        tickTo(pack, clicks, 50);

        assertEquals(0, pack.thrown());
        assertEquals(2, clicks.of("throwStack"), "thrown again after the hold-off: " + clicks.sent);
    }

    /** A throw never answered may lie on the ground: it is marked where it was sent from, so nobody fetches it, and not counted. */
    @Test
    void anUnansweredThrowIsMarkedButNotCounted() {
        Inventory inventory = junkToThrow();
        Clicks clicks = new Clicks();
        Pack pack = new Pack("Alice", clicks.session(), inventory, new Timings.Kept(Hands.Routine.RATIONS));

        tickMarking(pack, clicks, 41);

        assertEquals(List.of(SENT_FROM), pack.takeMarked());
        assertEquals(0, pack.thrown());
    }

    /** With a window open its swap would be dropped unanswered: nothing is sent till it closes, then the swap goes. */
    @Test
    void aPackSendsNothingWithAWindowOpen() {
        Inventory inventory = twoToSwap();
        boolean[] clickable = {false};
        List<String> sent = new ArrayList<>();
        io.github.jayessdeesea.minecraft.protocol.PlaySession session = FakeSession.proxy((proxy, method, args) -> switch (method.getName()) {
            case "inventoryClickable" -> clickable[0];
            case "swapWithHotbar" -> {
                if (!clickable[0]) {
                    throw new IllegalStateException("a window is open");
                }
                sent.add("swap");
                yield null;
            }
            case "clicksSent" -> sent.size();
            default -> null;
        });
        Pack pack = new Pack("Alice", session, inventory, new Timings.Kept(Hands.Routine.RATIONS));

        for (int tick = 0; tick < 5; tick++) {
            pack.tick(true);
        }
        assertEquals(List.of(), sent);
        clickable[0] = true;
        pack.tick(true);

        assertEquals(List.of("swap"), sent);
    }

    /**
     * A merge's onto stack a block short at its third click's answer - one placed on the route meanwhile - merged all the
     * same: confirmed, since the two are no longer both part-stacks.
     */
    @Test
    void aMergeWhoseStackLostABlockToARoutePlacementIsConfirmed() {
        Inventory inventory = new Inventory();
        int dirt = item(ItemClass.DIRT);
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{dirt, 10});
        inventory.setSlot(Inventory.HOTBAR_FIRST + Hotbar.BLOCKS, new int[]{dirt, 20});
        Clicks clicks = new Clicks();
        Timings.Kept timings = new Timings.Kept(Hands.Routine.RATIONS);
        Pack pack = new Pack("Alice", clicks.session(), inventory, timings);

        tickTo(pack, clicks, 1);
        inventory.setSlot(Inventory.MAIN_FIRST, null);
        inventory.contentsAnswered();
        inventory.setSlot(Inventory.HOTBAR_FIRST + Hotbar.BLOCKS, new int[]{dirt, 30});
        inventory.contentsAnswered();
        inventory.setSlot(Inventory.HOTBAR_FIRST + Hotbar.BLOCKS, new int[]{dirt, 29}); // a block placed on the route
        inventory.contentsAnswered();
        tickTo(pack, clicks, 2);

        assertEquals(List.of(new Timed("RATIONS", "merge", "slot", 3, 1, Timed.Outcome.CONFIRMED)), timings.takeTimings());
    }

    /** A throw decided on its own answer: its slot emptied there, though a later click's since filled it again. */
    @Test
    void aThrowIsConfirmedOnItsOwnAnswerThoughALaterClickRefilledTheSlot() {
        Inventory inventory = junkToThrow();
        Clicks clicks = new Clicks();
        Timings.Kept timings = new Timings.Kept(Hands.Routine.RATIONS);
        Pack pack = new Pack("Alice", clicks.session(), inventory, timings);

        tickTo(pack, clicks, 1);
        inventory.setSlot(Inventory.MAIN_FIRST, null);
        inventory.contentsAnswered(); // its own answer
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{JUNK, 3});
        inventory.contentsAnswered(); // another routine's click's, since
        tickTo(pack, clicks, 2);

        assertEquals(1, pack.thrown());
        assertEquals(List.of(new Timed("RATIONS", "throw", "slot", 3, 1, Timed.Outcome.CONFIRMED)), timings.takeTimings());
    }

    /** A merge whose first click the session refused tried nothing: not barred as tried, it goes on a later tick. */
    @Test
    void aMergeWhoseFirstClickThrewIsntBarred() {
        Inventory inventory = new Inventory();
        int dirt = item(ItemClass.DIRT);
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{dirt, 10});
        inventory.setSlot(Inventory.HOTBAR_FIRST + Hotbar.BLOCKS, new int[]{dirt, 20});
        boolean[] refuse = {true};
        List<String> sent = new ArrayList<>();
        io.github.jayessdeesea.minecraft.protocol.PlaySession session = FakeSession.proxy((proxy, method, args) -> switch (method.getName()) {
            case "click" -> {
                if (refuse[0]) {
                    refuse[0] = false;
                    throw new IllegalStateException("window 3 is open");
                }
                sent.add("click");
                yield null;
            }
            case "clicksSent" -> sent.size();
            default -> null;
        });
        Pack pack = new Pack("Alice", session, inventory, new Timings.Kept(Hands.Routine.RATIONS));

        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> pack.tick(true));
        for (int tick = 0; tick < 5; tick++) {
            pack.tick(true);
        }

        assertEquals(List.of("click", "click", "click"), sent, "merged on a later tick");
    }

    /**
     * A throw whose click the session refused - a window opened between the check and the click - went nowhere: its stack
     * isn't taken for one thrown and picked back up, and is thrown on a later tick.
     */
    @Test
    void aThrowWhoseClickThrewBarsNothing() {
        Inventory inventory = junkToThrow();
        boolean[] refuse = {true};
        List<String> sent = new ArrayList<>();
        io.github.jayessdeesea.minecraft.protocol.PlaySession session = FakeSession.proxy((proxy, method, args) -> switch (method.getName()) {
            case "throwStack" -> {
                if (refuse[0]) {
                    refuse[0] = false;
                    throw new IllegalStateException("window 3 is open");
                }
                sent.add("throw");
                yield null;
            }
            case "clicksSent" -> sent.size();
            default -> null;
        });
        Pack pack = new Pack("Alice", session, inventory, new Timings.Kept(Hands.Routine.RATIONS));

        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> pack.tick(true));
        for (int tick = 0; tick < 5; tick++) {
            pack.tick(true);
        }

        assertEquals(List.of("throw"), sent, "thrown on a later tick");
    }

    /** An act whose answer is followed by 300 others before it is read - a crafter's grid, a handover - is still decided on its own. */
    @Test
    void anActIsDecidedOnItsOwnAnswerThough300MoreCameBeforeItWasRead() {
        Inventory inventory = junkToThrow();
        Clicks clicks = new Clicks();
        Timings.Kept timings = new Timings.Kept(Hands.Routine.RATIONS);
        Pack pack = new Pack("Alice", clicks.session(), inventory, timings);

        tickTo(pack, clicks, 1);
        inventory.setSlot(Inventory.MAIN_FIRST, null);
        inventory.contentsAnswered(); // its own
        for (int other = 0; other < 300; other++) {
            inventory.contentsAnswered(); // other routines' clicks, in the same tick
        }
        tickTo(pack, clicks, 2);

        assertEquals(List.of(new Timed("RATIONS", "throw", "slot", 3, 1, Timed.Outcome.CONFIRMED)), timings.takeTimings());
    }
}
