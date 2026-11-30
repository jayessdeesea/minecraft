package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.engineer.Workshop;
import io.github.jayessdeesea.minecraft.bot.farm.TreeFarm;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.nav.Pathfinder;
import io.github.jayessdeesea.minecraft.bot.nav.TerrainSurveyor;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Box;
import io.github.jayessdeesea.minecraft.command.Flatten;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Where the keep's grove goes: a {@link TreeFarm} near its depot, on the nearest ground with room for one - a ring
 * round the depot's stand searched outward, west first, away from the keep - clear of the slab and its borrow pits, the
 * depot, the mine's head, the farm and the camp. What the world, the depot, the ground to flatten and the ground
 * to keep clear are is said in the arguments; the one answer is a {@link Sited}.
 */
final class KeepGrove {

    /** How far out from the depot the keep's grove is first looked for, and the steps out from there. */
    static final int GROVE_RING = 16;
    /**
     * Fewest cells the keep's grove is sited with: groves of what the ground holds, several of them, sought
     * farther out (operator, 2026-11-17). It had been 16 (operator, 2026-11-14: 16 or more trees growing).
     */
    static final int GROVE_MIN_CELLS = 8;
    /** How many {@link #GROVE_RING}s out the keep's grove is sought: 96 blocks. */
    static final int GROVE_RINGS = 6;
    /** Half the side of the square round the keep's centre its grove keeps out of: the slab and its borrow pits. */
    static final int GROVE_KEEP_CLEAR = 12;
    /**
     * How far above or below the depot the flatten's grove may lie: one on a hill is walked to from the depot but
     * climbed to from the dig, and a pillar up the site's outer row to reach it is the site's highest ground while it
     * stands. Below it, walked down to, is as good (operator, 2026-11-17: the area round -49, 69, -15 a grove).
     */
    static final int GROVE_RISE = 4;
    /** The directions a ring is walked, west first and away from the keep: x and z steps of the ring's radius. */
    static final int[][] WAYS = {{-1, 0}, {-1, -1}, {-1, 1}, {0, -1}, {0, 1}, {1, -1}, {1, 1}, {1, 0}};

    private KeepGrove() {
    }

    /**
     * What a search for the keep's grove found.
     *
     * @param grove       the grove sited, if any
     * @param groveToClear with no grove, the walkable site whose trees alone keep it from being one, for the wood party
     *                    to clear (operator, 2026-11-17: we can clear an area for a grove as well); else null
     * @param passedOver  how many sites each ring passed over, by the reason - said with "nowhere", since a grove
     *                    that never sites is a wood supply that never grows
     * @param walkableCells how many cells were walkable from the depot's stand
     */
    record Sited(Optional<TreeFarm> grove, BlockPos groveToClear, Map<String, Integer> passedOver, int walkableCells) {
    }

    /**
     * The keep's grove round {@code stand}, the depot's stand: sited once by the caller, sought again only while none.
     * Walked to from the depot, not climbed. Kept clear of {@code flatten}'s ground, the depot's reach, each
     * mine's {@code stairHeads}, each {@code farmCells} cell and {@code camp} - null with none.
     */
    static Sited site(WorldView world, BlockPos stand, Flatten flatten, List<BlockPos> stairHeads, List<BlockPos> farmCells,
                      BlockPos camp) {
        List<Box> avoid = new ArrayList<>();
        avoid.add(new Box(flatten.minX() - GROVE_KEEP_CLEAR, Integer.MIN_VALUE, flatten.minZ() - GROVE_KEEP_CLEAR,
                flatten.maxX() + GROVE_KEEP_CLEAR, Integer.MAX_VALUE, flatten.maxZ() + GROVE_KEEP_CLEAR));
        avoid.add(SiteGeometry.around(stand.x(), stand.z(), Workshop.CHEST_REACH + 2));
        for (BlockPos head : stairHeads) {
            avoid.add(SiteGeometry.around(head.x(), head.z(), 6));
        }
        for (BlockPos c : farmCells) {
            avoid.add(SiteGeometry.around(c.x(), c.z(), 3));
        }
        if (camp != null) {
            avoid.add(SiteGeometry.around(camp.x(), camp.z(), SoldierRunner.WALL_RADIUS + 6));
        }
        Set<BlockPos> walkable = Pathfinder.reachable(world, stand,
                GROVE_RINGS * GROVE_RING + SoldierRunner.TREE_FARM_RADIUS + 4, SoldierRunner.FARM_REACH_BUDGET);
        TreeFarm best = null;
        int bestScore = Integer.MAX_VALUE;
        Map<String, Integer> passedOver = new java.util.TreeMap<>();
        // The walkable site whose trees alone keep it from being a grove: the one with the most cells of the grove's
        // grid with soil under them and no water - not the nearest, which may lie by the farm's water.
        BlockPos toClear = null;
        int toClearCells = 0;
        for (int r = GROVE_RING; r <= GROVE_RINGS * GROVE_RING; r += GROVE_RING / 2) {
            for (int[] way : WAYS) {
                int cx = stand.x() + way[0] * r, cz = stand.z() + way[1] * r;
                Box plot = SiteGeometry.around(cx, cz, SoldierRunner.TREE_FARM_RADIUS + 2);
                if (avoid.stream().anyMatch(a -> SiteGeometry.overlaps(a, plot))) {
                    passedOver.merge("kept clear", 1, Integer::sum);
                    continue;
                }
                Optional<BlockPos> surface = TerrainSurveyor.surface(world, cx, cz, flatten.floor() + 60);
                Optional<TreeFarm> sited = surface.flatMap(ground -> TreeFarm.site(world, ground, SoldierRunner.TREE_FARM_RADIUS));
                String why = passedOverFor(surface, sited, walkable, stand);
                if (why != null) {
                    passedOver.merge(why, 1, Integer::sum);
                }
                if (("no plot".equals(why) || "too small".equals(why))
                        && (walkable.contains(surface.get()) || walkable.contains(surface.get().offset(0, 1, 0)))
                        && surface.get().y() - stand.y() <= GROVE_RISE) {
                    int could = groveGround(world, surface.get());
                    if (could >= GROVE_MIN_CELLS && could > toClearCells) {
                        toClear = surface.get();
                        toClearCells = could;
                    }
                }
                Optional<TreeFarm> grove = sited.filter(g -> g.plot().size() >= GROVE_MIN_CELLS)
                        .filter(g -> walkable.contains(g.centre().offset(0, 1, 0)) || walkable.contains(g.centre()))
                        .filter(g -> g.centre().y() - stand.y() <= GROVE_RISE);
                if (grove.isPresent()) {
                    int score = groveScore(grove.get(), r);
                    if (score < bestScore) {
                        best = grove.get();
                        bestScore = score;
                    }
                }
            }
        }
        return new Sited(Optional.ofNullable(best), best == null ? toClear : null, passedOver, walkable.size());
    }

    /**
     * Why a ring's site is no grove, or null if it is one: no ground, no plot, too small, not walked to from the
     * depot, or over its stand.
     */
    static String passedOverFor(Optional<BlockPos> surface, Optional<TreeFarm> sited, Set<BlockPos> walkable, BlockPos stand) {
        return surface.isEmpty() ? "no ground" : sited.isEmpty() ? "no plot" : sited.get().plot().size() < GROVE_MIN_CELLS ? "too small"
                : !(walkable.contains(sited.get().centre().offset(0, 1, 0)) || walkable.contains(sited.get().centre())) ? "not walked to"
                : sited.get().centre().y() - stand.y() > GROVE_RISE ? "over the depot" : null;
    }

    /**
     * The cells of the grove's grid within {@link SoldierRunner#TREE_FARM_RADIUS} of {@code centre} a sapling could go
     * in once what grows over them is cut: soil under, no water, near the centre's height.
     */
    static int groveGround(WorldView world, BlockPos centre) {
        int cells = 0;
        for (int x = centre.x() - SoldierRunner.TREE_FARM_RADIUS; x <= centre.x() + SoldierRunner.TREE_FARM_RADIUS; x++) {
            for (int z = centre.z() - SoldierRunner.TREE_FARM_RADIUS; z <= centre.z() + SoldierRunner.TREE_FARM_RADIUS; z++) {
                if (!TreeFarm.onGrid(x, z)) {
                    continue;
                }
                for (int y = centre.y() + 4; y >= centre.y() - 4; y--) {
                    if (world.isWater(x, y, z)) {
                        break;
                    }
                    if (world.isSoil(x, y - 1, z) && !world.isFarmland(x, y - 1, z) && !world.isSolid(x, y, z)) {
                        cells++;
                        break;
                    }
                    if (world.isSolid(x, y - 1, z) && !world.isLog(x, y - 1, z) && world.leaves(x, y - 1, z).isEmpty()) {
                        break; // ground that isn't soil
                    }
                }
            }
        }
        return cells;
    }

    /**
     * How a grove site ranks, lowest best (operator, 2026-11-14: tree farms on flat ground, ideally
     * at sea level): its cells' rise from lowest to highest counts most, then how far its middle is
     * off sea level, then how far it is from the depot, {@code ring} blocks.
     */
    static int groveScore(TreeFarm grove, int ring) {
        int low = grove.plot().stream().mapToInt(BlockPos::y).min().orElseThrow();
        int high = grove.plot().stream().mapToInt(BlockPos::y).max().orElseThrow();
        return 8 * (high - low) + Math.abs(grove.centre().y() - (SoldierRunner.SEA_LEVEL + 1)) + ring / 8;
    }
}
