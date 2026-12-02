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
import io.github.jayessdeesea.minecraft.bot.world.Workstation;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.protocol.BlockFace;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuilderTest {

    /** Flat ground at y=63: the soldier stands at y=64. */
    private final Set<BlockPos> solid = new HashSet<>();
    private final WorldView world = new WorldView() {
        @Override
        public boolean isSolid(int x, int y, int z) {
            return y <= 63 || solid.contains(new BlockPos(x, y, z));
        }

        @Override
        public boolean isHazard(int x, int y, int z) {
            return false;
        }

        @Override
        public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
            return List.of();
        }

        @Override
        public List<Position> bodiesNear(Position center, double radius) {
            return bodies;
        }

        @Override
        public boolean isTorch(int x, int y, int z) {
            return torches.contains(new BlockPos(x, y, z));
        }
    };
    /** Cells holding a torch: broken at a touch. */
    private final Set<BlockPos> torches = new HashSet<>();
    /** Who else is standing about: the server won't place a block into one. */
    private final List<Position> bodies = new ArrayList<>();
    private final List<String> calls = new ArrayList<>();
    /** What the server sends next tick: it answers a placement or a swap a tick after it's asked. */
    private final List<Runnable> answers = new ArrayList<>();
    /** Cells holding something not solid that a block can't replace until it's broken. */
    private final Set<BlockPos> flowers = new HashSet<>();
    /** Whether the server lets a placement land. */
    private boolean placementsLand = true;
    /** The test's tick, counted as each runs, and the first a placement lands at: before it, one is refused - its cell held. */
    private int now;
    private int landsFrom;
    /** The ticks each placement was sent at. */
    private final List<Integer> placedAt = new ArrayList<>();
    private boolean swapsUnanswered;
    /** The soldier's inventory, which the fake server swaps items in as the real one would. */
    private final Inventory inventory = armedWithCobblestone();
    /** Its block acts' answers: the block's update, then the acknowledgement, a tick after the act unless a test says. */
    private final FakeAcks acks = new FakeAcks();
    private final PlaySession session = FakeSession.acknowledging((proxy, method, args) -> {
                switch (method.getName()) {
                    case "acknowledged" -> {
                        return acks.acked();
                    }
                    case "useBlockFace" -> {
                        BlockFace face = (BlockFace) args[3];
                        BlockPos placed = new BlockPos((int) args[0] + face.dx, (int) args[1] + face.dy, (int) args[2] + face.dz);
                        calls.add("place " + placed);
                        placedAt.add(now);
                        return acks.send(placementsLand && now >= landsFrom && !flowers.contains(placed) ? () -> solid.add(placed) : () -> {
                        });
                    }
                    case "swapWithHotbar" -> {
                        int slot = (int) args[2];
                        int hotbar = Inventory.HOTBAR_FIRST + (int) args[3];
                        int[] moving = stack(inventory, slot);
                        int[] staying = stack(inventory, hotbar);
                        answers.add(() -> {
                            if (swapsUnanswered) {
                                return;
                            }
                            inventory.setSlot(slot, staying);
                            inventory.setSlot(hotbar, moving);
                        });
                        calls.add("swap " + slot + " to hotbar " + args[3]);
                    }
                    case "selectHotbarSlot" -> calls.add("select " + args[0]);
                    case "startDigging" -> {
                        flowers.remove(new BlockPos((int) args[0], (int) args[1], (int) args[2]));
                        torches.remove(new BlockPos((int) args[0], (int) args[1], (int) args[2]));
                        return acks.sendAtOnce(() -> {
                        });
                    }
                    case "finishDigging" -> {
                        calls.add("dig " + new BlockPos((int) args[0], (int) args[1], (int) args[2]));
                        return acks.sendAtOnce(() -> {
                        });
                    }
                    default -> throw new AssertionError("unexpected " + method.getName());
                }
                return null;
            });

    private static int itemOf(ItemClass itemClass) {
        return IntStream.range(0, 4096).filter(id -> ItemClassRegistry.classOf(id).equals(Optional.of(itemClass))).findFirst().orElseThrow();
    }

    private static int[] stack(Inventory inventory, int slot) {
        return inventory.itemAt(slot) < 0 ? null : new int[]{inventory.itemAt(slot), inventory.countAt(slot)};
    }

    private static Inventory armedWithCobblestone() {
        Inventory inventory = new Inventory();
        inventory.setSlot(Inventory.HOTBAR_FIRST, new int[]{itemOf(ItemClass.WEAPON), 1});
        inventory.setSlot(20, new int[]{itemOf(ItemClass.COBBLESTONE), 32});
        return inventory;
    }

    private Builder.Progress run(Builder builder, Position soldier, List<BlockPos> plan, int ticks) {
        Builder.Progress progress = null;
        for (int i = 0; i < ticks; i++) {
            now++;
            acks.tick();
            answers.forEach(Runnable::run);
            answers.clear();
            progress = builder.tick(soldier, world, plan);
            if (!(progress instanceof Builder.Progress.Working)) {
                return progress;
            }
        }
        return progress;
    }

    @Test
    void buildsAWallBesideItFromCobblestoneThenTakesItsSwordBack() {
        Builder builder = new Builder("Alice", session, inventory, new Timings.Kept(Hands.Routine.BUILDER));
        List<BlockPos> wall = List.of(new BlockPos(2, 64, 0), new BlockPos(2, 65, 0), new BlockPos(2, 64, 1));

        Builder.Progress progress = run(builder, new Position(0.5, 64, 0.5), wall, 100);

        assertInstanceOf(Builder.Progress.Done.class, progress);
        assertEquals(List.of("swap 20 to hotbar 8", "select 8",
                "place BlockPos[x=2, y=64, z=0]", "place BlockPos[x=2, y=65, z=0]", "place BlockPos[x=2, y=64, z=1]",
                "select 0"), calls);
        assertEquals(0, inventory.heldHotbarSlot());
    }

    @Test
    void aHotbarFullOfFoodAndTorchesTakesTheBlocksInPlaceOfTheLast() {
        for (int hotbar = 1; hotbar <= 8; hotbar++) {
            ItemClass kind = hotbar % 3 == 0 ? ItemClass.FOOD : hotbar % 3 == 1 ? ItemClass.TORCH : ItemClass.SEEDS;
            inventory.setSlot(Inventory.HOTBAR_FIRST + hotbar, new int[]{itemOf(kind), 4});
        }
        Builder builder = new Builder("Alice", session, inventory, new Timings.Kept(Hands.Routine.BUILDER));

        Builder.Progress progress = run(builder, new Position(0.5, 64, 0.5), List.of(new BlockPos(2, 64, 0)), 100);

        assertInstanceOf(Builder.Progress.Done.class, progress);
        assertEquals(List.of("swap 20 to hotbar 8", "select 8", "place BlockPos[x=2, y=64, z=0]", "select 0"), calls);
        assertEquals(itemOf(ItemClass.WEAPON), inventory.itemAt(Inventory.HOTBAR_FIRST), "the sword kept");
    }

    @Test
    void aCellSomeoneStandsInIsWaitedOnNotGivenUp() {
        Builder builder = new Builder("Alice", session, inventory, new Timings.Kept(Hands.Routine.BUILDER));
        BlockPos cell = new BlockPos(2, 64, 0);
        bodies.add(new Position(2.5, 64, 0.5)); // a player watching, in the wall's footprint

        Builder.Progress waiting = run(builder, new Position(0.5, 64, 0.5), List.of(cell), 100);
        assertInstanceOf(Builder.Progress.Working.class, waiting, "still waiting, not failed");
        assertEquals(0, calls.stream().filter(c -> c.startsWith("place")).count(), "no try spent on a body");

        bodies.clear();
        assertInstanceOf(Builder.Progress.Done.class, run(builder, new Position(0.5, 64, 0.5), List.of(cell), 100));
    }

    @Test
    void aCellThatWontTakeABlockIsSkippedAfterAFewTries() {
        placementsLand = false;
        Builder builder = new Builder("Alice", session, inventory, new Timings.Kept(Hands.Routine.BUILDER));

        Builder.Progress progress = run(builder, new Position(0.5, 64, 0.5), List.of(new BlockPos(2, 64, 0)), 100);

        assertEquals(new Builder.Progress.Failed("1 cell(s) wouldn't take a block"), progress);
        assertEquals(Builder.ATTEMPTS, calls.stream().filter(c -> c.startsWith("place")).count());
    }

    @Test
    void aBlockIsPutAgainstTheGroundNotAgainstACraftingTable() {
        // Over a hole, the table to the south is the first side found - and clicking it opens it.
        BlockPos cell = new BlockPos(2, 64, 0);
        BlockPos table = new BlockPos(2, 64, 1);
        BlockPos ground = new BlockPos(1, 64, 0);
        WorldView camp = new WorldView() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                BlockPos at = new BlockPos(x, y, z);
                return at.equals(table) || at.equals(ground);
            }

            @Override
            public boolean isHazard(int x, int y, int z) {
                return false;
            }

            @Override
            public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
                return List.of();
            }

            @Override
            public Optional<Workstation> workstation(int x, int y, int z) {
                return new BlockPos(x, y, z).equals(table)
                        ? Optional.of(Workstation.CRAFTING_TABLE) : Optional.empty();
            }
        };

        assertEquals(Optional.of(BlockFace.WEST), Builder.support(camp, cell));
    }

    @Test
    void aFlowerInTheWayIsBrokenAndTheBlockGoesIn() {
        BlockPos cell = new BlockPos(2, 64, 0);
        flowers.add(cell);
        Builder builder = new Builder("Alice", session, inventory, new Timings.Kept(Hands.Routine.BUILDER));

        Builder.Progress progress = run(builder, new Position(0.5, 64, 0.5), List.of(cell), 100);

        assertInstanceOf(Builder.Progress.Done.class, progress);
        assertEquals(List.of("swap 20 to hotbar 8", "select 8", "place " + cell, "dig " + cell, "place " + cell, "select 0"), calls);
    }

    /**
     * A torch standing in a cell of ground to lay is taken up and the block put in (field698: a torch a block under a
     * farm's level read as its cell filled, and the squad stood at it as fillers for hours while nothing was sown).
     */
    @Test
    void aTorchWhereGroundGoesIsTakenUpAndTheBlockPutIn() {
        BlockPos cell = new BlockPos(2, 64, 0);
        torches.add(cell);
        Builder builder = new Builder("Alice", session, inventory, new Timings.Kept(Hands.Routine.BUILDER));

        Builder.Progress progress = run(builder, new Position(0.5, 64, 0.5), List.of(cell), 100);

        assertInstanceOf(Builder.Progress.Done.class, progress);
        assertTrue(solid.contains(cell) && !torches.contains(cell), "the torch out, the block in: " + calls);
        assertTrue(calls.indexOf("dig " + cell) >= 0 && calls.indexOf("dig " + cell) < calls.lastIndexOf("place " + cell), "dug, then placed: " + calls);
    }

    @Test
    void aSwapTheServerNeverAnswersStopsTheBuildingLoudly() {
        swapsUnanswered = true;
        Builder builder = new Builder("Alice", session, inventory, new Timings.Kept(Hands.Routine.BUILDER));

        Builder.Progress progress = run(builder, new Position(0.5, 64, 0.5), List.of(new BlockPos(2, 64, 0)), 100);

        assertInstanceOf(Builder.Progress.Failed.class, progress);
        assertTrue(((Builder.Progress.Failed) progress).why().contains("building material in hand"), progress.toString());
        assertEquals(List.of("swap 20 to hotbar 8", "select 8", "select 0"), calls);
    }

    @Test
    void withNoBlocksItCantBuild() {
        Builder builder = new Builder("Alice", session, new Inventory(), new Timings.Kept(Hands.Routine.BUILDER));

        assertEquals(new Builder.Progress.Failed("no blocks to build with"),
                builder.tick(new Position(0.5, 64, 0.5), world, List.of(new BlockPos(2, 64, 0))));
    }

    @Test
    void outOfReachItWalksToASpotBesideTheCellNotIntoIt() {
        Builder builder = new Builder("Alice", session, inventory, new Timings.Kept(Hands.Routine.BUILDER));
        BlockPos cell = new BlockPos(20, 64, 0);

        builder.tick(new Position(0.5, 64, 0.5), world, List.of(cell));

        Position spot = builder.standAt().orElseThrow();
        assertTrue(Builder.withinReach(spot, cell) && !Builder.overlaps(spot, cell), "stands at " + spot);
    }

    /** Its placements as the server answered them, each "step expected/took outcome". */
    private static List<String> placements(List<Timed> timed) {
        return timed.stream().filter(t -> t.act().equals("place")).map(t -> t.step() + " " + t.expectedTicks() + "/" + t.ticks() + " " + t.outcome()).toList();
    }

    private static final BlockPos CELL = new BlockPos(2, 64, 0);

    /** A placement answered at once - the block's update, then its acknowledgement - is confirmed and timed: a tick of 3. */
    @Test
    void aPlacementConfirmedByItsAnswerIsTimed() {
        Timings.Kept timings = new Timings.Kept(Hands.Routine.BUILDER);

        assertInstanceOf(Builder.Progress.Done.class, run(new Builder("Alice", session, inventory, timings), new Position(0.5, 64, 0.5), List.of(CELL), 100));
        assertEquals(List.of("place a block at " + CELL + " 3/1 CONFIRMED"), placements(timings.takeTimings()));
    }

    /** A placement acknowledged with the cell still empty is refused: the try fails the next tick, and the next waits. */
    @Test
    void aPlacementRefusedFailsItsTryTheNextTick() {
        acks.answer(FakeAcks.When.REFUSED);
        Timings.Kept timings = new Timings.Kept(Hands.Routine.BUILDER);

        run(new Builder("Alice", session, inventory, timings), new Position(0.5, 64, 0.5), List.of(CELL), 5);

        assertEquals(List.of("place a block at " + CELL + " 3/1 REFUSED"), placements(timings.takeTimings()));
        assertEquals(1, calls.stream().filter(c -> c.startsWith("place")).count(), "not tried again at once: " + calls);
    }

    /** A placement answered 5 ticks late is confirmed - the cell built, slower - and an overrun of the 3 expected. */
    @Test
    void aPlacementAnsweredLateIsConfirmedAndAnOverrun() {
        acks.answer(FakeAcks.When.LATE, 5);
        Timings.Kept timings = new Timings.Kept(Hands.Routine.BUILDER);

        assertInstanceOf(Builder.Progress.Done.class, run(new Builder("Alice", session, inventory, timings), new Position(0.5, 64, 0.5), List.of(CELL), 100));
        List<Timed> timed = timings.takeTimings();
        assertEquals(List.of("place a block at " + CELL + " 3/5 CONFIRMED"), placements(timed));
        assertTrue(timed.getFirst().note().overrun().isPresent(), "5 ticks is over 1.25 x 3");
    }

    /** A placement never answered fails its try at the deadline, 40 ticks from the act, and is timed unanswered. */
    @Test
    void aPlacementNeverAnsweredFailsItsTryAtTheDeadline() {
        acks.answer(FakeAcks.When.NEVER);
        Timings.Kept timings = new Timings.Kept(Hands.Routine.BUILDER);

        run(new Builder("Alice", session, inventory, timings), new Position(0.5, 64, 0.5), List.of(CELL), 2 + 40 + 1);

        assertEquals(List.of("place a block at " + CELL + " 3/40 UNANSWERED"), placements(timings.takeTimings()));
        assertEquals(1, calls.stream().filter(c -> c.startsWith("place")).count(), "one try, waited out to its deadline: " + calls);
    }

    /**
     * A placement refused while its cell is held - a body passing through it - is tried again after a wait, and lands:
     * a retry changes something, waiting longer, not the same try at once (AGENTS.md).
     */
    @Test
    void aPlacementRefusedWhileItsCellIsHeldLandsOnTheNextTryAfterAWait() {
        landsFrom = 10;
        Builder builder = new Builder("Alice", session, inventory, new Timings.Kept(Hands.Routine.BUILDER));

        Builder.Progress progress = run(builder, new Position(0.5, 64, 0.5), List.of(CELL), 100);

        assertInstanceOf(Builder.Progress.Done.class, progress, "placed: " + calls);
        assertEquals(2, placedAt.size(), "on the second try: " + placedAt);
    }

    /** A cell refused every time is given up after its tries, each waited for longer than the last - not in a few ticks. */
    @Test
    void aCellRefusedEveryTimeIsGivenUpAfterLongerAndLongerWaits() {
        placementsLand = false;
        Builder builder = new Builder("Alice", session, inventory, new Timings.Kept(Hands.Routine.BUILDER));

        assertEquals(new Builder.Progress.Failed("1 cell(s) wouldn't take a block"), run(builder, new Position(0.5, 64, 0.5), List.of(CELL), 200));
        assertEquals(Builder.ATTEMPTS, placedAt.size(), "its tries: " + placedAt);
        int first = placedAt.get(1) - placedAt.get(0), second = placedAt.get(2) - placedAt.get(1);
        assertTrue(first > 10 && second > first, "waited " + first + " then " + second + " ticks between tries: " + placedAt);
    }

    /** Each wait before a try is twice the last, and squadmates' are out of step: Alice's and Bob's differ. */
    @Test
    void aRetrysWaitDoublesAndIsOutOfStepBetweenSoldiers() {
        assertEquals(Builder.retryWait("Alice", 1) + Builder.RETRY_TICKS, Builder.retryWait("Alice", 2));
        assertEquals(Builder.retryWait("Alice", 2) + 2 * Builder.RETRY_TICKS, Builder.retryWait("Alice", 3));
        assertTrue(Builder.retryWait("Alice", 1) != Builder.retryWait("Bob", 1), "out of step");
    }

    private static final Position BESIDE = new Position(0.5, 64, 0.5);

    /** Runs it until its first try has been refused and its wait begun: the refusal's tick. */
    private int refusedOnce(Builder builder) {
        while (placedAt.isEmpty() || now <= placedAt.getFirst()) {
            run(builder, BESIDE, List.of(CELL), 1);
        }
        return now;
    }

    /** A squadmate's block lands in the cell during the wait: nothing more is sent at it - no dig, no second try. */
    @Test
    void aSquadmatesBlockLandingDuringTheWaitEndsTheCellWithNoMoreTries() {
        placementsLand = false;
        Builder builder = new Builder("Alice", session, inventory, new Timings.Kept(Hands.Routine.BUILDER));
        refusedOnce(builder);
        solid.add(CELL);

        assertInstanceOf(Builder.Progress.Done.class, run(builder, BESIDE, List.of(CELL), 100));
        assertEquals(1, placedAt.size(), "one try: " + calls);
        assertTrue(calls.stream().noneMatch(c -> c.startsWith("dig")), "nothing dug: " + calls);
    }

    /** A torch builder's cell gets a squadmate's torch during the wait: the torch is what it was to put there - kept, not dug. */
    @Test
    void aSquadmatesTorchLandingDuringATorchBuildersWaitIsKept() {
        placementsLand = false;
        inventory.setSlot(21, new int[]{itemOf(ItemClass.TORCH), 16});
        Builder builder = new Builder("Alice", session, inventory, List.of(ItemClass.TORCH), new Timings.Kept(Hands.Routine.BUILDER));
        refusedOnce(builder);
        torches.add(CELL);

        assertInstanceOf(Builder.Progress.Done.class, run(builder, BESIDE, List.of(CELL), 100));
        assertTrue(torches.contains(CELL), "the torch kept: " + calls);
        assertTrue(calls.stream().noneMatch(c -> c.startsWith("dig")), "nothing dug: " + calls);
    }

    /** The same torch landing in a cobblestone builder's cell is in its way: dug, and the block put in (field698's rule). */
    @Test
    void aSquadmatesTorchLandingDuringABlockBuildersWaitIsDugAndTheBlockPutIn() {
        placementsLand = false;
        Builder builder = new Builder("Alice", session, inventory, new Timings.Kept(Hands.Routine.BUILDER));
        refusedOnce(builder);
        torches.add(CELL);
        placementsLand = true;

        assertInstanceOf(Builder.Progress.Done.class, run(builder, BESIDE, List.of(CELL), 100));
        assertTrue(solid.contains(CELL) && !torches.contains(CELL), "the torch dug, the block in: " + calls);
    }

    /**
     * The block taken from the hand during the wait - another routine's rearm - is taken again once the wait is out, and
     * the tries go on: every one sent, the waits growing, none lost to a hand that held no block.
     */
    @Test
    void aBlockTakenFromTheHandDuringTheWaitIsTakenAgainAndTheTriesGoOn() {
        placementsLand = false;
        Builder builder = new Builder("Alice", session, inventory, new Timings.Kept(Hands.Routine.BUILDER));
        refusedOnce(builder);
        inventory.selectHotbar(0); // the sword back in hand

        assertEquals(new Builder.Progress.Failed("1 cell(s) wouldn't take a block"), run(builder, BESIDE, List.of(CELL), 200));
        assertEquals(Builder.ATTEMPTS, placedAt.size(), "every try sent: " + placedAt);
        int first = placedAt.get(1) - placedAt.get(0), second = placedAt.get(2) - placedAt.get(1);
        assertTrue(first <= Builder.retryWait("Alice", 1) + 4 && second > first, "waited " + first + " then " + second + ": " + placedAt);
    }

    /**
     * The block taken from the hand the tick its wait runs out, before the try's act: the try isn't counted and no second
     * wait begins - the block is taken again and the try made; every try is still sent.
     */
    @Test
    void aBlockTakenFromTheHandAsTheWaitEndsIsNotATryAndStartsNoSecondWait() {
        placementsLand = false;
        Builder builder = new Builder("Alice", session, inventory, new Timings.Kept(Hands.Routine.BUILDER));
        int readyAt = refusedOnce(builder) + Builder.retryWait("Alice", 1);
        while (now < readyAt) { // through readyAt: the block in hand, its taking skipped, the try to act next tick
            run(builder, BESIDE, List.of(CELL), 1);
        }
        assertEquals(1, placedAt.size(), "the second try not yet sent");
        inventory.selectHotbar(0);
        run(builder, BESIDE, List.of(CELL), 1); // the try's act: no block in hand

        assertEquals(1, builder.handLosses(), "the block lost before the act, said once");
        assertEquals(1, builder.tries(), "and not counted a try");
        assertEquals(new Builder.Progress.Failed("1 cell(s) wouldn't take a block"), run(builder, BESIDE, List.of(CELL), 200));
        assertEquals(Builder.ATTEMPTS, placedAt.size(), "every try sent: " + placedAt);
        assertTrue(placedAt.get(1) - placedAt.get(0) < 2 * Builder.retryWait("Alice", 1), "one wait, not two: " + placedAt);
    }

    /** The cell filled after it was chosen and before the try's act: nothing is sent at it, and it's done. */
    @Test
    void aCellFilledBeforeTheFirstTrysActIsNotTried() {
        Builder builder = new Builder("Alice", session, inventory, new Timings.Kept(Hands.Routine.BUILDER));
        run(builder, BESIDE, List.of(CELL), 1); // the block being taken in hand
        solid.add(CELL);

        assertInstanceOf(Builder.Progress.Done.class, run(builder, BESIDE, List.of(CELL), 20));
        assertEquals(List.of(), placedAt, "no try: " + calls);
    }

    /**
     * A body steps into the cell after it was found clear and before the try's act: nothing is sent while it's there, no try
     * is counted, and the block goes in once it has left - the server won't place a block into a body.
     */
    @Test
    void aBodyEnteringTheCellBeforeTheActIsWaitedOutWithNoTry() {
        Builder builder = new Builder("Alice", session, inventory, new Timings.Kept(Hands.Routine.BUILDER));
        run(builder, BESIDE, List.of(CELL), 1); // found clear: the block being taken in hand
        bodies.add(new Position(2.5, 64, 0.5)); // a squadmate stepping down into it

        run(builder, BESIDE, List.of(CELL), 10);
        assertEquals(List.of(), placedAt, "nothing sent at a body: " + calls);
        assertEquals(0, builder.tries(), "no try counted");

        bodies.clear();
        int left = now;
        assertInstanceOf(Builder.Progress.Done.class, run(builder, BESIDE, List.of(CELL), 100));
        assertEquals(1, placedAt.size(), "one try: " + calls);
        assertTrue(placedAt.getFirst() > left, "placed after the body left, at " + placedAt + ", left at " + left);
    }

    private static final BlockPos BESIDE_CELL = new BlockPos(2, 64, 1);

    /** A cell filled by a squadmate during its wait, the next cell is tried at once: the wait was the first cell's, not the next's. */
    @Test
    void theNextCellAfterAWaitCutShortIsTriedAtOnce() {
        placementsLand = false;
        Builder builder = new Builder("Alice", session, inventory, new Timings.Kept(Hands.Routine.BUILDER));
        while (placedAt.isEmpty() || now <= placedAt.getFirst()) {
            run(builder, BESIDE, List.of(CELL, BESIDE_CELL), 1);
        }
        solid.add(CELL); // a squadmate's block, mid-wait
        placementsLand = true;
        int filled = now;

        assertInstanceOf(Builder.Progress.Done.class, run(builder, BESIDE, List.of(CELL, BESIDE_CELL), 100));
        assertEquals(2, placedAt.size(), "the first cell's one try, the next's: " + calls);
        assertTrue(placedAt.get(1) - filled <= 3, "the next cell tried at once, not after the first's wait: " + placedAt + ", filled at " + filled);
    }

    /** A try whose act fails with the block in hand - nothing left to build against - is no block lost from the hand. */
    @Test
    void aTryThatFailsWithTheBlockInHandIsNoBlockLostFromTheHand() {
        BlockPos above = CELL.offset(0, 1, 0);
        solid.add(CELL); // its only support
        Builder builder = new Builder("Alice", session, inventory, new Timings.Kept(Hands.Routine.BUILDER));
        run(builder, BESIDE, List.of(above), 2); // the block taken in hand, the try to act next tick
        solid.remove(CELL);
        run(builder, BESIDE, List.of(above), 1);

        assertEquals(0, builder.handLosses(), "the block is in hand: " + calls);
    }
}
