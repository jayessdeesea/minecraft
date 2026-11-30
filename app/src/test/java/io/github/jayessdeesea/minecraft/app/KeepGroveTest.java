package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.farm.TreeFarm;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.world.TrackedEntity;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Flatten;
import io.github.jayessdeesea.minecraft.command.Position;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BinaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Where the keep's grove goes: the cells its ground holds, how a site ranks, why one is passed over, and the ring walked. */
class KeepGroveTest {

    /** Grass at y=63 everywhere, then what each set adds: water at y=64 columns, logs, farmland at y=63, bare stone. */
    private static final class Plain implements WorldView {
        final Set<BlockPos> water = new HashSet<>();
        final Set<BlockPos> logs = new HashSet<>();
        final Set<BlockPos> farmland = new HashSet<>();
        final Set<BlockPos> stone = new HashSet<>();
        /** The ground's top block by column, 63 unless a test says otherwise. */
        BinaryOperator<Integer> height = (x, z) -> 63;
        boolean allStone;

        @Override
        public boolean isSolid(int x, int y, int z) {
            return y <= height.apply(x, z) || logs.contains(new BlockPos(x, y, z));
        }

        @Override
        public boolean isSoil(int x, int y, int z) {
            return !allStone && y <= height.apply(x, z) && !stone.contains(new BlockPos(x, y, z));
        }

        @Override
        public boolean isFarmland(int x, int y, int z) {
            return farmland.contains(new BlockPos(x, y, z));
        }

        @Override
        public boolean isWater(int x, int y, int z) {
            return water.contains(new BlockPos(x, y, z));
        }

        @Override
        public boolean isLog(int x, int y, int z) {
            return logs.contains(new BlockPos(x, y, z));
        }

        @Override
        public boolean isHazard(int x, int y, int z) {
            return isWater(x, y, z);
        }

        @Override
        public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
            return List.of();
        }
    }

    private static final BlockPos CENTRE = new BlockPos(0, 64, 0);

    // --- the cells the ground holds -------------------------------------------------------------------------------

    @Test
    void flatSoilHoldsTheWholeGrid() {
        // The grid is every fourth column from 2 past a multiple of 4: x, z in -6, -2, 2, 6 within 8 of the centre.
        assertEquals(16, KeepGrove.groveGround(new Plain(), CENTRE));
    }

    @Test
    void waterInAColumnLosesItsCell() {
        Plain world = new Plain();
        world.water.add(new BlockPos(2, 64, 2));
        assertEquals(15, KeepGrove.groveGround(world, CENTRE));
    }

    @Test
    void aLogOnACellLosesItAsTheCellIsNotOpen() {
        Plain world = new Plain();
        world.logs.add(new BlockPos(2, 64, 2));
        assertEquals(15, KeepGrove.groveGround(world, CENTRE));
    }

    @Test
    void farmlandUnderACellLosesIt() {
        Plain world = new Plain();
        world.farmland.add(new BlockPos(-2, 63, 6));
        assertEquals(15, KeepGrove.groveGround(world, CENTRE));
    }

    @Test
    void groundThatIsNotSoilHoldsNone() {
        Plain world = new Plain();
        world.allStone = true;
        assertEquals(0, KeepGrove.groveGround(world, CENTRE));
    }

    @Test
    void cellsOnlyAFewBlocksOffTheCentresHeightCount() {
        // The cells looked at run from 4 over the centre's y to 4 under it: ground topping at 67 gives cells at 68 (found),
        // at 68 its cell would be at 69, past the look.
        for (int[] row : new int[][] {{67, 16}, {68, 0}, {59, 16}, {58, 0}}) {
            Plain world = new Plain();
            world.height = (x, z) -> row[0];
            assertEquals(row[1], KeepGrove.groveGround(world, CENTRE), "ground topping at " + row[0]);
        }
    }

    // --- how a site ranks ------------------------------------------------------------------------------------------

    private static TreeFarm farm(int centreY, int... plotYs) {
        return new TreeFarm(new BlockPos(0, centreY, 0), java.util.stream.IntStream.range(0, plotYs.length)
                .mapToObj(i -> new BlockPos(i * 4, plotYs[i], 0)).toList());
    }

    @Test
    void aSiteRanksByItsRiseThenItsHeightOffSeaLevelThenItsRing() {
        // Sea level 63, so the ground to stand a grove on is 64: flat at 64 costs only the ring's eighth.
        assertEquals(2, KeepGrove.groveScore(farm(64, 64, 64, 64), 16));
        assertEquals(12, KeepGrove.groveScore(farm(64, 64, 64, 64), 96));
        // Each block of rise costs 8.
        assertEquals(8 + 2, KeepGrove.groveScore(farm(64, 64, 65, 64), 16));
        assertEquals(24 + 2, KeepGrove.groveScore(farm(64, 64, 67, 64), 16));
        // A middle off sea level costs a block each way.
        assertEquals(3 + 2, KeepGrove.groveScore(farm(67, 67, 67), 16));
        assertEquals(2 + 2, KeepGrove.groveScore(farm(62, 62, 62), 16));
        // A rise of one on the nearest ring still ranks ahead of flat ground on the farthest: 10 against 12.
        assertEquals(10, KeepGrove.groveScore(farm(64, 64, 65), 16));
        assertEquals(12, KeepGrove.groveScore(farm(64, 64, 64), 96));
    }

    // --- why a site is passed over -----------------------------------------------------------------------------------

    private static TreeFarm cells(BlockPos centre, int n) {
        return new TreeFarm(centre, java.util.stream.IntStream.range(0, n).mapToObj(i -> new BlockPos(centre.x() + i * 4, centre.y(), centre.z())).toList());
    }

    @Test
    void theReasonASiteIsPassedOverIsTheFirstOfTheseThatHolds() {
        BlockPos stand = new BlockPos(0, 64, 0);
        BlockPos at = new BlockPos(-16, 64, 0);
        Set<BlockPos> walkable = Set.of(at);
        Optional<BlockPos> surface = Optional.of(at);
        assertEquals("no ground", KeepGrove.passedOverFor(Optional.empty(), Optional.empty(), walkable, stand));
        assertEquals("no plot", KeepGrove.passedOverFor(surface, Optional.empty(), walkable, stand));
        assertEquals("too small", KeepGrove.passedOverFor(surface, Optional.of(cells(at, KeepGrove.GROVE_MIN_CELLS - 1)), walkable, stand));
        assertNull(KeepGrove.passedOverFor(surface, Optional.of(cells(at, KeepGrove.GROVE_MIN_CELLS)), walkable, stand));
        // Walked to if the cell over its centre is walkable, too.
        assertNull(KeepGrove.passedOverFor(surface, Optional.of(cells(at, KeepGrove.GROVE_MIN_CELLS)), Set.of(at.offset(0, 1, 0)), stand));
        assertEquals("not walked to", KeepGrove.passedOverFor(surface, Optional.of(cells(at, KeepGrove.GROVE_MIN_CELLS)), Set.of(), stand));
        // Too small is said before not walked to; over the depot after it.
        assertEquals("too small", KeepGrove.passedOverFor(surface, Optional.of(cells(at, 1)), Set.of(), stand));
        BlockPos high = new BlockPos(-16, 64 + KeepGrove.GROVE_RISE + 1, 0);
        assertEquals("not walked to", KeepGrove.passedOverFor(Optional.of(high), Optional.of(cells(high, KeepGrove.GROVE_MIN_CELLS)), Set.of(), stand));
        assertEquals("over the depot", KeepGrove.passedOverFor(Optional.of(high), Optional.of(cells(high, KeepGrove.GROVE_MIN_CELLS)), Set.of(high), stand));
        BlockPos limit = new BlockPos(-16, 64 + KeepGrove.GROVE_RISE, 0);
        assertNull(KeepGrove.passedOverFor(Optional.of(limit), Optional.of(cells(limit, KeepGrove.GROVE_MIN_CELLS)), Set.of(limit), stand));
        // Below the depot is as good.
        BlockPos low = new BlockPos(-16, 40, 0);
        assertNull(KeepGrove.passedOverFor(Optional.of(low), Optional.of(cells(low, KeepGrove.GROVE_MIN_CELLS)), Set.of(low), stand));
    }

    // --- the ring ----------------------------------------------------------------------------------------------------

    @Test
    void theRingIsWalkedWestFirstAwayFromTheKeep() {
        assertEquals(List.of(List.of(-1, 0), List.of(-1, -1), List.of(-1, 1), List.of(0, -1), List.of(0, 1), List.of(1, -1), List.of(1, 1),
                List.of(1, 0)), java.util.Arrays.stream(KeepGrove.WAYS).map(w -> List.of(w[0], w[1])).toList());
        assertEquals(16, KeepGrove.GROVE_RING);
        assertEquals(6, KeepGrove.GROVE_RINGS);
    }

    private static final Flatten FAR = new Flatten(300, 300, 310, 310, 64);

    private static final BlockPos STAND = new BlockPos(0, 64, 0);

    @Test
    void onOpenGroundTheNearestWestSiteWinsAndNothingIsPassedOver() {
        KeepGrove.Sited sited = KeepGrove.site(new Plain(), STAND, FAR, List.of(), List.of(), null);
        assertEquals(new BlockPos(-16, 64, 0), sited.grove().orElseThrow().centre());
        assertEquals(16, sited.grove().orElseThrow().plot().size());
        assertNull(sited.groveToClear());
        assertEquals(Map.of(), sited.passedOver());
        assertEquals(47089, sited.walkableCells());
    }

    private static void assertSited(KeepGrove.Sited sited, BlockPos centre, Map<String, Integer> passedOver) {
        assertEquals(Optional.ofNullable(centre), sited.grove().map(TreeFarm::centre));
        assertEquals(passedOver, sited.passedOver());
    }

    @Test
    void theKeepsGroundAndItsBorrowPitsAreKeptClearOf() {
        // The flatten's ground and 12 round it, with the depot's reach, take every site on the west of the ring and more.
        KeepGrove.Sited sited = KeepGrove.site(new Plain(), STAND, new Flatten(-40, -10, -20, 10, 64), List.of(), List.of(), null);
        assertSited(sited, new BlockPos(16, 64, -16), Map.of("kept clear", 18));
    }

    @Test
    void aSquadsStairHeadsFarmCellsAndTheCampAreKeptClearOf() {
        BlockPos west = new BlockPos(-16, 64, 0);
        assertSited(KeepGrove.site(new Plain(), STAND, FAR, List.of(west), List.of(), null), new BlockPos(16, 64, -16), Map.of("kept clear", 7));
        assertSited(KeepGrove.site(new Plain(), STAND, FAR, List.of(), List.of(west), null), new BlockPos(-16, 64, -16), Map.of("kept clear", 2));
        assertSited(KeepGrove.site(new Plain(), STAND, FAR, List.of(), List.of(), west), new BlockPos(16, 64, -16), Map.of("kept clear", 12));
    }

    @Test
    void waterEverywhereIsNoGroundAnywhere() {
        Plain world = new Plain();
        for (int x = -120; x <= 120; x++) {
            for (int z = -120; z <= 120; z++) {
                world.water.add(new BlockPos(x, 64, z));
            }
        }
        KeepGrove.Sited sited = KeepGrove.site(world, STAND, FAR, List.of(), List.of(), null);
        assertSited(sited, null, Map.of("no ground", 88));
        assertNull(sited.groveToClear());
        assertEquals(47089, sited.walkableCells());
    }

    @Test
    void groundTheTreesAloneSpoilIsTheSiteToClear() {
        // A log at y=69 beside every cell of the grid: the cells are soil, none with room for a crown to grow.
        Plain world = new Plain();
        for (int x = -118; x <= 118; x++) {
            for (int z = -118; z <= 118; z++) {
                if (TreeFarm.onGrid(x, z)) {
                    world.logs.add(new BlockPos(x + 1, 69, z));
                }
            }
        }
        KeepGrove.Sited sited = KeepGrove.site(world, STAND, FAR, List.of(), List.of(), null);
        assertSited(sited, null, Map.of("no plot", 88));
        // The first site of the most such cells: later ones with as many don't replace it.
        assertEquals(new BlockPos(-16, 64, 0), sited.groveToClear());
    }

    @Test
    void groundThatIsNotSoilHasNoPlotAndNothingToClear() {
        Plain world = new Plain();
        world.allStone = true;
        KeepGrove.Sited sited = KeepGrove.site(world, STAND, FAR, List.of(), List.of(), null);
        assertSited(sited, null, Map.of("no plot", 88));
        assertNull(sited.groveToClear());
    }
}
