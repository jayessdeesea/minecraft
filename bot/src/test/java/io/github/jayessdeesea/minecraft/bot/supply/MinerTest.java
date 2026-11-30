package io.github.jayessdeesea.minecraft.bot.supply;

import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.nav.Goal;
import io.github.jayessdeesea.minecraft.bot.nav.Pathfinder;
import io.github.jayessdeesea.minecraft.bot.world.Hardness;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.bot.world.TrackedEntity;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import io.github.jayessdeesea.minecraft.protocol.BlockFace;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A soldier cutting a spiral staircase down, against a server that breaks a block a tick after it's told. */
class MinerTest {

    private static final int GROUND = 64;
    private static final BlockPos HEAD = new BlockPos(0, GROUND, 0);

    private final Set<BlockPos> dug = new HashSet<>();
    private final Set<BlockPos> water = new HashSet<>();
    private final Set<BlockPos> ore = new HashSet<>();
    /** Of the ore, the cells that are diamond: an iron pickaxe's, tier 2. */
    private final Set<BlockPos> diamonds = new HashSet<>();
    /** The miner {@link #dig} last ran, for what it noted. */
    private Miner last;
    private final Set<BlockPos> tree = new HashSet<>();
    /** An open cave, and the blocks put into it. */
    private final Set<BlockPos> cave = new HashSet<>();
    private final Set<BlockPos> placed = new HashSet<>();
    /** Chests standing - a stash in the store's recess. */
    private final Set<BlockPos> chests = new HashSet<>();
    /** Crafting tables standing in the world, till dug. */
    private final Set<BlockPos> tables = new HashSet<>();
    private final List<Runnable> answers = new ArrayList<>();

    private final WorldView world = new WorldView() {
        @Override
        public boolean isSolid(int x, int y, int z) {
            BlockPos cell = new BlockPos(x, y, z);
            return tree.contains(cell) || placed.contains(cell) || chests.contains(cell) && !dug.contains(cell) || tables.contains(cell) && !dug.contains(cell)
                    || y < GROUND && !dug.contains(cell) && !water.contains(cell) && !cave.contains(cell);
        }

        @Override
        public Optional<io.github.jayessdeesea.minecraft.bot.world.Workstation> workstation(int x, int y, int z) {
            BlockPos cell = new BlockPos(x, y, z);
            return tables.contains(cell) && !dug.contains(cell) ? Optional.of(io.github.jayessdeesea.minecraft.bot.world.Workstation.CRAFTING_TABLE)
                    : Optional.empty();
        }

        @Override
        public Optional<String> leaves(int x, int y, int z) {
            BlockPos cell = new BlockPos(x, y, z);
            return tree.contains(cell) && !(x == 3 && z == 0) ? Optional.of("oak") : Optional.empty();
        }

        @Override
        public boolean isLog(int x, int y, int z) {
            return x == 3 && z == 0 && tree.contains(new BlockPos(x, y, z));
        }

        @Override
        public boolean isChest(int x, int y, int z) {
            return chests.contains(new BlockPos(x, y, z)) && !dug.contains(new BlockPos(x, y, z));
        }

        @Override
        public boolean isHazard(int x, int y, int z) {
            return water.contains(new BlockPos(x, y, z));
        }

        @Override
        public Optional<Hardness> hardness(int x, int y, int z) {
            return !isSolid(x, y, z) ? Optional.empty()
                    : isOre(x, y, z) ? Optional.of(new Hardness(3.0, diamonds.contains(new BlockPos(x, y, z)) ? 2 : 1)) : Optional.of(new Hardness(0.5, Hardness.HAND));
        }

        @Override
        public boolean isOre(int x, int y, int z) {
            BlockPos cell = new BlockPos(x, y, z);
            return ore.contains(cell) && !dug.contains(cell);
        }

        @Override
        public List<TrackedEntity> nearbyHostiles(Position center, double radius) {
            return List.of();
        }
    };

    private final PlaySession session = (PlaySession) Proxy.newProxyInstance(PlaySession.class.getClassLoader(),
            new Class<?>[]{PlaySession.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "startDigging", "selectHotbarSlot", "swapWithHotbar" -> {
                    }
                    case "useBlockFace" -> {
                        BlockFace face = (BlockFace) args[3];
                        BlockPos cell = new BlockPos((int) args[0] + face.dx, (int) args[1] + face.dy, (int) args[2] + face.dz);
                        answers.add(() -> placed.add(cell));
                    }
                    case "finishDigging" -> {
                        BlockPos cell = new BlockPos((int) args[0], (int) args[1], (int) args[2]);
                        answers.add(() -> dug.add(cell));
                    }
                    default -> throw new AssertionError("unexpected " + method.getName());
                }
                return null;
            });

    private Miner.Progress dig(Staircase stairs, int ticks) {
        return dig(stairs, ticks, new Inventory());
    }

    private Miner.Progress dig(Staircase stairs, int ticks, Inventory inventory) {
        return dig(stairs, ticks, inventory, new Position(0.5, GROUND, 0.5));
    }

    private Miner.Progress dig(Staircase stairs, int ticks, Inventory inventory, Position from) {
        Miner miner = new Miner("Alice", session, inventory);
        last = miner;
        Position soldier = from;
        Miner.Progress progress = null;
        for (int tick = 0; tick < ticks; tick++) {
            answers.forEach(Runnable::run);
            answers.clear();
            progress = miner.tick(soldier, world, stairs, true);
            if (!(progress instanceof Miner.Progress.Working)) {
                break;
            }
            soldier = miner.standAt().orElse(soldier); // walks there at once
        }
        return progress;
    }

    /** A well to the standard is cut to its landing, walkable both ways, its 2x2 pillar standing. */
    @Test
    void aWellIsCutAndWalkableBothWaysItsPillarStanding() {
        Staircase well = Staircase.wellAt(world, 0, 0, GROUND, GROUND - 16).orElseThrow();
        assertEquals(48, well.bottom(), "the landing at y=48, the deepest twelve under the 52 asked");

        assertInstanceOf(Miner.Progress.Done.class, dig(well, 60000, new Inventory(), new Position(well.head().x() + 0.5, well.head().y(), well.head().z() + 0.5)));

        BlockPos bottom = well.step(well.steps() - 1);
        assertEquals(new BlockPos(9, 48, 6), bottom);
        assertTrue(Pathfinder.find(world, well.head(), new Goal(bottom.x() + 0.5, bottom.y(), bottom.z() + 0.5, 0.4, 0), 5000).reachesGoal(),
                "down the well");
        assertTrue(Pathfinder.find(world, bottom, new Goal(well.head().x() + 0.5, well.head().y(), well.head().z() + 0.5, 0.4, 0), 5000).reachesGoal(),
                "and back up");
        for (int y = bottom.y(); y < GROUND; y++) {
            for (int x = 7; x <= 8; x++) {
                for (int z = 7; z <= 8; z++) {
                    assertTrue(world.isSolid(x, y, z), "the pillar at " + x + "," + y + "," + z);
                }
            }
        }
    }

    /**
     * The stair cutter keeps its well whole (operator, 2026-11-15): a gap in the pillar and a hole in
     * the wall beside a step - a cave's mouth - are filled as it passes, in cobblestone.
     */
    @Test
    void holesInTheWellsPillarAndWallsAreFilledAsTheStairsAreCut() {
        Staircase well = Staircase.wellAt(world, 0, 0, GROUND, GROUND - 16).orElseThrow();
        BlockPos step = well.step(4);
        BlockPos pillarGap = java.util.stream.Stream.of(step.offset(1, 0, 0), step.offset(-1, 0, 0), step.offset(0, 0, 1), step.offset(0, 0, -1))
                .filter(c -> well.inPillar(c.x(), c.z())).findFirst().orElseThrow();
        // Out of the shaft from the step: east if it's on the east side, west if west, else north or south.
        int lx = step.x(), lz = step.z();
        BlockPos wallHole = lx == 9 ? step.offset(1, 0, 0) : lx == 6 ? step.offset(-1, 0, 0) : lz == 6 ? step.offset(0, 0, -1) : step.offset(0, 0, 1);
        cave.add(pillarGap);
        cave.add(wallHole);
        Inventory stone = new Inventory();
        stone.setSlot(Inventory.MAIN_FIRST, new int[]{IntStream.range(0, 4096)
                .filter(id -> ItemClassRegistry.classOf(id).equals(Optional.of(ItemClassRegistry.ItemClass.COBBLESTONE))).findFirst().orElseThrow(), 64});

        dig(well, 60000, stone, new Position(well.head().x() + 0.5, well.head().y(), well.head().z() + 0.5));

        assertTrue(placed.contains(pillarGap), "the pillar's gap at " + pillarGap + " filled");
        assertTrue(placed.contains(wallHole), "the wall's hole at " + wallHole + " filled");
    }

    /** Ore in the well's wall is mined, and its cell put back once the vein's done, so the well stays closed. */
    /**
     * A vein off a tunnel, taken, is backfilled with what's carried - the strip itself left open (the
     * rules of a mine: the whole vein, then backfilled; the grid's strips kept).
     */
    @Test
    void oreOffATunnelIsMinedAndItsHoleFilledTheTunnelLeftOpen() {
        Staircase stairs = new Staircase(HEAD, GROUND - 20);
        Staircase.Cut cut = stairs.cuts().stream().filter(c -> c.tunnel() == 1).toList().get(3);
        Staircase.Cut next = stairs.cuts().stream().filter(c -> c.tunnel() == 1).toList().get(4);
        int sx = next.feet().z() - cut.feet().z(), sz = cut.feet().x() - next.feet().x();
        BlockPos vein = cut.feet().offset(sx, 1, sz);
        ore.add(vein);
        Inventory kit = new Inventory();
        kit.setSlot(Inventory.HOTBAR_FIRST, new int[]{pickaxe(1), 1});
        kit.setSlot(Inventory.MAIN_FIRST, new int[]{IntStream.range(0, 4096)
                .filter(id -> ItemClassRegistry.classOf(id).equals(Optional.of(ItemClassRegistry.ItemClass.COBBLESTONE))).findFirst().orElseThrow(), 64});

        dig(stairs, 120000, kit, new Position(0.5, GROUND, 0.5));

        assertTrue(dug.contains(vein), "the ore at " + vein + " mined");
        assertTrue(placed.contains(vein), "and its hole filled back: " + placed);
        assertTrue(cut.cells().stream().noneMatch(placed::contains), "the strip itself left open");
    }

    /**
     * A table standing in a step of the stairs is in the way and is cut; only a recess's is left.
     * Live (field324), the camp's stairs were laid through its workshop's table, and the miner stood
     * at step 1 of 184.
     */
    @Test
    void aTableInAStepIsCutNotLeftStanding() {
        Staircase stairs = new Staircase(HEAD, GROUND - 20);
        BlockPos table = stairs.cells(1).get(1);
        tables.add(table);

        dig(stairs, 20000);

        assertTrue(dug.contains(table), "the table in step 1 at " + table + " cut");
    }

    @Test
    void oreInTheWellsWallIsMinedAndItsCellPutBack() {
        Staircase well = Staircase.wellAt(world, 0, 0, GROUND, GROUND - 16).orElseThrow();
        BlockPos step = well.step(4);
        BlockPos vein = step.x() == 9 ? step.offset(1, 0, 0) : step.x() == 6 ? step.offset(-1, 0, 0) : step.z() == 6 ? step.offset(0, 0, -1) : step.offset(0, 0, 1);
        ore.add(vein);
        Inventory kit = new Inventory();
        kit.setSlot(Inventory.HOTBAR_FIRST, new int[]{pickaxe(1), 1});
        kit.setSlot(Inventory.MAIN_FIRST, new int[]{IntStream.range(0, 4096)
                .filter(id -> ItemClassRegistry.classOf(id).equals(Optional.of(ItemClassRegistry.ItemClass.COBBLESTONE))).findFirst().orElseThrow(), 64});

        dig(well, 60000, kit, new Position(well.head().x() + 0.5, well.head().y(), well.head().z() + 0.5));

        assertTrue(dug.contains(vein), "the ore at " + vein + " mined");
        assertTrue(placed.contains(vein), "and its cell put back");
    }

    @Test
    void cutsEveryStepAndTheStairsAreWalkableBothWays() {
        Staircase stairs = new Staircase(HEAD, GROUND - 12);

        assertInstanceOf(Miner.Progress.Done.class, dig(stairs, 30000));

        BlockPos bottom = stairs.step(stairs.steps() - 1);
        assertEquals(GROUND - 12, bottom.y());
        assertTrue(Pathfinder.find(world, HEAD, new Goal(bottom.x() + 0.5, bottom.y(), bottom.z() + 0.5, 0.4, 0), 5000).reachesGoal(),
                "down the stairs");
        assertTrue(Pathfinder.find(world, bottom, new Goal(HEAD.x() + 0.5, HEAD.y(), HEAD.z() + 0.5, 0.4, 0), 5000).reachesGoal(),
                "and back up");
        assertTrue(world.isSolid(0, GROUND - 6, 0), "the pillar stands");
    }

    @Test
    void stopsShortOfWaterBesideAStep() {
        Staircase stairs = new Staircase(HEAD, GROUND - 12);
        BlockPos beside = stairs.step(4).offset(0, 0, -1);
        water.add(beside);

        Miner.Progress progress = dig(stairs, 3000);

        assertInstanceOf(Miner.Progress.Stopped.class, progress);
        assertTrue(((Miner.Progress.Stopped) progress).why().contains("water or lava"), progress.toString());
        assertTrue(!dug.containsAll(stairs.cells(4)), "the step by the water stays uncut");
    }

    /**
     * Stairs cut to the bottom and flooded since, from step 5 down: the stairs are closed at the water and it's said, not
     * walked into - nobody sent to a stand under water, again and again (docs/military-doctrine.md, water or lava a cut meets).
     */
    @Test
    void stairsFloodedAfterTheyWereCutAreClosedAtTheWater() {
        Staircase stairs = new Staircase(HEAD, GROUND - 12);
        for (int k = 0; k < stairs.steps(); k++) {
            dug.addAll(stairs.cells(k));
            if (k >= 4) {
                water.addAll(stairs.cells(k));
            }
        }

        Miner.Progress progress = dig(stairs, 3000);

        assertInstanceOf(Miner.Progress.Stopped.class, progress);
        assertTrue(((Miner.Progress.Stopped) progress).why().contains("beside step 5"), progress.toString());
    }

    /** Stairs closed for water beside a step, and the water gone since (drained, blocked, the mine resumed): its cutter cuts on. */
    @Test
    void stairsClosedForWaterAreCutOnOnceTheWaterIsGone() {
        Staircase stairs = new Staircase(HEAD, GROUND - 12);
        water.add(stairs.step(4).offset(0, 0, -1));
        assertInstanceOf(Miner.Progress.Stopped.class, dig(stairs, 3000));
        Miner closed = last;

        water.clear();
        Position at = new Position(0.5, GROUND, 0.5);
        Miner.Progress progress = null;
        for (int tick = 0; tick < 30000 && !(progress instanceof Miner.Progress.Done); tick++) {
            answers.forEach(Runnable::run);
            answers.clear();
            progress = closed.tick(at, world, stairs, true);
            assertTrue(!(progress instanceof Miner.Progress.Stopped), "closed again at tick " + tick + ": " + progress);
            at = closed.standAt().orElse(at);
        }
        assertInstanceOf(Miner.Progress.Done.class, progress, "cut to the bottom");
    }

    @Test
    void minesOreBesideTheStairsWithAPickaxeGoodEnoughButLeavesWhatItCantHarvest() {
        Staircase stairs = new Staircase(HEAD, GROUND - 6);
        BlockPos vein = stairs.step(4).offset(0, 0, 0);
        // Outside the 3x3: two blocks out from the pillar, beside step 4's feet (step 2's side is its alcove).
        BlockPos beside = new BlockPos(stairs.step(4).x() + Integer.signum(stairs.step(4).x() - HEAD.x()) * 1,
                stairs.step(4).y(), stairs.step(4).z() + (stairs.step(4).x() == HEAD.x() ? Integer.signum(stairs.step(4).z() - HEAD.z()) : 0));
        ore.add(beside);
        Inventory stonePickaxe = new Inventory();
        stonePickaxe.setSlot(Inventory.HOTBAR_FIRST, new int[]{pickaxe(1), 1});

        assertInstanceOf(Miner.Progress.Done.class, dig(stairs, 30000, stonePickaxe));
        assertTrue(dug.contains(beside), "the ore at " + beside + " beside " + vein + " is mined");

        dug.clear();
        assertInstanceOf(Miner.Progress.Done.class, dig(stairs, 30000));
        assertTrue(!dug.contains(beside), "bare-handed, ore that drops nothing is left");
    }

    @Test
    void atTheBottomTheTunnelsAreCutAndOneMeetingWaterIsGivenUpAlone() {
        Staircase stairs = new Staircase(HEAD, GROUND - 6);
        List<Staircase.Cut> cuts = stairs.cuts();
        BlockPos besideBranch = cuts.stream().filter(c -> c.tunnel() == 1).toList().get(3).feet();
        water.add(new BlockPos(besideBranch.x(), besideBranch.y() + 2, besideBranch.z())); // above the branch's fourth head cell

        assertInstanceOf(Miner.Progress.Done.class, dig(stairs, 60000));

        Staircase.Cut lastMain = cuts.stream().filter(c -> c.tunnel() == 0).reduce((a, b) -> b).orElseThrow();
        assertTrue(dug.containsAll(lastMain.cells()), "the main tunnel is cut to its end");
        assertTrue(cuts.stream().filter(c -> c.tunnel() == 2).allMatch(c -> dug.containsAll(c.cells())), "the other branch at the same root is cut");
        assertTrue(!dug.contains(besideBranch), "the branch by the water stops short of it");
        BlockPos bottom = stairs.step(stairs.steps() - 1);
        assertTrue(cuts.stream().filter(c -> c.tunnel() >= 0).allMatch(c -> Math.abs(c.feet().x() - HEAD.x()) > 1 || Math.abs(c.feet().z() - HEAD.z()) > 1),
                "no tunnel back through the shaft");
        assertEquals(bottom.y(), lastMain.feet().y(), "level with the last step");
    }

    /**
     * A branch over an open cave is floored with cobblestone from the cell before it and cut on, not
     * given up: live, every branch of the mine met a cave, and nobody mined at night.
     */
    @Test
    void aTunnelOverACaveIsFlooredAndCutOn() {
        Staircase stairs = new Staircase(HEAD, GROUND - 6);
        List<Staircase.Cut> branch = stairs.cuts().stream().filter(c -> c.tunnel() == 1).toList();
        // A cave under the branch's third and fourth cells: their floors and two below them open.
        for (Staircase.Cut c : branch.subList(2, 4)) {
            for (int down = 1; down <= 3; down++) {
                cave.add(c.feet().offset(0, -down, 0));
            }
        }

        assertInstanceOf(Miner.Progress.Done.class, dig(stairs, 60000, carrying(64)));

        assertTrue(branch.subList(2, 4).stream().allMatch(c -> placed.contains(c.feet().offset(0, -1, 0))), "the gap floored: " + placed);
        assertTrue(dug.containsAll(branch.getLast().cells()), "and the branch cut to its end");
    }

    /**
     * A step over an open cave is floored and the stairs go on: live, the stairs met a cave at step
     * 11 and stopped, and the mine under it was out of everyone's reach for an hour.
     */
    @Test
    void aStepOverACaveIsFlooredAndTheStairsGoOn() {
        Staircase stairs = new Staircase(HEAD, GROUND - 6);
        List<Staircase.Cut> steps = stairs.cuts().stream().filter(c -> c.tunnel() < 0).toList();
        Staircase.Cut over = steps.get(3);
        for (int down = 1; down <= 3; down++) {
            cave.add(over.feet().offset(0, -down, 0));
        }

        assertInstanceOf(Miner.Progress.Done.class, dig(stairs, 60000, carrying(64)));

        assertTrue(placed.contains(over.feet().offset(0, -1, 0)), "the gap under the step floored: " + placed);
        assertTrue(dug.containsAll(steps.getLast().cells()), "and the stairs cut to the bottom");
    }

    /**
     * A step over a hollow nothing bridges - no solid within two blocks of the gap - stops the stairs. Today's answer,
     * told by its words; commit 2 of backlog/cantco-register.md types it {@code Stopped(HOLLOW)}.
     */
    @Test
    void aStepOverAHollowNothingBridgesStopsTheStairs() {
        Staircase stairs = new Staircase(HEAD, GROUND - 6);
        BlockPos gap = stairs.cuts().stream().filter(c -> c.tunnel() < 0).toList().get(3).feet().offset(0, -1, 0);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = 0; dy <= 2; dy++) {
                    cave.add(gap.offset(dx, -dy, dz));
                }
            }
        }

        Miner.Progress progress = dig(stairs, 60000, carrying(64));

        assertInstanceOf(Miner.Progress.Stopped.class, progress);
        assertTrue(((Miner.Progress.Stopped) progress).why().contains("nothing solid within two blocks"), progress.toString());
    }

    /** With no more than {@link Miner#FLOOR_RESERVE} blocks carried, the step over a cave stops: today's answer, typed {@code UNFLOORED} by commit 2. */
    @Test
    void aStepOverACaveWithFourBlocksCarriedStopsTheStairs() {
        Staircase stairs = new Staircase(HEAD, GROUND - 6);
        BlockPos gap = stairs.cuts().stream().filter(c -> c.tunnel() < 0).toList().get(3).feet().offset(0, -1, 0);
        IntStream.range(0, 3).forEach(down -> cave.add(gap.offset(0, -down, 0)));

        Miner.Progress progress = dig(stairs, 60000, carrying(Miner.FLOOR_RESERVE));

        assertInstanceOf(Miner.Progress.Stopped.class, progress);
        assertTrue(((Miner.Progress.Stopped) progress).why().contains("no more than 4 blocks carried"), progress.toString());
    }

    private static Inventory carrying(int cobblestone) {
        Inventory inventory = new Inventory();
        inventory.setSlot(Inventory.MAIN_FIRST, new int[]{IntStream.range(0, 4096)
                .filter(id -> ItemClassRegistry.nameOf(id).equals(Optional.of("cobblestone"))).findFirst().orElseThrow(), cobblestone});
        return inventory;
    }

    /**
     * A gap in a wide cave with no solid block beside it, the stand diagonal to it - as live, off the
     * stairs' last step into the main tunnel: a block goes beside the gap first, against the stand's
     * floor it touches, and the gap against that.
     */
    @Test
    void aGapWithNothingBesideItIsBridgedFromTheBlockNextToIt() {
        // The stand on (1, 64, 1), its floor at y=63; the gap under (0, 64, 0), diagonal to it.
        BlockPos stand = new BlockPos(1, GROUND, 1), feet = new BlockPos(0, GROUND, 0), gap = feet.offset(0, -1, 0);
        Staircase.Cut cut = new Staircase.Cut(stand, List.of(feet.offset(0, 1, 0), feet), 0);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = 1; dy <= 3; dy++) {
                    if (!(dx == 1 && dz == 1 && dy == 1)) { // the stand's floor stays
                        cave.add(new BlockPos(dx, GROUND - dy, dz));
                    }
                }
            }
        }

        Optional<Miner.Bridge> first = Miner.bridgeable(world, cut);
        assertTrue(first.isPresent(), "a way to build out to the gap");
        assertTrue(!first.get().cell().equals(gap) && Math.abs(first.get().cell().x() - gap.x()) + Math.abs(first.get().cell().z() - gap.z()) == 1,
                "a block beside the gap first: " + first.get());
        placed.add(first.get().cell());
        assertEquals(gap, Miner.bridgeable(world, cut).orElseThrow().cell(), "then the gap, against it");
    }

    /**
     * With nothing to floor a cave with, the tunnel over it waits rather than being given up: the
     * mine's other tunnels are cut meanwhile, and the stone they give floors it after.
     */
    @Test
    void aTunnelOverACaveWaitsForBlocksToFloorItRatherThanBeingGivenUp() {
        Staircase stairs = new Staircase(HEAD, GROUND - 6);
        List<Staircase.Cut> branch = stairs.cuts().stream().filter(c -> c.tunnel() == 1).toList();
        cave.add(branch.get(2).feet().offset(0, -1, 0));
        Inventory inventory = new Inventory();
        Miner miner = new Miner("Alice", session, inventory);
        Position soldier = new Position(0.5, GROUND, 0.5);
        for (int tick = 0; tick < 60000; tick++) {
            answers.forEach(Runnable::run);
            answers.clear();
            // The stone the other tunnels give, carried once some are cut.
            if (dug.size() > 40 && inventory.count(ItemClassRegistry.ItemClass.COBBLESTONE) == 0 && placed.isEmpty()) {
                inventory.setSlot(Inventory.MAIN_FIRST, new int[]{IntStream.range(0, 4096)
                        .filter(id -> ItemClassRegistry.nameOf(id).equals(Optional.of("cobblestone"))).findFirst().orElseThrow(), 8});
            }
            if (!(miner.tick(soldier, world, stairs, true) instanceof Miner.Progress.Working)) {
                break;
            }
            soldier = miner.standAt().orElse(soldier);
        }

        assertTrue(placed.contains(branch.get(2).feet().offset(0, -1, 0)), "the cave floored once it had the stone");
        assertTrue(dug.containsAll(branch.getLast().cells()), "and the branch cut to its end");
    }

    /**
     * Its last blocks aren't laid in a cave's floor: with no more than {@link Miner#FLOOR_RESERVE}, the
     * tunnel over it waits - they're what it climbs or bridges its way out with. Live, a miner floored a
     * cave with all four it carried and was stranded between its holes the night through.
     */
    @Test
    void aMinersLastBlocksArentLaidInACavesFloor() {
        Staircase stairs = new Staircase(HEAD, GROUND - 6);
        List<Staircase.Cut> branch = stairs.cuts().stream().filter(c -> c.tunnel() == 1).toList();
        BlockPos gap = branch.get(2).feet().offset(0, -1, 0);
        cave.add(gap);
        Inventory inventory = carrying(Miner.FLOOR_RESERVE);
        Miner miner = new Miner("Alice", session, inventory);
        Position soldier = new Position(0.5, GROUND, 0.5);
        for (int tick = 0; tick < 60000; tick++) {
            answers.forEach(Runnable::run);
            answers.clear();
            if (!(miner.tick(soldier, world, stairs, true) instanceof Miner.Progress.Working)) {
                break;
            }
            soldier = miner.standAt().orElse(soldier);
        }

        assertTrue(!placed.contains(gap), "the cave not floored with its last blocks: " + placed);
        assertTrue(!dug.containsAll(branch.getLast().cells()), "the branch over it waits");
    }

    /**
     * A mine long cut is worked again for its ore: ore in sight of a tunnel the miner cut before -
     * passed by, or one it couldn't harvest then - is mined before the mine counts as done. Live,
     * no miner mined ore in twelve runs: the tunnels were cut, and nobody went back down them.
     */
    @Test
    void aMineAlreadyCutIsWorkedForTheOreInSightOfItsTunnels() {
        Staircase stairs = new Staircase(HEAD, GROUND - 20);
        assertInstanceOf(Miner.Progress.Done.class, dig(stairs, 120000));
        BlockPos above = stairs.cuts().stream().filter(c -> c.tunnel() == 1).toList().get(3).feet().offset(0, Staircase.TUNNEL_HEIGHT, 0);
        dug.remove(above);
        ore.add(above);
        Inventory stonePickaxe = new Inventory();
        stonePickaxe.setSlot(Inventory.HOTBAR_FIRST, new int[]{pickaxe(1), 1});

        Miner miner = new Miner("Alice", session, stonePickaxe);
        assertInstanceOf(Miner.Progress.Done.class, miner.tick(new Position(0.5, GROUND, 0.5), world, stairs, true),
                "from the top, the mine reads done: the squad holds the top");

        BlockPos landing = stairs.step(stairs.steps() - 1);
        assertInstanceOf(Miner.Progress.Done.class, dig(stairs, 60000, stonePickaxe, new Position(landing.x() + 0.5, landing.y(), landing.z() + 0.5)));
        assertTrue(dug.contains(above), "from the bottom, the ore over branch 1 at " + above + " is mined");
    }

    /**
     * Ore its pickaxe gets nothing from is left in the rock and noted, for a soldier with the pickaxe to come back for
     * (operator, 2026-11-22: if you only have wood, leave the diamonds there, make a note, and we will come back). A
     * diamond over a branch, a stone pickaxe carried: not dug, and noted once with the tier it wants. With an iron
     * pickaxe it's taken.
     */
    @Test
    void oreItsPickaxeGetsNothingFromIsLeftAndNoted() {
        Staircase stairs = new Staircase(HEAD, GROUND - 20);
        assertInstanceOf(Miner.Progress.Done.class, dig(stairs, 120000));
        BlockPos above = stairs.cuts().stream().filter(c -> c.tunnel() == 1).toList().get(3).feet().offset(0, Staircase.TUNNEL_HEIGHT, 0);
        dug.remove(above);
        ore.add(above);
        diamonds.add(above);
        BlockPos landing = stairs.step(stairs.steps() - 1);
        Position bottom = new Position(landing.x() + 0.5, landing.y(), landing.z() + 0.5);
        Inventory stonePickaxe = new Inventory();
        stonePickaxe.setSlot(Inventory.HOTBAR_FIRST, new int[]{pickaxe(1), 1});

        assertInstanceOf(Miner.Progress.Done.class, dig(stairs, 60000, stonePickaxe, bottom));
        assertTrue(!dug.contains(above), "the diamond at " + above + " left in the rock");
        assertEquals(List.of(new Miner.OreLeft(above, 2)), last.takeOreLeft(), "noted once, with the pickaxe it wants");
        assertEquals(List.of(), last.takeOreLeft(), "and not again");

        Inventory ironPickaxe = new Inventory();
        ironPickaxe.setSlot(Inventory.HOTBAR_FIRST, new int[]{pickaxe(2), 1});
        assertInstanceOf(Miner.Progress.Done.class, dig(stairs, 60000, ironPickaxe, bottom));
        assertTrue(dug.contains(above), "with an iron pickaxe, taken");
        assertEquals(List.of(), last.takeOreLeft(), "nothing to note");
    }

    /**
     * A tunnel is not cut through ore its pickaxe gets nothing from: cut as rock, a diamond in a branch's way was broken for
     * nothing. The branch is given up at it and the diamond noted; the rest of the mine is cut.
     */
    @Test
    void aTunnelIsNotCutThroughOreItsPickaxeGetsNothingFrom() {
        Staircase stairs = new Staircase(HEAD, GROUND - 20);
        BlockPos inTheWay = stairs.cuts().stream().filter(c -> c.tunnel() == 1).toList().get(3).feet();
        ore.add(inTheWay);
        diamonds.add(inTheWay);
        Inventory stonePickaxe = new Inventory();
        stonePickaxe.setSlot(Inventory.HOTBAR_FIRST, new int[]{pickaxe(1), 1});

        assertInstanceOf(Miner.Progress.Done.class, dig(stairs, 120000, stonePickaxe));

        assertTrue(!dug.contains(inTheWay), "the diamond in branch 1's way at " + inTheWay + " not broken");
        assertTrue(last.takeOreLeft().contains(new Miner.OreLeft(inTheWay, 2)), "and noted");
        BlockPos elsewhere = stairs.cuts().stream().filter(c -> c.tunnel() == 2).toList().get(3).feet();
        assertTrue(dug.contains(elsewhere), "branch 2 cut all the same, at " + elsewhere);
    }

    /**
     * A vein running back into the wall is followed: the block touching the tunnel opens the next,
     * and that one the next, while they're in reach (operator, 2026-11-15: coal and copper left
     * behind).
     */
    @Test
    void aVeinIsFollowedIntoTheWallWhileItsInReach() {
        Staircase stairs = new Staircase(HEAD, GROUND - 20);
        assertInstanceOf(Miner.Progress.Done.class, dig(stairs, 120000));
        Staircase.Cut cut = stairs.cuts().stream().filter(c -> c.tunnel() == 1).toList().get(3);
        Staircase.Cut next = stairs.cuts().stream().filter(c -> c.tunnel() == 1).toList().get(4);
        // Out of the branch's side, at head height: across the branch from the way it runs.
        int sx = next.feet().z() - cut.feet().z(), sz = cut.feet().x() - next.feet().x();
        BlockPos first = cut.feet().offset(sx, 1, sz), second = first.offset(sx, 0, sz);
        for (BlockPos vein : List.of(first, second)) {
            dug.remove(vein);
            ore.add(vein);
        }
        Inventory stonePickaxe = new Inventory();
        stonePickaxe.setSlot(Inventory.HOTBAR_FIRST, new int[]{pickaxe(1), 1});

        BlockPos landing = stairs.step(stairs.steps() - 1);
        assertInstanceOf(Miner.Progress.Done.class, dig(stairs, 60000, stonePickaxe, new Position(landing.x() + 0.5, landing.y(), landing.z() + 0.5)));
        assertTrue(dug.contains(first), "the vein's first block, touching the branch, at " + first);
        assertTrue(dug.contains(second), "and the one behind it, opened by the first, at " + second);
    }

    /**
     * Four miners on one mine, each its share (operator, 2026-11-15: they stood on one another): the
     * whole mine is cut, each cuts only in its own tunnels, and no two ever stand on one cell, cutting
     * or waiting. Those whose stretch the main tunnel hasn't reached wait on steps of their own.
     */
    @Test
    void fourMinersShareOneMineAndNeverStandOnOneAnother() {
        Staircase stairs = new Staircase(HEAD, GROUND - 6);
        int miners = 4;
        List<Miner> crew = new ArrayList<>();
        List<Position> at = new ArrayList<>();
        List<Set<BlockPos>> cutBy = new ArrayList<>();
        for (int m = 0; m < miners; m++) {
            Set<BlockPos> mine = new HashSet<>();
            cutBy.add(mine);
            crew.add(new Miner("Miner" + m, recording(mine), new Inventory()));
            at.add(new Position(0.5, GROUND, 0.5));
        }
        boolean[] done = new boolean[miners];
        for (int tick = 0; tick < 200_000 && !allTrue(done); tick++) {
            answers.forEach(Runnable::run);
            answers.clear();
            for (int m = 0; m < miners; m++) {
                if (done[m]) {
                    continue;
                }
                Miner.Progress progress = crew.get(m).tick(at.get(m), world, stairs, true, Optional.of(stairs.share(m, miners)), m);
                done[m] = progress instanceof Miner.Progress.Done;
                at.set(m, crew.get(m).standAt().orElse(at.get(m)));
            }
            for (int m = 0; m < miners; m++) {
                for (int o = m + 1; o < miners; o++) {
                    BlockPos a = BlockPos.containing(at.get(m).x(), at.get(m).y(), at.get(m).z());
                    BlockPos b = BlockPos.containing(at.get(o).x(), at.get(o).y(), at.get(o).z());
                    // Only at the head, before there's a step to wait on, may two stand in one cell.
                    assertTrue(a.equals(stairs.head()) || !a.equals(b), "miners " + m + " and " + o + " both on " + a + " at tick " + tick);
                }
            }
        }
        assertTrue(allTrue(done), "every share cut");
        assertTrue(stairs.cuts().stream().allMatch(c -> c.cells().stream().noneMatch(cell -> world.isSolid(cell.x(), cell.y(), cell.z()))),
                "the whole mine cut; left: " + stairs.cuts().stream().filter(c -> c.cells().stream().anyMatch(cell -> world.isSolid(cell.x(), cell.y(), cell.z())))
                .map(c -> c.tunnel() + "@" + c.feet()).toList());
        for (int m = 0; m < miners; m++) {
            Set<Integer> share = stairs.share(m, miners);
            Set<BlockPos> theirs = new HashSet<>();
            stairs.cuts().stream().filter(c -> share.contains(c.tunnel())).forEach(c -> theirs.addAll(c.cells()));
            int miner = m;
            assertTrue(theirs.containsAll(cutBy.get(m)), "miner " + miner + " cut only its own tunnels");
            assertTrue(!cutBy.get(m).isEmpty(), "and every miner cut some");
        }
    }

    /**
     * Two on one mine: the second cuts its branches as the main tunnel passes their roots, not after the whole
     * of it is through. Live (field454-457), seven miners waited all night on one cutter's main tunnel.
     */
    @Test
    void aSecondMinerCutsItsBranchesBeforeTheMainTunnelIsThrough() {
        Staircase stairs = new Staircase(HEAD, GROUND - 6);
        int miners = 2;
        List<Miner> crew = new ArrayList<>();
        List<Position> at = new ArrayList<>();
        List<Set<BlockPos>> cutBy = new ArrayList<>();
        for (int m = 0; m < miners; m++) {
            Set<BlockPos> mine = new HashSet<>();
            cutBy.add(mine);
            crew.add(new Miner("Miner" + m, recording(mine), new Inventory()));
            at.add(new Position(0.5, GROUND, 0.5));
        }
        int byTheMainsEnd = -1;
        for (int tick = 0; tick < 200_000 && byTheMainsEnd < 0; tick++) {
            answers.forEach(Runnable::run);
            answers.clear();
            for (int m = 0; m < miners; m++) {
                crew.get(m).tick(at.get(m), world, stairs, true, Optional.of(stairs.share(m, miners)), m);
                at.set(m, crew.get(m).standAt().orElse(at.get(m)));
            }
            boolean mainThrough = stairs.cuts().stream().filter(c -> c.tunnel() <= 0)
                    .allMatch(c -> c.cells().stream().noneMatch(cell -> world.isSolid(cell.x(), cell.y(), cell.z())));
            if (mainThrough) {
                byTheMainsEnd = cutBy.get(1).size();
            }
        }
        assertTrue(byTheMainsEnd > 0, "the second miner had cut some of its branches by the time the main tunnel was through");
    }

    /**
     * A strip's stand with no route from where its cutter stands is given up after ten seconds of it - the next
     * cut is another tunnel's; the stairs' never are. Live (field458-459), six cutters stood all night two
     * blocks from a stand walled off from them.
     */
    @Test
    void aStandWithNoRouteGivesUpItsTunnelButNeverTheStairs() {
        Staircase stairs = new Staircase(HEAD, GROUND - 6);
        Set<BlockPos> cut = new HashSet<>();
        Miner miner = new Miner("Miner", recording(cut), new Inventory());
        Position at = new Position(0.5, GROUND, 0.5);
        miner.tick(at, world, stairs, true);
        Position onTheStairs = miner.standAt().orElseThrow();
        for (int i = 0; i < 2 * Miner.UNREACHABLE_TICKS; i++) {
            miner.unreachable(at, "no route");
        }
        assertEquals(Optional.of(onTheStairs), miner.standAt(), "the stairs are never given up");

        for (int tick = 0; tick < 200_000; tick++) {
            answers.forEach(Runnable::run);
            answers.clear();
            miner.tick(at, world, stairs, true);
            at = miner.standAt().orElse(at);
            if (stairs.cuts().stream().filter(c -> c.tunnel() > 0).anyMatch(c -> c.cells().stream().anyMatch(cut::contains))) {
                break;
            }
        }
        Position onAStrip = miner.standAt().orElseThrow();
        Position farOff = new Position(onAStrip.x() + 40, onAStrip.y() + 60, onAStrip.z());
        for (int i = 0; i < 2 * Miner.UNREACHABLE_TICKS; i++) {
            miner.unreachable(farOff, "no route");
        }
        assertEquals(Optional.of(onAStrip), miner.standAt(), "far off, the walk's no route: the strip kept");
        int strip = stairs.cuts().stream().filter(c -> c.tunnel() > 0 && c.cells().stream().anyMatch(cut::contains))
                .mapToInt(Staircase.Cut::tunnel).findFirst().orElseThrow(); // the strip it's on
        for (int i = 0; i < Miner.UNREACHABLE_TICKS; i++) {
            miner.unreachable(at, "no route");
        }
        Set<BlockPos> before = new HashSet<>(cut);
        for (int tick = 0; tick < 20_000; tick++) {
            answers.forEach(Runnable::run);
            answers.clear();
            miner.tick(at, world, stairs, true);
            at = miner.standAt().orElse(at);
        }
        Set<BlockPos> stripCells = new HashSet<>();
        stairs.cuts().stream().filter(c -> c.tunnel() == strip).forEach(c -> stripCells.addAll(c.cells()));
        Set<BlockPos> after = new HashSet<>(cut);
        after.removeAll(before);
        after.retainAll(stripCells);
        assertTrue(after.size() <= 3, "tunnel " + strip + " given up: at most the cut under way finished, not " + after.size() + " more");
        assertTrue(cut.size() > before.size(), "and it went on with another tunnel");
    }

    /**
     * A level's main tunnel given up by its cutter, the partner sharing the level's set: not waiting on it all
     * night, done with what it can reach. Live (field460-461), Dana gave hers up and Fran waited all night on it.
     */
    @Test
    void aPartnerIsDoneWhenTheLevelsMainTunnelIsGivenUp() {
        Staircase stairs = new Staircase(HEAD, GROUND - 6);
        Set<Integer> levelBlocked = new HashSet<>(Set.of(0));
        Miner partner = new Miner("Partner", recording(new HashSet<>()), new Inventory());
        Position at = new Position(0.5, GROUND, 0.5);
        Miner.Progress progress = null;
        for (int tick = 0; tick < 50_000; tick++) {
            answers.forEach(Runnable::run);
            answers.clear();
            progress = partner.tick(at, world, stairs, true, Optional.of(stairs.share(1, 2)), 1, levelBlocked);
            at = partner.standAt().orElse(at);
            if (progress instanceof Miner.Progress.Done) {
                break;
            }
        }
        assertInstanceOf(Miner.Progress.Done.class, progress, "not waiting all night on a main tunnel given up");
    }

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

        Position leg = Miner.byTheStairs(stairs, soldier, stand);

        BlockPos twelve = stairs.step(Miner.STAIRS_LEG);
        assertEquals(new Position(twelve.x() + 0.5, twelve.y(), twelve.z() + 0.5), leg, "the step a leg down");
        assertEquals(stand, Miner.byTheStairs(stairs, new Position(bottom.x() + 0.5, bottom.y() + 1, bottom.z() + 0.5), stand),
                "beside it: the stand itself");
        // Its next leg from the step it reached goes on the same way, not back: live (field466), cutters were sent
        // a leg down and back up each tick, all night.
        Position next = Miner.byTheStairs(stairs, leg, stand);
        BlockPos twentyFour = stairs.step(2 * Miner.STAIRS_LEG);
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

        assertEquals(new Position(top.x() + 0.5, top.y(), top.z() + 0.5), Miner.byTheStairs(stairs, overIt, stand), "the head, the way down");
        Position inTheGallery = new Position(bottom.x() + 0.5, bottom.y(), bottom.z() + 60.5);
        assertEquals(stand, Miner.byTheStairs(stairs, inTheGallery, stand), "down in the gallery: the stand itself");
    }

    /**
     * A cave across a strip and no blocks ever to floor it: given up after a minute idle on it, not waited on
     * all night. Live (field462-465), Alice's main tunnel waited three nights for blocks she never had.
     */
    @Test
    void aTunnelWaitingForBlocksThatNeverComeIsGivenUp() {
        Staircase stairs = new Staircase(HEAD, GROUND - 6);
        List<Staircase.Cut> main = stairs.cuts().stream().filter(c -> c.tunnel() == 0).toList();
        cave.add(main.get(main.size() / 2).feet().offset(0, -1, 0));
        Miner miner = new Miner("Alice", session, new Inventory());
        Position soldier = new Position(0.5, GROUND, 0.5);
        Miner.Progress progress = null;
        for (int tick = 0; tick < 200_000; tick++) {
            answers.forEach(Runnable::run);
            answers.clear();
            progress = miner.tick(soldier, world, stairs, true, Optional.of(stairs.share(0, 2)), 0);
            if (progress instanceof Miner.Progress.Done) {
                break;
            }
            soldier = miner.standAt().orElse(soldier);
        }
        assertInstanceOf(Miner.Progress.Done.class, progress, "done with what it could cut, not waiting for blocks all night");
        assertTrue(placed.isEmpty(), "nothing to floor it with, nothing laid");
    }

    private static boolean allTrue(boolean[] flags) {
        for (boolean f : flags) {
            if (!f) {
                return false;
            }
        }
        return true;
    }

    /** A session like the shared one, that also notes each block it breaks in {@code cut}. */
    private PlaySession recording(Set<BlockPos> cut) {
        return (PlaySession) Proxy.newProxyInstance(PlaySession.class.getClassLoader(), new Class<?>[]{PlaySession.class}, (proxy, method, args) -> {
            if (method.getName().equals("finishDigging")) {
                cut.add(new BlockPos((int) args[0], (int) args[1], (int) args[2]));
            }
            return method.invoke(session, args);
        });
    }

    /** A chest standing in the store's recess - the mine's stash - is left standing, not cut out again. */
    @Test
    void theStashsChestInTheStoreIsNeverCutOut() {
        Staircase stairs = new Staircase(HEAD, GROUND - 6);
        assertInstanceOf(Miner.Progress.Done.class, dig(stairs, 60000));
        BlockPos stash = stairs.store().getFirst();
        dug.remove(stash);
        chests.add(stash);

        assertInstanceOf(Miner.Progress.Done.class, dig(stairs, 60000));
        assertTrue(!dug.contains(stash), "the chest at " + stash + " stands");
    }

    private static int pickaxe(int tier) {
        return IntStream.range(0, 4096)
                .filter(id -> ItemClassRegistry.miningTier(id).equals(OptionalInt.of(tier)))
                .findFirst().orElseThrow();
    }

    @Test
    void theStairsAreSitedClearOfAPondBesideThePlaceAsked() {
        // A pond east of the place asked, through the top few blocks.
        for (int x = 1; x <= 5; x++) {
            for (int z = -4; z <= 4; z++) {
                for (int y = GROUND - 4; y < GROUND; y++) {
                    water.add(new BlockPos(x, y, z));
                }
            }
        }

        Staircase stairs = Staircase.site(world, 0, 0, GROUND, 16).orElseThrow();

        assertTrue(stairs.clear(world), "every step clear of the water");
        assertTrue(stairs.head().x() < 0, "sited away from the pond, west: " + stairs.head());
        assertTrue(Math.max(Math.abs(stairs.head().x()), Math.abs(stairs.head().z())) <= Staircase.SITE_RADIUS);
    }

    @Test
    void anOakOverThePlaceAskedTakesTheStairsFromTheGroundNotItsCanopy() {
        // Live, an oak grew beside the camp's mine head, its canopy over it: the trunk 3 east, 4 high.
        for (int y = GROUND; y < GROUND + 4; y++) {
            tree.add(new BlockPos(3, y, 0));
        }
        for (int x = -2; x <= 5; x++) {
            for (int z = -2; z <= 2; z++) {
                for (int y = GROUND + 3; y <= GROUND + 4; y++) {
                    tree.add(new BlockPos(x, y, z));
                }
            }
        }

        Staircase stairs = Staircase.site(world, 0, 0, GROUND, 16).orElseThrow();

        assertEquals(new BlockPos(0, GROUND, 0), stairs.head(), "sited where asked, on the ground under the leaves");
    }

    @Test
    void openGroundTakesTheStairsWhereAsked() {
        assertEquals(new BlockPos(0, GROUND, 0), Staircase.site(world, 0, 0, GROUND, 16).orElseThrow().head());
    }

    /**
     * A chest put in the stairs' head - the stand the first step is cut from - is cut out from beside, and the stairs go
     * on: live (field585-588), a chest in Bravo's stair head shut the mine, its squadmates waiting at the head, inside
     * the chest, "no route".
     */
    @Test
    void aChestInTheStairsHeadIsCutFromBeside() {
        Staircase stairs = new Staircase(HEAD, GROUND - 6);
        chests.add(HEAD);

        dig(stairs, 4000, new Inventory(), new Position(2.5, GROUND, 0.5));

        assertTrue(dug.contains(HEAD), "the chest in the head cut");
        assertTrue(dug.contains(stairs.step(0)), "and the first step after it");
    }

    /**
     * And with the ground two out on every side built on - live (field589), the stockpile's chests and table round
     * Bravo's head - the chest is cut from ground a block out.
     */
    @Test
    void aChestInTheStairsHeadIsCutFromABlockOutWhenTwoOutIsBuiltOn() {
        Staircase stairs = new Staircase(HEAD, GROUND - 6);
        chests.add(HEAD);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) == 2) {
                    placed.add(HEAD.offset(dx, 0, dz));
                    placed.add(HEAD.offset(dx, 1, dz));
                }
            }
        }

        dig(stairs, 4000, new Inventory(), new Position(1.5, GROUND, 1.5));

        assertTrue(dug.contains(HEAD), "the chest in the head cut");
    }

    /** A well's head - its walk in - shut by a chest is cut out from beside it too: live (field591), Bravo's mine is a well. */
    @Test
    void aChestInAWellsHeadIsCutFromBeside() {
        Staircase well = Staircase.wellAt(world, 0, 0, GROUND, GROUND - 16).orElseThrow();
        chests.add(well.head());

        dig(well, 4000, new Inventory(), new Position(well.head().x() + 2.5, GROUND, well.head().z() + 0.5));

        assertTrue(dug.contains(well.head()), "the chest in the well's head at " + well.head() + " cut");
    }
}
