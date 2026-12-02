package io.github.jayessdeesea.minecraft.bot.supply;

import io.github.jayessdeesea.minecraft.bot.Hands;
import io.github.jayessdeesea.minecraft.bot.script.Timings;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.TrackedEntity;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Position;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/** A miner's way along its mine's stairs to where it works. */
class StairsWalkTest {

    private static final int GROUND = 64;
    private static final BlockPos HEAD = new BlockPos(0, GROUND, 0);

    /**
     * A cutter at the head of a deep mine, its stand at the bottom: walked down the stairs a leg at a time, not
     * sent the whole way in one search. Live (field458-463), Eli at the head stood a night "no route" to his
     * level 118 blocks down.
     */
    @Test
    void aCutterFarUpItsStairsIsWalkedDownThemALegAtATime() {
        Staircase stairs = new Staircase(HEAD, GROUND - 40);
        BlockPos top = stairs.step(0);
        BlockPos bottom = stairs.step(stairs.steps() - 1);
        Position soldier = new Position(top.x() + 0.5, top.y(), top.z() + 0.5);
        Position stand = new Position(bottom.x() + 0.5, bottom.y(), bottom.z() + 0.5);

        Position leg = StairsWalk.byTheStairs(stairs, soldier, stand);

        BlockPos twelve = stairs.step(StairsWalk.STAIRS_LEG);
        assertEquals(new Position(twelve.x() + 0.5, twelve.y(), twelve.z() + 0.5), leg, "the step a leg down");
        assertEquals(stand, StairsWalk.byTheStairs(stairs, new Position(bottom.x() + 0.5, bottom.y() + 1, bottom.z() + 0.5), stand),
                "beside it: the stand itself");
        // Its next leg from the step it reached goes on the same way, not back: live (field466), cutters were sent
        // a leg down and back up each tick, all night.
        Position next = StairsWalk.byTheStairs(stairs, leg, stand);
        BlockPos twentyFour = stairs.step(2 * StairsWalk.STAIRS_LEG);
        assertEquals(new Position(twentyFour.x() + 0.5, twentyFour.y(), twentyFour.z() + 0.5), next, "the next leg on, not back");
    }

    /** A cutter on the surface far from its mine, its stand down in the mine: to the stairs' head first, not straight down. */
    @Test
    void aCutterOffItsStairsAndFarOverItsStandGoesToTheStairsHeadFirst() {
        Staircase stairs = new Staircase(HEAD, GROUND - 40);
        BlockPos top = stairs.step(0);
        BlockPos bottom = stairs.step(stairs.steps() - 1);
        Position stand = new Position(bottom.x() + 0.5, bottom.y(), bottom.z() + 130.5); // the gallery's far end
        Position overIt = new Position(bottom.x() + 0.5, top.y() + 1, bottom.z() + 130.5); // on the surface above it

        assertEquals(new Position(top.x() + 0.5, top.y(), top.z() + 0.5), StairsWalk.byTheStairs(stairs, overIt, stand), "the head, the way down");
        Position inTheGallery = new Position(bottom.x() + 0.5, bottom.y(), bottom.z() + 60.5);
        assertEquals(stand, StairsWalk.byTheStairs(stairs, inTheGallery, stand), "down in the gallery: the stand itself");
    }

    /** Stairs of 113 steps, the first 22 cut. */
    private static final Staircase DEEP = new Staircase(HEAD, GROUND - 113);
    private static final int CUT = 22;

    private static Position on(BlockPos cell) {
        return new Position(cell.x() + 0.5, cell.y(), cell.z() + 0.5);
    }

    /**
     * Which way a miner goes about the stairs between it and its tunnels: through them when they're cut or it's below
     * where they stop, else behind their cutter while they're cut on, else at their head once they've stopped - whether
     * its tunnels' stands read open or not, which this doesn't ask.
     */
    @Test
    void aMinerAboveStairsNotCutToItsLevelIsWalledOffByThem() {
        BlockPos bottom = DEEP.step(DEEP.steps() - 1);
        assertEquals(StairsWalk.Way.THROUGH, StairsWalk.way(DEEP, DEEP.steps(), on(DEEP.step(5)), false), "1: all cut");
        assertEquals(StairsWalk.Way.THROUGH, StairsWalk.way(DEEP, DEEP.steps(), new Position(40.5, GROUND, 40.5), true), "1: all cut, anywhere");
        assertEquals(StairsWalk.Way.BEHIND_THE_CUTTER, StairsWalk.way(DEEP, CUT, on(DEEP.step(CUT - 1)), false), "2: on the last cut step");
        assertEquals(StairsWalk.Way.AT_THE_HEAD, StairsWalk.way(DEEP, CUT, on(DEEP.step(CUT - 1)), true), "3: on it, the stairs stopped");
        assertEquals(StairsWalk.Way.BEHIND_THE_CUTTER, StairsWalk.way(DEEP, CUT, new Position(30.5, GROUND, 30.5), false), "4: on the surface");
        assertEquals(StairsWalk.Way.THROUGH, StairsWalk.way(DEEP, CUT, on(bottom), false), "5: at the level's bottom");
        assertEquals(StairsWalk.Way.THROUGH, StairsWalk.way(DEEP, CUT, on(bottom), true), "5: at the bottom, the stairs stopped");
        assertEquals(StairsWalk.Way.THROUGH, StairsWalk.way(DEEP, CUT, on(DEEP.step(CUT)), true), "5: fallen under the break");
        assertEquals(StairsWalk.Way.BEHIND_THE_CUTTER, StairsWalk.way(DEEP, CUT, on(DEEP.step(3)), false), "6: on the stairs");
        assertEquals(StairsWalk.Way.BEHIND_THE_CUTTER, StairsWalk.way(DEEP, 0, on(HEAD), false), "7: none cut, at the head");
    }

    /** Read from the world only above the level's bottom: there, at or below it, every answer is through. */
    @Test
    void aMinerAtItsLevelsBottomIsThroughWithoutTheStairsRead() {
        WorldView unread = new WorldView() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                throw new AssertionError("read the world at " + x + "," + y + "," + z);
            }

            @Override
            public boolean isHazard(int x, int y, int z) {
                throw new AssertionError("read the world at " + x + "," + y + "," + z);
            }

            @Override
            public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
                return List.of();
            }
        };
        assertEquals(StairsWalk.Way.THROUGH, StairsWalk.way(DEEP, unread, on(DEEP.step(DEEP.steps() - 1)), true));
    }

    /** A branch it was given below where the stairs stop is kept there, and not once it's above them: it waits as the rest. */
    @Test
    void aBranchKeptBelowStairsCutShortIsLeftOnceAboveThem() {
        StoppedStairs mine = new StoppedStairs();
        Miner miner = new Miner("Gus", StoppedStairs.idle(), new Inventory(), new Timings.Kept(Hands.Routine.MINER));
        Set<Integer> crew = new HashSet<>();
        Optional<Set<Integer>> share = Optional.of(mine.stairs.share(1, 2));
        miner.tick(StoppedStairs.centre(mine.stairs.step(mine.stairs.steps() - 1)), mine.world(), mine.stairs, true, share, 1, crew);
        assertEquals(Optional.of(StoppedStairs.centre(mine.branchRoot())), miner.standAt(), "below them, its branch");
        miner.tick(StoppedStairs.centre(mine.stairs.step(StoppedStairs.CUT - 1)), mine.world(), mine.stairs, true, share, 1, crew);
        assertEquals(Optional.of(StoppedStairs.centre(mine.stairs.step(StoppedStairs.CUT - Miner.WAIT_BEHIND))), miner.standAt(),
                "above them, behind the cutter");
    }

    /** Waiting, a "no route" beside its wait's stand gives up no tunnel: a wait holds none. */
    @Test
    void aWaitsStandWithNoRouteGivesUpNoTunnel() {
        StoppedStairs mine = new StoppedStairs();
        Miner miner = new Miner("Gus", StoppedStairs.idle(), new Inventory(), new Timings.Kept(Hands.Routine.MINER));
        Set<Integer> crew = new HashSet<>();
        Optional<Set<Integer>> share = Optional.of(mine.stairs.share(1, 2));
        miner.tick(StoppedStairs.centre(mine.stairs.step(mine.stairs.steps() - 1)), mine.world(), mine.stairs, true, share, 1, crew);
        mine.open.removeIf(c -> c.y() <= mine.stairs.bottom() + 2); // the level's bottom shut again: no branch's stand open
        Position waiting = StoppedStairs.centre(mine.stairs.step(StoppedStairs.CUT - Miner.WAIT_BEHIND));
        for (int tick = 0; tick < 2 * Miner.UNREACHABLE_TICKS; tick++) {
            miner.tick(waiting, mine.world(), mine.stairs, true, share, 1, crew);
            miner.unreachable(waiting, "no route");
        }
        assertEquals(Optional.of(waiting), miner.standAt(), "waiting behind the cutter");
        assertEquals(Set.of(), crew, "no tunnel given up");
    }

    /** Walled off by its stairs with nothing of its share left to cut - every tunnel of it given up - it's done, not waiting. */
    @Test
    void aMinerWalledOffWithNothingLeftOfItsShareIsDone() {
        StoppedStairs mine = new StoppedStairs();
        Miner miner = new Miner("Gus", StoppedStairs.idle(), new Inventory(), new Timings.Kept(Hands.Routine.MINER));
        Set<Integer> crew = new HashSet<>(mine.stairs.cuts().stream().map(Staircase.Cut::tunnel).filter(t -> t >= 0).toList());
        Position above = StoppedStairs.centre(mine.stairs.step(StoppedStairs.CUT - 1));
        assertInstanceOf(Miner.Progress.Done.class, miner.tick(above, mine.world(), mine.stairs, true, Optional.of(mine.stairs.share(1, 2)), 1, crew));
    }

    /** Walled off by stairs that have stopped, a step each on their top steps by its place in its level's crew, the first's the head; the head with none cut. */
    @Test
    void aCrewWalledOffByStoppedStairsWaitsAStepEachOnTheirTopSteps() {
        assertEquals(DEEP.step(0), StairsWalk.atTheHead(DEEP, CUT, 1), "place 1, the first step");
        assertEquals(DEEP.step(2), StairsWalk.atTheHead(DEEP, CUT, 3), "place 3, the third");
        assertEquals(DEEP.head(), StairsWalk.atTheHead(DEEP, CUT, 0), "place 0, the head");
        assertEquals(DEEP.head(), StairsWalk.atTheHead(DEEP, 1, 2), "a place past the steps cut, the head");
        assertEquals(DEEP.head(), StairsWalk.atTheHead(DEEP, 0, 1), "none cut, the head");
    }

    /** The level's stairs stop is its stairs cutter's - the crew's first - and none while it cuts on. */
    @Test
    void theStairsStopIsTheLevelsFirstCuttersStopped() {
        Miner.Progress.Stopped stopped = new Miner.Progress.Stopped(MineStop.UNFLOORED, 23, "no floor under step 23");
        assertEquals(Optional.of(stopped), StairsWalk.stopOf(List.of("Ann", "Gus"), Map.of("Ann", stopped, "Gus", new Miner.Progress.Working(0, 9))));
        assertEquals(Optional.empty(), StairsWalk.stopOf(List.of("Ann", "Gus"), Map.of("Ann", new Miner.Progress.Working(22, 113), "Gus", stopped)),
                "the second's isn't the stairs'");
        assertEquals(Optional.empty(), StairsWalk.stopOf(List.of("Ann"), Map.of()), "nothing said yet");
        assertEquals(Optional.empty(), StairsWalk.stopOf(List.of(), Map.of("Ann", stopped)), "no crew");
    }
}
