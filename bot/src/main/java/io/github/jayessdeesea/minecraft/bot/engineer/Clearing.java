package io.github.jayessdeesea.minecraft.bot.engineer;

import static io.github.jayessdeesea.minecraft.bot.BodyMeasures.EYE_HEIGHT;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.nav.Pathfinder;
import io.github.jayessdeesea.minecraft.bot.world.Hardness;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Box;
import io.github.jayessdeesea.minecraft.command.Cell;
import io.github.jayessdeesea.minecraft.command.Position;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The cells of a soldier's ground-work command (command.Box): what an {@code Order.Dig} digs and an
 * {@code Order.Fill} fills, and the next block to dig and where to stand for it. The camp's sky
 * cleared - every log and leaf over its ground is cover a monster shelters under at dawn, when the
 * open sky would burn it (docs/military-doctrine.md § 15) - and its ground brought to one height.
 * Trees are felled from the bottom; leaves cut off from every log decay on their own, so the ones
 * out of reach go once the trunk does.
 */
public final class Clearing {

    /**
     * How far from its eyes a soldier digs, to the nearest face of the block: the server allows its
     * 4.5-block reach plus one, and this keeps a margin under that.
     */
    static final double REACH = 5.0;
    /** How far across from the block a stand is looked for. */
    static final int STAND_ACROSS = 3;
    /** A block one higher counts as this many blocks' walk further: the lowest goes first. */
    static final double HEIGHT_WEIGHT = 2;
    /**
     * The longest a block is given to break by hand, in ticks: deepslate and ore by hand take 300,
     * obsidian 5,000 - a block slower than this isn't a clearing's; it's left, and what stands on it.
     */
    public static final int MAX_DIG_TICKS = 400;

    /** One block to cut: a log or leaves, and where to stand to reach it. */
    public record Cut(BlockPos block, BlockPos stand, boolean log) {
    }

    private Clearing() {
    }

    /**
     * What an {@code Order.Dig} of {@code box} digs: every block in it that {@link #diggable breaks}
     * but what {@code kept} {@link Kept#holds holds}, in the order it's dug - a tree's logs and leaves lowest first (cut-off
     * leaves decay), everything else top down (ground is dug only from an open top). What doesn't
     * break - bedrock, a chest, a table, farmland - is left, and so is the ground under it or under a
     * cell {@code kept} holds: it can't be dug from its top, and it's what that stands on. Live, a
     * soldier tried soil under a hut's wall every tick, its digger finding no open top.
     */
    public static List<BlockPos> toClear(WorldView world, Box box, Kept kept) {
        List<BlockPos> cells = new ArrayList<>();
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                // Down each column: ground is dug only from an open top, so a block of it is in the dig
                // only with the cell over it open or in the dig too. Live, five blocks under ones the dig
                // left - above the box, or kept - were counted for hours and never dug.
                // Over the block, the block itself: the cell over a fence reads solid to a body, and the fence
                // was never dug (WorldView#solidHere).
                boolean clearAbove = !world.solidHere(x, box.maxY() + 1, z);
                for (int y = box.maxY(); y >= box.minY(); y--) {
                    // A section all open - the sky over the ground - has nothing to dig and leaves the
                    // column open: down to its bottom row in one step, that row read as any other (a
                    // fence or wall under it makes it solid).
                    int bottom = Math.floorDiv(y, 16) * 16;
                    if (y > bottom && bottom >= box.minY() && world.openSection(x, y, z)) {
                        clearAbove = true;
                        y = bottom + 1;
                        continue;
                    }
                    boolean ground = !world.isLog(x, y, z) && world.leaves(x, y, z).isEmpty();
                    boolean dug = !kept.holds(x, y, z) && diggable(world, x, y, z)
                            && (!ground || clearAbove);
                    if (dug) {
                        cells.add(new BlockPos(x, y, z));
                    }
                    clearAbove = dug || !world.solidHere(x, y, z);
                }
            }
        }
        cells.sort(Comparator.comparingInt(c -> order(world, c)));
        return List.copyOf(cells);
    }

    /**
     * Of a tunnel's named {@code cells} ({@code Order.Dig.of}), those that break, lowest first: the
     * recovery drill's stair up, the keep's haul road.
     */
    public static List<BlockPos> toCut(WorldView world, Collection<Cell> cells) {
        return cells.stream().filter(c -> world.isSolid(c.x(), c.y(), c.z()) && diggable(world, c.x(), c.y(), c.z()))
                .map(c -> new BlockPos(c.x(), c.y(), c.z()))
                .sorted(Comparator.comparingInt(BlockPos::y).thenComparingInt(BlockPos::x).thenComparingInt(BlockPos::z)).toList();
    }

    /**
     * The blocks in {@code box} a clear can't dig for not knowing them: solid, no log or leaves, and no break time known -
     * so no {@link #diggable} block, and left out of {@link #toClear} - but in the clear's way all the same. Said up by name,
     * so what's known of blocks is put right (operator, 2026-11-22): in the squad simulation, a chest in a farm's chunk
     * was left standing and the flatten measured done round it.
     */
    public static List<BlockPos> unknownIn(WorldView world, Box box, Set<Cell> except) {
        List<BlockPos> cells = new ArrayList<>();
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                if (!world.isLoaded(x, z)) {
                    continue; // a column not in sight is no block known or unknown: unloaded cells read solid
                }
                for (int y = box.maxY(); y >= box.minY(); y--) {
                    int bottom = Math.floorDiv(y, 16) * 16;
                    if (y > bottom && bottom >= box.minY() && world.openSection(x, y, z)) {
                        y = bottom + 1;
                        continue;
                    }
                    // The block itself solid, not the cell over a fence a body can't stand in: live (field679), the air and
                    // torches over the farm's fence posts were alerted as unknown, 36 of them.
                    if (world.solidHere(x, y, z) && world.hardness(x, y, z).isEmpty() && !world.isLog(x, y, z) && world.leaves(x, y, z).isEmpty()
                            && !except.contains(new Cell(x, y, z))) {
                        cells.add(new BlockPos(x, y, z));
                    }
                }
            }
        }
        return cells;
    }

    /**
     * The water in {@code box}, sources and flow alike: in a clear's way, but no block to dig - and the clear breaks nothing
     * beside it (#letsInWater), so it's filled with dirt first and dug as ground after (operator, 2026-11-22: fill the water
     * block with dirt, then rip it down). Live (field684), the flatten at chunk (1, 3) stood at its levels round the old
     * farm's water holes, and its builders fell in.
     */
    public static List<BlockPos> waterIn(WorldView world, Box box, Set<Cell> except) {
        List<BlockPos> cells = new ArrayList<>();
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                if (!world.isLoaded(x, z)) {
                    continue;
                }
                for (int y = box.maxY(); y >= box.minY(); y--) {
                    int bottom = Math.floorDiv(y, 16) * 16;
                    if (y > bottom && bottom >= box.minY() && world.openSection(x, y, z)) {
                        y = bottom + 1;
                        continue;
                    }
                    if (world.isWater(x, y, z) && !except.contains(new Cell(x, y, z))) {
                        cells.add(new BlockPos(x, y, z));
                    }
                }
            }
        }
        return cells;
    }

    /**
     * As {@link #toClear(WorldView, Box, Kept)}, or for a {@code tunnel} - the recovery drill's stair
     * up ({@code Stairway.up}), cut under rock - every block in the box that breaks but what {@code kept} holds,
     * open top or none, lowest first.
     */
    public static List<BlockPos> toClear(WorldView world, Box box, Kept kept, boolean tunnel) {
        if (!tunnel) {
            return toClear(world, box, kept);
        }
        List<BlockPos> cells = new ArrayList<>();
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                for (int y = box.minY(); y <= box.maxY(); y++) {
                    if (!kept.holds(x, y, z) && world.isSolid(x, y, z) && diggable(world, x, y, z)) {
                        cells.add(new BlockPos(x, y, z));
                    }
                }
            }
        }
        cells.sort(Comparator.comparingInt(BlockPos::y));
        return List.copyOf(cells);
    }

    /**
     * The next block of a tunnel's {@code cover} to cut - the recovery drill's stair up, dug cell by
     * cell from where the digger stands, not level by level from an open top: a cell under rock is
     * cut from beside or below it, the head room over the digger's own head included (safe with
     * nothing over it that falls, {@link #safeFrom}). The nearest to the soldier first, the lowest
     * among those as near, so the flight is cut step by step from its foot. Never a block {@code kept}
     * {@link Kept#holds holds}, nor from a stand in a cell it holds.
     */
    public static Optional<Cut> nextInTunnel(WorldView world, List<BlockPos> cover, Position soldier, Kept kept,
                                             Predicate<BlockPos> reach) {
        Cut best = null;
        double bestScore = Double.MAX_VALUE;
        int lowest = cover.stream().mapToInt(BlockPos::y).min().orElse(0);
        // Afloat, where it is: water is no ground to stand on, but a swimmer reaches the rock over it from there. Live
        // (field490-493), Olga stranded in a lake at y=-5 had her stair up laid and no stand for its first cut for hours.
        BlockPos here = BlockPos.containing(soldier.x(), soldier.y(), soldier.z());
        boolean afloat = world.isWater(here.x(), here.y(), here.z()) && !world.isSolid(here.x(), here.y() + 1, here.z())
                && !kept.holds(here.x(), here.y(), here.z());
        // What's under its feet first, from where it stands: a pillar or a ledge's edge is dug down from on top, a block's
        // drop at a time - in the squad simulation, a soldier digging a ledge's edge down built a step back over the
        // shaft to stand on for a lower block's cut.
        BlockPos under = here.offset(0, -1, 0);
        if (cover.contains(under) && !kept.holds(under.x(), under.y(), under.z()) && diggable(world, under.x(), under.y(), under.z())) {
            return Optional.of(new Cut(under, here, world.isLog(under.x(), under.y(), under.z())));
        }
        for (BlockPos block : cover) {
            if (kept.holds(block.x(), block.y(), block.z()) || !diggable(world, block.x(), block.y(), block.z())) {
                continue;
            }
            Optional<BlockPos> stand = afloat && reach(here, block) <= REACH && safeFrom(world, here, block) ? Optional.of(here)
                    : standFor(world, block, kept, reach);
            if (stand.isEmpty()) {
                continue;
            }
            BlockPos s = stand.get();
            double score = Math.hypot(s.x() + 0.5 - soldier.x(), s.z() + 0.5 - soldier.z()) + Math.abs(s.y() - soldier.y())
                    + 0.5 * (block.y() - lowest);
            if (score < bestScore) {
                best = new Cut(block, s, world.isLog(block.x(), block.y(), block.z()));
                bestScore = score;
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * What an {@code Order.Fill} of {@code box} fills: in each column, the open cells from the box's
     * top down to the first solid block or water - open to the sky, so a pit is filled and a
     * flooded one capped over its water, and a cave underground is left alone. Never one in
     * {@code except}. Lowest first.
     */
    public static List<BlockPos> toFill(WorldView world, Box box,
                                        Set<Cell> except) {
        List<BlockPos> cells = new ArrayList<>();
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                List<BlockPos> column = new ArrayList<>();
                boolean grounded = false;
                for (int y = box.maxY(); y >= box.minY(); y--) {
                    if (world.isSolid(x, y, z) || world.isHazard(x, y, z)) {
                        grounded = true;
                        break;
                    }
                    if (except.contains(new Cell(x, y, z))) {
                        column.clear(); // a kept cell is a floor of its own: nothing over it is a hollow
                        continue;
                    }
                    column.add(new BlockPos(x, y, z));
                }
                if (grounded || world.isSolid(x, box.minY() - 1, z) || world.isHazard(x, box.minY() - 1, z)) {
                    cells.addAll(column);
                }
            }
        }
        cells.sort(Comparator.comparingInt(BlockPos::y));
        return List.copyOf(cells);
    }

    /**
     * Whether a clear digs the block at (x, y, z): a tree's, or any solid block that breaks by hand
     * inside {@link #MAX_DIG_TICKS} - soil, stone, sand, glass, planks, cobblestone put down over the
     * ground (operator, 2026-11-13: most material can be dug by hand; a soldier is never stuck for
     * the want of a list). A chest or a workstation too (operator, 2026-11-13): the squad's own are
     * the caller's {@code except}, with the camp's kept structures; one left on the site stands on a
     * pillar of ground the dig can't take - live, six tables and two chests left on the keep held
     * eight columns of it, 126 blocks, and the strips round them waited at their height. Never
     * farmland, and never ground with water beside or over it, which would flow into
     * the hole. Live, glass high over the keep was left standing, and every block under it with it.
     */
    public static boolean diggable(WorldView world, int x, int y, int z) {
        // A fence gate, shut or open - open, it reads passable - is dug as a gate (Digger.Target#GATE): it needs nothing under
        // it, and live (operator, 2026-11-22) the old farm's gates hung over the flatten at chunk (1, 3).
        if (world.isLog(x, y, z) || world.leaves(x, y, z).isPresent()) {
            return true;
        }
        // What is kept from a dig is Kept's table, asked a row at a time between the reads of what breaks: a gate first,
        // which is no ground and holds no water back.
        if (world.isGate(x, y, z)) {
            return !Kept.NONE.keeps(Kept.Kind.GATE, Kept.Use.DIG);
        }
        // Farmland is a farm's, never a clear's - but where it's given up, a farm mission's chunk to flatten: live (field681),
        // the operator's flatten crew cut round the wheat of a farm the mission had superseded.
        boolean farmland = Kept.NONE.bars(Kept.Use.DIG, Kept.Kind.FARMLAND, world, x, y, z);
        boolean breaks = world.isSoil(x, y, z) && !farmland || world.isStone(x, y, z) || world.isGravel(x, y, z)
                || world.isCobblestone(x, y, z)
                || world.isSolid(x, y, z) && !farmland
                && world.hardness(x, y, z).filter(h -> h.ticks(Hardness.HAND) <= MAX_DIG_TICKS).isPresent();
        return breaks && !Kept.NONE.bars(Kept.Use.DIG, Kept.Kind.HOLDS_WATER, world, x, y, z);
    }

    /**
     * Whether breaking {@code block} would open a way in for water or lava: one beside it or above
     * it would flow into the hole. Live, digging by a pond flooded the camp's mine shaft, with
     * soldiers in it - the miner checked this for its own cuts, and the other digs didn't.
     */
    public static boolean letsInWater(WorldView world, BlockPos block) {
        int[][] sides = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}};
        for (int[] d : sides) {
            if (world.isHazard(block.x() + d[0], block.y() + d[1], block.z() + d[2])) {
                return true;
            }
        }
        return false;
    }

    /** The order a clear digs in: a tree from its foot up, then the ground from its top down. */
    static int order(WorldView world, BlockPos c) {
        boolean tree = world.isLog(c.x(), c.y(), c.z()) || world.leaves(c.x(), c.y(), c.z()).isPresent();
        return tree ? c.y() : 10_000 - c.y();
    }

    /**
     * The next block of {@code cover} to cut for a soldier at {@code soldier}: one not {@code excluded},
     * with a cell to stand in that its eyes reach it from - the lowest and nearest first.
     */
    public static Optional<Cut> next(WorldView world, List<BlockPos> cover, Position soldier, Set<BlockPos> excluded) {
        return next(world, cover, soldier, excluded, stand -> true);
    }

    /**
     * As {@link #next(WorldView, List, Position, Set)}, its stand one the soldier can {@code reach}:
     * live, the camp's last high block was handed out from a stand walled off on a diagonal, and the
     * upkeep stood at "1 left" for hours, each try a "no route" CANTCO.
     */
    public static Optional<Cut> next(WorldView world, List<BlockPos> cover, Position soldier, Set<BlockPos> excluded,
                                     Predicate<BlockPos> reach) {
        return next(world, cover, soldier, excluded, reach, c -> false);
    }

    /**
     * As {@link #next(WorldView, List, Position, Set, Predicate)}, standing on one of the force's own
     * {@code steps} counted as standing in a canopy: it cuts what it reaches from there, the step under
     * it too, and so its way down. A hump of ground is still dug from beside it, not from on it.
     */
    public static Optional<Cut> next(WorldView world, List<BlockPos> cover, Position soldier, Set<BlockPos> excluded,
                                     Predicate<BlockPos> reach, Predicate<BlockPos> steps) {
        Cut best = null;
        double bestScore = Double.MAX_VALUE;
        int lowest = cover.stream().mapToInt(c -> order(world, c)).min().orElse(0);
        // Where it stands, if it's somewhere to stand: up in a canopy already - climbed, or left there
        // by a cut below - it cuts what it reaches from there, and so its way down. Live, a soldier in
        // a canopy over the camp was sent to stands on the ground it had no way to, and stood an hour.
        BlockPos here = BlockPos.containing(soldier.x(), soldier.y(), soldier.z());
        // Or on its own step: live, a builder on its steps, sent to a stand beside the step under it,
        // built another to reach that - twenty steps in two minutes, each one more to dig.
        boolean canStandHere = Pathfinder.standable(world, here) && !excluded.contains(here)
                && (world.isLog(here.x(), here.y() - 1, here.z()) || world.leaves(here.x(), here.y() - 1, here.z()).isPresent()
                || steps.test(here.offset(0, -1, 0)));
        // Ground is dug a level at a time, the highest first: the top level's blocks are the only
        // ground on offer while any of them is left to dig, and they're taken in a sweep of the level,
        // not the nearest next (operator, 2026-11-13: clear one level before the next, no random walks).
        List<BlockPos> ground = cover.stream()
                .filter(c -> !excluded.contains(c) && !world.isLog(c.x(), c.y(), c.z()) && world.leaves(c.x(), c.y(), c.z()).isEmpty()
                        && !world.solidHere(c.x(), c.y() + 1, c.z()) && diggable(world, c.x(), c.y(), c.z()))
                .toList();
        // The force's own steps don't set the level while ground is left: a step put up to reach the
        // top is no top to reach. Live (field313), a builder's step a block over the hilltop's ground
        // became the level, it was sent to cut that step from beside it, put another, and went back
        // and forth between two stands for two minutes. A step over the level is cut from on it - its
        // way down - and the rest once the ground's gone (the rules of a clearing: scaffolding comes
        // down with the levels).
        List<BlockPos> real = ground.stream().filter(c -> !steps.test(c)).toList();
        int topLevel = (real.isEmpty() ? ground : real).stream().mapToInt(BlockPos::y).max().orElse(Integer.MIN_VALUE);
        List<BlockPos> level = ground.stream().filter(c -> c.y() == topLevel).toList();
        int minX = level.stream().mapToInt(BlockPos::x).min().orElse(0);
        int minZ = level.stream().mapToInt(BlockPos::z).min().orElse(0);
        int maxX = level.stream().mapToInt(BlockPos::x).max().orElse(0);
        Kept kept = Kept.ofBlocks(excluded); // built once, for every block's stand
        for (BlockPos block : cover) {
            // The list is the squad loop's, up to a cycle old: a block a squadmate has cut since is gone.
            if (excluded.contains(block) || !diggable(world, block.x(), block.y(), block.z())) {
                continue;
            }
            // Ground only from an open top - the digger won't take it otherwise - so the block over it
            // first: live, a soldier near a low block of a mound was handed it under one still there,
            // its digger refused it every try, and it said it couldn't clear the camp.
            boolean isGround = !world.isLog(block.x(), block.y(), block.z()) && world.leaves(block.x(), block.y(), block.z()).isEmpty();
            // A step over the level: only the one under its builder's feet, cut from on it.
            boolean stepOver = isGround && steps.test(block) && block.y() > topLevel;
            if (stepOver && !(canStandHere && block.equals(here.offset(0, -1, 0)))) {
                continue;
            }
            if (isGround && !stepOver && (world.solidHere(block.x(), block.y() + 1, block.z()) || block.y() != topLevel)) {
                continue;
            }
            // In digging order: past the best score, nothing later can beat it.
            if (!isGround && HEIGHT_WEIGHT * (order(world, block) - lowest) > bestScore) {
                break;
            }
            Optional<BlockPos> stand = canStandHere && safeFrom(world, here, block) && reach(here, block) <= REACH
                    ? Optional.of(here) : standFor(world, block, kept, reach);
            if (stand.isEmpty()) {
                continue;
            }
            BlockPos s = stand.get();
            double score = isGround ? sweep(block, minX, maxX, minZ)
                    : Math.hypot(s.x() + 0.5 - soldier.x(), s.z() + 0.5 - soldier.z()) + Math.abs(s.y() - soldier.y())
                    + HEIGHT_WEIGHT * (order(world, block) - lowest);
            if (score < bestScore) {
                best = new Cut(block, s, world.isLog(block.x(), block.y(), block.z()));
                bestScore = score;
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * A block's place in the sweep of its level: row by row from the level's north edge (least z),
     * each row walked the other way from the last - a boustrophedon, the shortest walk over a flat
     * level that visits every block - so the soldier's next block is beside its last.
     */
    static int sweep(BlockPos block, int minX, int maxX, int minZ) {
        int row = block.z() - minZ;
        int along = row % 2 == 0 ? block.x() - minX : maxX - block.x();
        return row * (maxX - minX + 1) + along;
    }

    /**
     * For the highest ground block of {@code cover} - the top layer, dug first - that no stand on
     * the ground reaches: a cut from a stand in the air beside it, at its own height less one, its
     * eyes level with it - a cell the soldier builds steps up to (operator, 2026-11-13: pillar up to
     * what's high, dig the top layer first). Beside it in a cell {@code within} allows, open for its
     * body. Its steps are dirt in the dig, and come down top first. Empty when there's none.
     */
    public static Optional<Cut> fromTheAir(WorldView world, List<BlockPos> cover, Set<BlockPos> excluded, Predicate<BlockPos> within) {
        return fromTheAir(world, cover, excluded, within, step -> false);
    }

    /**
     * As {@link #fromTheAir(WorldView, List, Set, Predicate)}, never for one of the force's own
     * {@code steps}: a step put up to reach the top is no top to reach. Live (field301), a builder on a
     * dirt tower two wide put a step to cut its top, was sent for that step from the other side, put
     * another, and went back for the first - two cells in turn for two minutes, the whole crew waiting
     * on the level. The steps come down with the ground under them (Clearing#next).
     */
    public static Optional<Cut> fromTheAir(WorldView world, List<BlockPos> cover, Set<BlockPos> excluded, Predicate<BlockPos> within,
                                           Predicate<BlockPos> steps) {
        int top = cover.stream().filter(b -> !excluded.contains(b) && !steps.test(b) && diggable(world, b.x(), b.y(), b.z())
                        && !world.isLog(b.x(), b.y(), b.z()) && world.leaves(b.x(), b.y(), b.z()).isEmpty())
                .mapToInt(BlockPos::y).max().orElse(Integer.MIN_VALUE);
        if (top == Integer.MIN_VALUE) {
            return Optional.empty();
        }
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (BlockPos block : cover) {
            if (block.y() != top || excluded.contains(block) || steps.test(block) || !diggable(world, block.x(), block.y(), block.z())
                    || world.solidHere(block.x(), block.y() + 1, block.z())) {
                continue;
            }
            for (int[] side : sides) {
                BlockPos stand = block.offset(side[0], -1, side[1]);
                if (!excluded.contains(stand) && within.test(stand) && !world.isSolid(stand.x(), stand.y(), stand.z())
                        && !world.isSolid(stand.x(), stand.y() + 1, stand.z()) && !world.isHazard(stand.x(), stand.y(), stand.z())) {
                    return Optional.of(new Cut(block, stand, false));
                }
            }
        }
        return Optional.empty();
    }

    /**
     * The nearest cell to {@code block} a soldier can stand in and reach it from. Ground is dug from
     * no more than a block below where it can be, as a hole is dug from its top: in the squad
     * simulation, a squadmate digging a stair up to one boxed in below was sent to stand in the box.
     * Not from above only: then a mound is climbed, on blocks put down, to dig its top. Never a cell {@code kept}
     * {@link Kept#holds holds}.
     */
    static Optional<BlockPos> standFor(WorldView world, BlockPos block, Kept kept) {
        return standFor(world, block, kept, stand -> true);
    }

    /** As {@link #standFor(WorldView, BlockPos, Kept)}, a stand the soldier can {@code reach}. */
    static Optional<BlockPos> standFor(WorldView world, BlockPos block, Kept kept, Predicate<BlockPos> reach) {
        boolean ground = !world.isLog(block.x(), block.y(), block.z()) && world.leaves(block.x(), block.y(), block.z()).isEmpty();
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -STAND_ACROSS; dx <= STAND_ACROSS; dx++) {
            for (int dz = -STAND_ACROSS; dz <= STAND_ACROSS; dz++) {
                for (int dy = -(int) Math.ceil(REACH + EYE_HEIGHT); dy <= 1; dy++) {
                    BlockPos stand = block.offset(dx, dy, dz);
                    // On the ground, not on the tree: never on the log being cut, nor up in a canopy.
                    if (kept.holds(stand.x(), stand.y(), stand.z()) || !Pathfinder.standable(world, stand) || !reach.test(stand) || !safeFrom(world, stand, block)
                            || world.isLog(stand.x(), stand.y() - 1, stand.z()) || world.leaves(stand.x(), stand.y() - 1, stand.z()).isPresent()) {
                        continue;
                    }
                    double distance = reach(stand, block) + (ground && stand.y() < block.y() - 1 ? REACH : 0);
                    if (reach(stand, block) <= REACH && distance < bestDistance) {
                        best = stand;
                        bestDistance = distance;
                    }
                }
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * Whether {@code block} is safe to dig from {@code stand} (operator, 2026-11-13: dig toward what's
     * known). Straight down - the block it stands on - only onto known ground: solid under it, and no
     * water or lava, so the drop is one block. Straight up - its own column overhead - only with
     * nothing over the block that falls: sand or gravel would come down on its head. To the side
     * always: what's beside it the world knows, and a cut that would let water in is never made.
     */
    static boolean safeFrom(WorldView world, BlockPos stand, BlockPos block) {
        if (stand.x() != block.x() || stand.z() != block.z()) {
            return true;
        }
        if (block.y() == stand.y() - 1) {
            // Never the tree it stands on: a log or leaves is cut from the ground beside it. Nor
            // onto farmland: landing on it from a block up tramples it - in the squad simulation a
            // farmer dug the dirt over its plot from on top, and fell onto the farmland under it.
            boolean tree = world.isLog(block.x(), block.y(), block.z()) || world.leaves(block.x(), block.y(), block.z()).isPresent();
            return !tree && world.isSolid(block.x(), block.y() - 1, block.z()) && !world.isHazard(block.x(), block.y() - 1, block.z())
                    && !world.isFarmland(block.x(), block.y() - 1, block.z());
        }
        return block.y() > stand.y() && !world.falls(block.x(), block.y() + 1, block.z());
    }

    /** From the eyes of a soldier standing in {@code stand} to the nearest point of {@code block}. */
    static double reach(BlockPos stand, BlockPos block) {
        double ex = stand.x() + 0.5, ey = stand.y() + EYE_HEIGHT, ez = stand.z() + 0.5;
        double dx = ex - Math.clamp(ex, block.x(), block.x() + 1);
        double dy = ey - Math.clamp(ey, block.y(), block.y() + 1);
        double dz = ez - Math.clamp(ez, block.z(), block.z() + 1);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
