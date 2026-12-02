package io.github.jayessdeesea.minecraft.bot.supply;

import io.github.jayessdeesea.minecraft.bot.FakeAcks;
import io.github.jayessdeesea.minecraft.bot.script.Timed;
import io.github.jayessdeesea.minecraft.bot.Hands;
import io.github.jayessdeesea.minecraft.bot.script.Timings;
import io.github.jayessdeesea.minecraft.bot.FakeSession;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.bot.world.TrackedEntity;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Against a fake server that answers as the real one does: it breaks a block only once its full
 * break time has passed, and says so - the block's update, then the acknowledgement ({@link FakeAcks}) - and resends the
 * inventory after a swap, a tick later.
 */
class BreacherTest {

    private static final List<BlockPos> CELLS = List.of(new BlockPos(2, 64, 0), new BlockPos(2, 65, 0));

    private final Set<BlockPos> wall = new HashSet<>(CELLS);
    private final WorldView world = new WorldView() {
        @Override
        public boolean isSolid(int x, int y, int z) {
            return wall.contains(new BlockPos(x, y, z));
        }

        @Override
        public boolean isHazard(int x, int y, int z) {
            return false;
        }

        @Override
        public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
            return List.of();
        }
    };
    private final Inventory inventory = new Inventory();
    private final List<String> calls = new ArrayList<>();
    private final List<Runnable> answers = new ArrayList<>();
    private int digStarted;
    private int tick;
    private boolean unbreakable;
    private final FakeAcks acks = new FakeAcks();
    /** The tick the last finish was sent. */
    private int finishedAt;
    private final PlaySession session = FakeSession.acknowledging((proxy, method, args) -> {
                BlockPos cell = args != null && args.length == 3 ? new BlockPos((int) args[0], (int) args[1], (int) args[2]) : null;
                switch (method.getName()) {
                    case "acknowledged" -> {
                        return acks.acked();
                    }
                    case "startDigging" -> {
                        calls.add("start " + cell);
                        digStarted = tick;
                        return acks.sendAtOnce(() -> {
                        });
                    }
                    case "finishDigging" -> {
                        boolean pickaxe = ItemClassRegistry.classOf(inventory.itemAt(Inventory.HOTBAR_FIRST + inventory.heldHotbarSlot()))
                                .equals(Optional.of(ItemClass.PICKAXE));
                        calls.add("finish " + cell);
                        finishedAt = tick;
                        return acks.send(!unbreakable && tick - digStarted >= (pickaxe ? 30 : 200) ? () -> wall.remove(cell) : () -> {
                        });
                    }
                    case "swapWithHotbar" -> {
                        int slot = (int) args[2];
                        int hotbar = Inventory.HOTBAR_FIRST + (int) args[3];
                        int[] moving = {inventory.itemAt(slot), inventory.countAt(slot)};
                        answers.add(() -> {
                            inventory.setSlot(slot, null);
                            inventory.setSlot(hotbar, moving);
                        });
                        calls.add("swap " + slot + " to hotbar " + args[3]);
                    }
                    case "selectHotbarSlot" -> calls.add("select " + args[0]);
                    default -> throw new AssertionError("unexpected " + method.getName());
                }
                return null;
            });

    private boolean run(Breacher doorway, int ticks) {
        boolean open = false;
        for (int i = 0; i < ticks && !open; i++, tick++) {
            acks.tick();
            answers.forEach(Runnable::run);
            answers.clear();
            open = doorway.tick(world, CELLS);
        }
        return open;
    }

    @Test
    void bareHandedItBreaksBothBlocksOfTheDoorway() {
        Breacher doorway = new Breacher("Alice", session, inventory, new Timings.Kept(Hands.Routine.DOORWAY));

        assertTrue(run(doorway, 1000));
        assertEquals(List.of("start " + CELLS.get(0), "finish " + CELLS.get(0), "start " + CELLS.get(1), "finish " + CELLS.get(1)), calls);
    }

    /**
     * The best pickaxe carried is the one taken in hand, not the first found (operator, 2026-11-22: why so little iron?):
     * a spare wooden pickaxe in the pack, the stone one in the hotbar's second slot where the layout keeps it - the stone
     * one is selected, with no swap. An ore dug with too low a pickaxe drops nothing.
     */
    @Test
    void theBestPickaxeCarriedIsTheOneItDigsWith() {
        int wooden = DiggerTest.item("wooden_pickaxe"), stone = DiggerTest.item("stone_pickaxe");
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{wooden, 1});
        inventory.setSlot(Inventory.HOTBAR_FIRST + Hotbar.PICKAXE, new int[]{stone, 1});
        Breacher doorway = new Breacher("Alice", session, inventory, new Timings.Kept(Hands.Routine.DOORWAY));

        assertTrue(run(doorway, 2 * (Breacher.PICKAXE_TICKS + 8)));
        assertEquals("select " + Hotbar.PICKAXE, calls.getFirst(), "the stone pickaxe's slot selected, nothing swapped: " + calls);
        assertTrue(calls.stream().noneMatch(c -> c.startsWith("swap")), "the wooden one left in the pack: " + calls);
    }

    /** Rock is dug with the stone pickaxe though an iron one is carried: the iron one is for what only it takes. */
    @Test
    void anIronPickaxeIsKeptForWhatOnlyItTakes() {
        inventory.setSlot(Inventory.HOTBAR_FIRST + Hotbar.PICKAXE, new int[]{DiggerTest.item("iron_pickaxe"), 1});
        inventory.setSlot(Inventory.HOTBAR_FIRST + Hotbar.SHOVEL, new int[]{DiggerTest.item("stone_pickaxe"), 1});
        Breacher doorway = new Breacher("Alice", session, inventory, new Timings.Kept(Hands.Routine.DOORWAY));

        assertTrue(run(doorway, 2 * (Breacher.PICKAXE_TICKS + 8)));
        assertEquals("select " + Hotbar.SHOVEL, calls.getFirst(), "the stone pickaxe's slot selected for plain rock: " + calls);
    }

    @Test
    void withAPickaxeInThePackItTakesItInHandFirstAndDigsFaster() {
        int pickaxe = IntStream.range(0, 4096).filter(id -> ItemClassRegistry.classOf(id).equals(Optional.of(ItemClass.PICKAXE)))
                .findFirst().orElseThrow();
        inventory.setSlot(20, new int[]{pickaxe, 1});
        Breacher doorway = new Breacher("Alice", session, inventory, new Timings.Kept(Hands.Routine.DOORWAY));

        assertTrue(run(doorway, 2 * (Breacher.PICKAXE_TICKS + 8)));
        assertEquals(List.of("swap 20 to hotbar 8", "select 8"), calls.subList(0, 2));
        doorway.stop();
        assertEquals("select 0", calls.getLast(), "the weapon hand back");
    }

    @Test
    void aBlockTheServerWontBreakFailsLoudlyThenPausesBeforeTryingAgain() {
        unbreakable = true;
        Breacher doorway = new Breacher("Alice", session, inventory, new Timings.Kept(Hands.Routine.DOORWAY));

        assertFalse(run(doorway, Breacher.HAND_TICKS + 5)); // refused the tick the finish's answer comes
        assertEquals(List.of("start " + CELLS.get(0), "finish " + CELLS.get(0)), calls);
        assertFalse(run(doorway, Breacher.COOLDOWN_TICKS - 10));
        assertEquals(2, calls.size(), "pausing, not hammering at it");
    }

    /** The tick its first failure is taken, ticking it one at a time for up to {@code ticks}: -1 with none. */
    private int failsAt(Breacher doorway, int ticks) {
        for (int i = 0; i < ticks; i++) {
            run(doorway, 1);
            if (doorway.takeFailure().isPresent()) {
                return tick - 1;
            }
        }
        return -1;
    }

    /** Its digs as the server answered their finishes, each "step expected/took outcome". */
    private static List<String> digs(List<Timed> timed) {
        return timed.stream().filter(t -> t.act().equals("dig")).map(t -> t.step() + " " + t.expectedTicks() + "/" + t.ticks() + " " + t.outcome()).toList();
    }

    /** Each finish answered at once - the block's update, then its acknowledgement - is confirmed and timed: a tick of 3. */
    @Test
    void eachFinishConfirmedByItsAnswerIsTimed() {
        Timings.Kept timings = new Timings.Kept(Hands.Routine.DOORWAY);

        assertTrue(run(new Breacher("Alice", session, inventory, timings), 1000));
        assertEquals(List.of("break " + CELLS.get(0) + " 3/1 CONFIRMED", "break " + CELLS.get(1) + " 3/1 CONFIRMED"), digs(timings.takeTimings()));
    }

    /** A finish acknowledged with the block still there is refused: the run fails the next tick, not at its deadline. */
    @Test
    void aFinishTheServerRefusesFailsTheNextTick() {
        acks.answer(FakeAcks.When.REFUSED);
        Timings.Kept timings = new Timings.Kept(Hands.Routine.DOORWAY);

        int failed = failsAt(new Breacher("Alice", session, inventory, timings), 1000);

        assertEquals(finishedAt + 1, failed, "failed the tick after the finish at " + finishedAt);
        assertEquals(List.of("break " + CELLS.get(0) + " 3/1 REFUSED"), digs(timings.takeTimings()));
    }

    /** A finish answered 5 ticks late is confirmed, the doorway opened slower, and is an overrun of the 3 expected. */
    @Test
    void aFinishAnsweredLateIsConfirmedAndAnOverrun() {
        acks.answer(FakeAcks.When.LATE, 5);
        Timings.Kept timings = new Timings.Kept(Hands.Routine.DOORWAY);

        assertTrue(run(new Breacher("Alice", session, inventory, timings), 1000));
        List<Timed> timed = timings.takeTimings();
        assertEquals(List.of("break " + CELLS.get(0) + " 3/5 CONFIRMED", "break " + CELLS.get(1) + " 3/5 CONFIRMED"), digs(timed));
        assertTrue(timed.stream().filter(t -> t.act().equals("dig")).allMatch(t -> t.note().overrun().isPresent()), "5 ticks is over 1.25 x 3");
    }

    /** A finish never answered fails the run at its deadline, 40 ticks from the finish, and is timed unanswered. */
    @Test
    void aFinishNeverAnsweredFailsAtItsDeadline() {
        acks.answer(FakeAcks.When.NEVER);
        Timings.Kept timings = new Timings.Kept(Hands.Routine.DOORWAY);

        int failed = failsAt(new Breacher("Alice", session, inventory, timings), 1000);

        assertEquals(finishedAt + 40, failed, "failed at the deadline from the finish at " + finishedAt);
        assertEquals(List.of("break " + CELLS.get(0) + " 3/40 UNANSWERED"), digs(timings.takeTimings()));
    }
}
