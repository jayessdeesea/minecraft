package io.github.jayessdeesea.minecraft.bot.supply;

import io.github.jayessdeesea.minecraft.bot.script.Timings;
import static io.github.jayessdeesea.minecraft.bot.BodyMeasures.EYE_HEIGHT;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.world.Hardness;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.protocol.BlockFace;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * One soldier cutting its squad's {@link Staircase} down: from the step above the first not yet
 * clear, it breaks that step's cells ({@link Breacher}), then walks down onto it and cuts the next.
 * Its state is the world's - a step is cut when its cells are open - so a run stopped anywhere, by a
 * fight or a restart, picks up where the stairs end.
 *
 * <p>Ore it can see from where it stands - beside its body or the step it cuts, outside the shaft's
 * 3x3, where taking it holes no step and no pillar - it mines first, when its pickaxe gets the drop
 * and nothing liquid lies behind it. That's how the stairs pay in iron and diamonds, not only stone.
 *
 * <p>It stops, loudly, where going on would be a flood - water or lava beside a cell it would open
 * - or a fall it can't floor. A step or a tunnel over a cave is floored: cobblestone put in the
 * gap under its next cell from the one before, as a bridge over the cave, and the cut goes on
 * ({@link #BRIDGE_TRIES} tries for the stairs, and for each tunnel). The stairs, with nothing to
 * floor with or a cave too wide, stop; a tunnel waits for blocks, or is given up for the next. Live, every branch of the mine met a cave and was given
 * up, and the squads spent their nights in a mine with nothing left to cut and no iron coming up.
 */
public final class Miner {

    private static final Logger LOG = LogManager.getLogger(Miner.class);

    /** How far off the standing cell's centre still counts as standing on it. */
    private static final double ON_CELL = 0.6;

    /** What the stairs came to this tick. */
    public sealed interface Progress {
        /** Cutting step {@code step} of {@code steps}, or walking down to it. */
        record Working(int step, int steps) implements Progress {
        }

        /** Every step cut: the stairs reach the bottom. */
        record Done() implements Progress {
        }

        /** Can't go on at cut {@code step}, of the {@code kind} typed in {@link MineStop}: {@code why}. */
        record Stopped(MineStop kind, int step, String why) implements Progress {
        }
    }

    /** Ticks spent on one ore before it's left: one the server won't break isn't worth the stairs. */
    static final int ORE_PATIENCE_TICKS = 600;

    private final String name;
    private final Inventory inventory;
    private final Breacher breacher;
    private final Footing footing;
    /** Blocks put under each tunnel's floor so far, by tunnel. */
    private final java.util.Map<Integer, Integer> bridged = new java.util.HashMap<>();

    /** Blocks put under a tunnel's floor before it's given up: a cave too wide to bridge isn't worth it. */
    static final int BRIDGE_TRIES = 24;
    private final Set<BlockPos> leftOre = new HashSet<>();
    private BlockPos ore;
    private int oreTicks;
    private Position standAt;
    private int lastStep = -1;
    /**
     * The branch it's on, kept till it's cut, blocked or waiting: live (field410-412), Dana stood between
     * the roots of branches 47 and 49, each picked in turn every second or two as her share shifted under
     * her, 112-418 times a night, her stand moving 3 blocks each time and never reached - no ore.
     */
    private int keptTunnel = -1;

    /** A miner whose cuts record their timed acts into {@code timings}, its routine's. */
    public Miner(String name, PlaySession session, Inventory inventory, Timings.Kept timings) {
        this.name = name;
        this.inventory = inventory;
        this.breacher = new Breacher(name, session, inventory, timings);
        this.footing = new Footing(session, inventory);
    }

    /** Where the soldier should stand: on the step above the one it cuts. */
    public synchronized Optional<Position> standAt() {
        Staircase stairs = lastStairs;
        Position soldier = lastSoldier;
        return Optional.ofNullable(standAt).map(stand -> stairs == null || soldier == null ? stand : StairsWalk.byTheStairs(stairs, soldier, stand));
    }

    /** The stairs and where it stood at its last tick - for {@link #standAt}'s legs. */
    private Staircase lastStairs;
    private Position lastSoldier;

    /**
     * The cut that opens {@code stairs}' head when something stands in it or over it: the head and the cell over it,
     * stood from ground beside it - the nearest within two, a block up or down - since the head is where the first step
     * is cut from - a well's too, its walk in. Empty with the head open, or no ground beside to stand on. Live
     * (field589), ground two out on every side of Bravo's head stood under the stockpile's chests and table; and
     * (field591) Bravo's mine is a well, which this left out, and twelve read the chest in its head and cut nothing.
     */
    static Optional<Staircase.Cut> headCut(WorldView world, Staircase stairs) {
        BlockPos head = stairs.head();
        if (!world.isSolid(head.x(), head.y(), head.z()) && !world.isSolid(head.x(), head.y() + 1, head.z())) {
            return Optional.empty();
        }
        for (int out = 1; out <= 2; out++) {
            for (int dy : new int[]{0, 1, -1}) {
                for (int dx = -out; dx <= out; dx++) {
                    for (int dz = -out; dz <= out; dz++) {
                        BlockPos stand = head.offset(dx, dy, dz);
                        if (Math.max(Math.abs(dx), Math.abs(dz)) == out && io.github.jayessdeesea.minecraft.bot.nav.Pathfinder.standable(world, stand)) {
                            return Optional.of(new Staircase.Cut(stand, List.of(head.offset(0, 1, 0), head), -1));
                        }
                    }
                }
            }
        }
        return Optional.empty();
    }

    /** The head it last said it found shut with nowhere to cut it from - said once a head. */
    private BlockPos headShutSaid;
    /** What it last said it read at the mine's head. */
    private String headSeen;

    /** The first step of {@code stairs} not yet cut, or empty when all are. */
    public static OptionalInt firstUncut(WorldView world, Staircase stairs) {
        return firstUncut(world, stairs.cuts(), Set.of());
    }

    /**
     * The first of {@code cuts} still to cut, or a step flooded since it was ({@link Staircase#flooded}), skipping any in a {@code blocked} tunnel and any whose
     * standing cell isn't open yet - a branch off a stretch of main tunnel that was given up.
     */
    static OptionalInt firstUncut(WorldView world, List<Staircase.Cut> cuts, Set<Integer> blocked) {
        for (int k = 0; k < cuts.size(); k++) {
            Staircase.Cut cut = cuts.get(k);
            if (blocked.contains(cut.tunnel())
                    || cut.cells().stream().noneMatch(c -> cut.toCut(world, c) || cut.tunnel() < 0 && Staircase.flooded(world, c))) {
                continue;
            }
            BlockPos stand = cut.stand();
            if (cut.tunnel() >= 0 && (world.isSolid(stand.x(), stand.y(), stand.z()) || world.isSolid(stand.x(), stand.y() + 1, stand.z()))) {
                continue;
            }
            return OptionalInt.of(k);
        }
        return OptionalInt.empty();
    }

    /** How far across of where the main tunnel's cutter works a branch isn't started from: no two on one cell. */
    static final int MAIN_CLEAR = 4;

    /**
     * The first of {@code cuts} to cut, as {@link #firstUncut}, of a branch whose stand is open and at least
     * {@link #MAIN_CLEAR} across from where the main tunnel's next cut stands - empty with none.
     */
    static OptionalInt clearOfTheMain(WorldView world, List<Staircase.Cut> cuts, Set<Integer> skipped) {
        Optional<BlockPos> working = cuts.stream().filter(c -> c.tunnel() <= 0 && c.cells().stream().anyMatch(cell -> c.toCut(world, cell)))
                .map(Staircase.Cut::stand).findFirst();
        Set<Integer> near = new HashSet<>(skipped);
        for (Staircase.Cut c : cuts) {
            if (c.tunnel() <= 0 || working.filter(w -> Math.abs(w.x() - c.stand().x()) + Math.abs(w.z() - c.stand().z()) < MAIN_CLEAR
                    && Math.abs(w.y() - c.stand().y()) <= 2).isPresent()) {
                near.add(c.tunnel());
            }
        }
        return firstUncut(world, cuts, near);
    }

    /** How far above the stairs' bottom a cutter still works a mine cut to the bottom for its ore. */
    static final int PROSPECT_FROM = 8;

    /** The tunnel of the cut whose stand it's sent to, and for how many ticks that stand has had no route. */
    private int standingTunnel = Integer.MIN_VALUE;
    private int unreachableTicks;
    /** Ticks a cut's stand may have no route before its tunnel is given up: ten seconds' tries. */
    static final int UNREACHABLE_TICKS = 200;
    /** How near its stand a cutter is for a "no route" to be the stand's, not the walk's. */
    static final double NEAR_STAND = 4;

    /**
     * Its stand has no route ({@code why}): a tunnel's, given up as a blocked one is once that's held
     * {@link #UNREACHABLE_TICKS} - its next cut is another tunnel's, and with the main tunnel given up the
     * strips off it are its partner's to cut. Not the stairs': there's no other way down. Live (field458-459),
     * six cutters stood all night two blocks from a stand walled off from them, and their partners waited.
     */
    public synchronized void unreachable(Position soldier, String why) {
        // Only beside it: from far off, "no route" is the walk there (live, field460, Eli at the surface gave up
        // tunnel after tunnel of a level 118 blocks under him), not the stand walled off.
        boolean beside = standAt != null && Math.hypot(standAt.x() - soldier.x(), standAt.z() - soldier.z()) <= NEAR_STAND
                && Math.abs(standAt.y() - soldier.y()) <= NEAR_STAND;
        if (!beside || standingTunnel < 0 || ++unreachableTicks < UNREACHABLE_TICKS) {
            return;
        }
        if (blocked.add(standingTunnel)) {
            LOG.warn("{} gives up tunnel {} of the mine: its cut's stand at {} has no route - {}", name, standingTunnel, standAt, why);
        }
        standAt = null;
        unreachableTicks = 0;
    }

    /** What its last wait was said to be on - said again only when it changes. */
    private String waitSaid = "";

    /** Tunnels given up for water, lava or a cave beside them. */
    private Set<Integer> blocked = new HashSet<>();
    /** The level - its stairs' head and bottom - {@link #blocked} is for. */
    private String blockedFor = "";
    /** Tunnels over a cave left until the miner carries blocks to floor it. */
    private final Set<Integer> waiting = new HashSet<>();
    /** Ticks its tunnels have waited for blocks with none carried; past {@link #BLOCKLESS_TICKS} they're given up. */
    private int blocklessTicks;
    static final int BLOCKLESS_TICKS = 1200;

    /** Blocks a miner keeps back from flooring a cave: what it climbs or bridges its way out with. */
    static final int FLOOR_RESERVE = 4;

    /**
     * What a cave is floored with: as {@link #bridgeBlock()}, with {@link #FLOOR_RESERVE} kept back. Live
     * (field423), Fran floored four cells of a cave under the gallery at y=-12 with the four blocks she
     * carried, stood between its holes with none, and was stranded the rest of the night.
     */
    private Optional<ItemClassRegistry.ItemClass> floorBlock() {
        int carried = inventory.count(ItemClassRegistry.ItemClass.COBBLESTONE) + inventory.count(ItemClassRegistry.ItemClass.DIRT);
        return carried > FLOOR_RESERVE ? bridgeBlock() : Optional.empty();
    }

    /** What water is sealed with: cobblestone, else dirt - empty with neither. */
    private Optional<ItemClassRegistry.ItemClass> bridgeBlock() {
        return inventory.count(ItemClassRegistry.ItemClass.COBBLESTONE) > 0 ? Optional.of(ItemClassRegistry.ItemClass.COBBLESTONE)
                : inventory.count(ItemClassRegistry.ItemClass.DIRT) > 0 ? Optional.of(ItemClassRegistry.ItemClass.DIRT) : Optional.empty();
    }

    /** Each tick: cuts {@code stairs} while {@code free}; anything else stops the dig under way. */
    public synchronized Progress tick(Position soldier, WorldView world, Staircase stairs, boolean free) {
        return tick(soldier, world, stairs, free, Optional.empty());
    }

    /**
     * As {@link #tick(Position, WorldView, Staircase, boolean)}, cutting only the tunnels of
     * {@code share} ({@link Staircase#share}) - empty: all of them. Its tunnels cut, and its ore
     * taken, it's done; with tunnels of its share not reached yet - the main tunnel not cut to their
     * roots - it waits at the landing, out of the way, rather than read done.
     */
    public synchronized Progress tick(Position soldier, WorldView world, Staircase stairs, boolean free, Optional<Set<Integer>> share) {
        return tick(soldier, world, stairs, free, share, 0);
    }

    /**
     * As {@link #tick(Position, WorldView, Staircase, boolean, Optional)}, {@code place} its place
     * among the mine's cutters (0 the first): waiting, each stands a step of its own, so two waiting
     * aren't on one cell.
     */
    public synchronized Progress tick(Position soldier, WorldView world, Staircase stairs, boolean free, Optional<Set<Integer>> share, int place) {
        return tick(soldier, world, stairs, free, share, place, null);
    }

    /**
     * As {@link #tick(Position, WorldView, Staircase, boolean, Optional, int)}, the tunnels given up kept in
     * {@code crewBlocked} - the level's crew's, one set for all of them - or, null, its own for this level.
     * Live (field460-461), Dana gave up her level's main tunnel and Fran waited all night for it, each with a
     * set of its own; and a set kept from level to level skipped the next level's tunnels of the same numbers.
     */
    public synchronized Progress tick(Position soldier, WorldView world, Staircase stairs, boolean free, Optional<Set<Integer>> share, int place,
                                      Set<Integer> crewBlocked) {
        return tick(soldier, world, stairs, free, share, place, crewBlocked, Optional.empty());
    }

    /**
     * As {@link #tick(Position, WorldView, Staircase, boolean, Optional, int, Set)}, {@code stairsStop} the level's stairs'
     * stop as their cutter last said it, empty while they're cut on: walled off by them, it waits on their top steps.
     */
    public synchronized Progress tick(Position soldier, WorldView world, Staircase stairs, boolean free, Optional<Set<Integer>> share, int place,
                                      Set<Integer> crewBlocked, Optional<Progress.Stopped> stairsStop) {
        String level = stairs.head() + "/" + stairs.bottom();
        if (crewBlocked != null) {
            blocked = crewBlocked;
        } else if (!level.equals(blockedFor)) {
            blocked = new HashSet<>();
        }
        blockedFor = level;
        lastStairs = stairs;
        lastSoldier = soldier;
        this.share = share;
        List<Staircase.Cut> cuts = stairs.cuts();
        // Its head shut - a block put in the way down, or over it - opened first, by one at the top, from beside: every
        // cut's stand is the step over it and the first's is the head. Live (field585-588), a chest in Bravo's stair head
        // at (-10, 64, 7) shut the mine, the squadmates sent down it waiting at the head, inside the chest, "no route".
        Optional<Staircase.Cut> head = soldier.y() >= stairs.head().y() - 1 ? headCut(world, stairs) : Optional.empty();
        BlockPos top = stairs.head();
        if (head.isEmpty() && soldier.y() >= top.y() - 1 && world.isSolid(top.x(), top.y(), top.z()) && !top.equals(headShutSaid)) {
            headShutSaid = top;
            LOG.warn("{} finds the mine's head at {} shut, and no ground beside it within two to cut it from", name, top);
        }
        // What it reads at the head, said as it changes: live (field590) Bravo's head held a chest on the server, the
        // miners at the top cut step 1 and walked into it, and nothing said what their model of the head was.
        String headRead = soldier.y() >= top.y() - 1 ? "head " + top + (world.isSolid(top.x(), top.y(), top.z()) ? " solid" : " open")
                + (world.isChest(top.x(), top.y(), top.z()) ? " (a chest)" : "") + ", over it " + (world.isSolid(top.x(), top.y() + 1, top.z()) ? "solid" : "open")
                + head.map(c -> ", cut from " + c.stand()).orElse("") : null;
        if (headRead != null && !headRead.equals(headSeen)) {
            headSeen = headRead;
            LOG.info("{} at the top of the mine reads its {}", name, headRead);
        }
        OptionalInt next = head.isPresent() ? OptionalInt.of(0) : OptionalInt.empty();
        Staircase.Cut cut = head.orElse(null);
        Optional<ItemClassRegistry.ItemClass> bridging = bridgeBlock();
        Optional<ItemClassRegistry.ItemClass> flooring = floorBlock();
        if (flooring.isPresent()) {
            waiting.clear(); // blocks again: the tunnels that waited on them are cut on
            blocklessTicks = 0;
        }
        // Above a step of its stairs not cut, no tunnel is in its reach, a branch kept or not: it waits (StairsWalk.way). Not
        // the stairs' own cutter, as before: its next cut is their first step not cut.
        StairsWalk.Way way = head.isPresent() || share.filter(mine -> !mine.contains(-1)).isEmpty() ? StairsWalk.Way.THROUGH
                : StairsWalk.way(stairs, world, soldier, stairsStop.isPresent());
        while (head.isEmpty()) {
            Set<Integer> skipped = new HashSet<>(blocked);
            skipped.addAll(waiting);
            share.ifPresent(mine -> cuts.stream().map(Staircase.Cut::tunnel).filter(t -> !mine.contains(t)).forEach(skipped::add));
            // Its branches only once the main tunnel's cut through, by the first: started from a root
            // the main tunnel's cutter still stands on, two stood on one cell. Walled off, it's given none to start.
            boolean mainOpen = way == StairsWalk.Way.THROUGH && mainOpen(world, cuts);
            OptionalInt held = OptionalInt.empty();
            int kept = keptTunnel;
            if (way == StairsWalk.Way.THROUGH && kept > 0 && !blocked.contains(kept) && !waiting.contains(kept)) {
                Set<Integer> others = cuts.stream().map(Staircase.Cut::tunnel).filter(t -> t != kept).collect(Collectors.toSet());
                held = firstUncut(world, cuts, others);
            }
            // The main tunnel still being cut: its branches whose roots it has passed, clear of where it's cutting -
            // not every one waiting on the whole of it. Live (field454-457), seven miners waited all night on one
            // cutter's main tunnel, two nights of 5 ore of 16 (backlog/mining.md).
            // Walled off - its share holds no step, every tunnel of it past the stairs' cut - it's given none.
            next = way != StairsWalk.Way.THROUGH ? OptionalInt.empty() : held.isPresent() ? held
                    : mainOpen ? clearOfTheMain(world, cuts, skipped) : firstUncut(world, cuts, skipped);
            // The main tunnel given up, a strip whose root it never reached is no work to wait for: the level's done
            // as far as it goes, and the mine moves on.
            List<Staircase.Cut> reachable = blocked.contains(0) ? cuts.stream().filter(c -> c.tunnel() <= 0 || standOpen(world, c)).toList() : cuts;
            // Walled off, it waits while its share has work left, as it would through them; with none left it's done, as below.
            if (next.isEmpty() && share.isPresent() && (mainOpen || notReached(world, reachable, skipped)
                    || way != StairsWalk.Way.THROUGH && mainOpen(world, cuts))) {
                // Its tunnels' roots not cut to yet: it waits at the landing once the stairs are down;
                // before, on the stairs a few steps behind the one cutting, down the mine with it - at
                // the head, its squad waited on it at the top by night.
                breacher.stop();
                standingTunnel = Integer.MIN_VALUE; // a wait holds no tunnel: no route to its stand gives none up
                OptionalInt step = firstUncut(world, cuts.stream().filter(c -> c.tunnel() < 0).toList(), Set.of());
                int behind = Math.max(0, place - 1);
                // The last step is where the main tunnel's cutter starts from: the waiting stand above it.
                int k = step.isEmpty() ? stairs.steps() - 2 - behind : step.getAsInt() - WAIT_BEHIND - behind;
                BlockPos wait = way == StairsWalk.Way.AT_THE_HEAD ? StairsWalk.atTheHead(stairs, step.orElse(stairs.steps()), place)
                        : k >= 0 ? stairs.step(k) : stairs.head();
                standAt = new Position(wait.x() + 0.5, wait.y(), wait.z() + 0.5);
                // Why, once a wait: live (field460), eight waited all night at step 1, two to a level, and the
                // log didn't say on what.
                String why = (way == StairsWalk.Way.AT_THE_HEAD ? "the stairs stopped - " + stairsStop.orElseThrow().why()
                        : way == StairsWalk.Way.BEHIND_THE_CUTTER ? "the stairs not cut down to its tunnels"
                        : mainOpen ? "the main tunnel not cut through" : "its tunnels' roots not reached") + ", stairs "
                        + (step.isEmpty() ? "cut" : "uncut from step " + (step.getAsInt() + 1)) + ", waiting for blocks " + waiting
                        + ", given up " + blocked;
                if (!why.equals(waitSaid)) {
                    waitSaid = why;
                    LOG.info("{} waits at {}: {}", name, wait, why);
                }
                // Idle a minute on tunnels waiting for blocks, with none carried: they're given up, as a blocked one
                // is - a main tunnel's, and the level reads done. Live (field462-465), Alice's main tunnel waited for
                // blocks three nights with none carried, and Bob on it.
                if (!waiting.isEmpty() && flooring.isEmpty() && ++blocklessTicks >= BLOCKLESS_TICKS) {
                    LOG.warn("{} gives up {} of the mine: a cave to floor and no blocks to floor it with", name, waiting);
                    blocked.addAll(waiting);
                    waiting.clear();
                    blocklessTicks = 0;
                }
                return new Progress.Working(0, cuts.size());
            }
            if (next.isEmpty()) {
                // All cut: worked again for the ore in sight of what was cut - passed by, or not
                // harvestable then. Live, no miner mined ore in twelve runs: the tunnels were cut,
                // and nobody went back down them.
                // Only from down there - at the landing for the night: from the top, the mine reads
                // done and the squad holds the top. Live, working it from the top kept the squad's
                // task open, and its soldiers were ordered to the bottom 54 blocks down by a route
                // that failed: an hour and more of "no route" CANTCO a day.
                next = way == StairsWalk.Way.THROUGH && soldier.y() <= stairs.bottom() + PROSPECT_FROM ? prospect(world, stairs, cuts) : OptionalInt.empty();
                if (next.isEmpty()) {
                    stop();
                    return new Progress.Done();
                }
                cut = cuts.get(next.getAsInt());
                break;
            }
            cut = cuts.get(next.getAsInt());
            // The stairs closed below a step sealed: no deeper, for good (operator, 2026-11-17: water or
            // lava blocked, and that path considered closed).
            if (!stairs.head().equals(stairsClosedFor)) {
                stairsClosed = null; // another mine's stairs: what closed the last doesn't close these
                stairsClosedAt = Integer.MAX_VALUE;
            }
            if (cut.tunnel() < 0 && stairsClosed != null && next.getAsInt() >= stairsClosedAt) {
                if (hazard(world, cuts.get(stairsClosedAt), stairsClosedAt).filter(h -> !h.startsWith("no floor")).isPresent()) {
                    stop();
                    return new Progress.Stopped(MineStop.FLOODED, stairsClosedAt, stairsClosed);
                }
                stairsClosed = null; // what closed them is gone - drained, blocked, the mine resumed: cut on
                stairsClosedAt = Integer.MAX_VALUE;
            }
            Optional<String> hazard = hazard(world, cut, next.getAsInt());
            if (hazard.isEmpty()) {
                break;
            }
            // Water or lava: blocked first, from where it stands, with the junk it carries - the flow
            // kept out of the mine - and then the path closed.
            if (!hazard.get().startsWith("no floor")) {
                BlockPos feet = BlockPos.containing(soldier.x(), soldier.y(), soldier.z());
                Optional<BlockPos> wet = hazardCells(world, cut).stream()
                        .filter(c -> reach(feet, c) && !world.noBuild(c.x(), c.y(), c.z()) && sealTicks.getOrDefault(c, 0) < ORE_PATIENCE_TICKS)
                        .filter(c -> faceOf(world, c).isPresent()).findFirst();
                if (wet.isPresent() && bridging.isPresent() && free) {
                    if (sealTicks.merge(wet.get(), 1, Integer::sum) == 1) {
                        LOG.info("{} blocks the water or lava at {} - {}", name, wet.get(), hazard.get());
                    }
                    breacher.stop();
                    footing.place(wet.get(), bridging.get(), faceOf(world, wet.get()).orElseThrow());
                    footing.tick();
                    return new Progress.Working(next.getAsInt(), cuts.size());
                }
                // Seen from down the tunnel, out of reach: to the cut's stand first - the cuts before it are
                // what opened it - and blocked from there. Live (field357), Alice closed the main tunnel at
                // water 70 blocks off and blocked nothing, two dirt in her pack.
                BlockPos stand = cut.stand();
                boolean there = Math.hypot(soldier.x() - (stand.x() + 0.5), soldier.z() - (stand.z() + 0.5)) < ON_CELL
                        && Math.abs(soldier.y() - stand.y()) < ON_CELL;
                boolean anyWet = hazardCells(world, cut).stream().anyMatch(c -> sealTicks.getOrDefault(c, 0) < ORE_PATIENCE_TICKS);
                if (anyWet && bridging.isPresent() && free && !there
                        && sealWalkTicks.merge(stand, 1, Integer::sum) <= SEAL_WALK_TICKS) {
                    breacher.stop();
                    standAt = new Position(stand.x() + 0.5, stand.y(), stand.z() + 0.5);
                    return new Progress.Working(next.getAsInt(), cuts.size());
                }
                if (cut.tunnel() < 0) {
                    stairsClosed = hazard.get();
                    stairsClosedAt = next.getAsInt();
                    stairsClosedFor = stairs.head();
                    LOG.warn("{} closes the stairs at step {}: {}", name, next.getAsInt() + 1, hazard.get());
                    stop();
                    return new Progress.Stopped(MineStop.FLOODED, next.getAsInt(), hazard.get());
                }
                LOG.warn("{} closes tunnel {} of the mine: {}", name, cut.tunnel(), hazard.get());
                blocked.add(cut.tunnel());
                continue;
            }
            Optional<Bridge> support = bridgeable(world, cut);
            if (cut.tunnel() < 0) {
                // A step over a cave is floored like a tunnel - the stairs are the only way down, so
                // with nothing to floor it with, or too wide a cave, they stop. Live, the stairs met
                // a cave at step 11 and stopped; the CANTCO went unanswered for an hour and the mine
                // below was out of everyone's reach.
                if (support.isPresent() && flooring.isPresent() && bridged.getOrDefault(cut.tunnel(), 0) < BRIDGE_TRIES) {
                    return bridge(soldier, cut, next.getAsInt(), cuts.size(), support.get(), flooring.get(), free);
                }
                stop();
                return new Progress.Stopped(flooring.isEmpty() ? MineStop.UNFLOORED : MineStop.HOLLOW, next.getAsInt(), hazard.get() + (hazard.get().startsWith("no floor")
                        ? " - not floored: " + (flooring.isEmpty() ? "no more than " + FLOOR_RESERVE + " blocks carried" : whyNotBridgeable(world, cut, bridged.getOrDefault(cut.tunnel(), 0))) : ""));
            }
            if (support.isPresent() && bridged.getOrDefault(cut.tunnel(), 0) < BRIDGE_TRIES) {
                if (flooring.isPresent()) {
                    return bridge(soldier, cut, next.getAsInt(), cuts.size(), support.get(), flooring.get(), free);
                }
                // Nothing to floor it with yet: it waits, not given up - the next tunnel's stone is
                // the bridge. Live, a miner with no cobblestone gave up the main tunnel at its first
                // gap, and every branch off it with it.
                if (waiting.add(cut.tunnel())) {
                    LOG.info("{} leaves {} of the mine until it carries blocks to floor the cave at {}", name,
                            cut.tunnel() == 0 ? "the main tunnel" : "branch " + cut.tunnel(), cut.feet().offset(0, -1, 0));
                }
                continue;
            }
            // A tunnel is one of many: give it up, and go on with the next.
            LOG.warn("{} gives up tunnel {} of the mine: {}{}", name, cut.tunnel(), hazard.get(),
                    hazard.get().startsWith("no floor") ? " - not floored: " + whyNotBridgeable(world, cut, bridged.getOrDefault(cut.tunnel(), 0)) : "");
            blocked.add(cut.tunnel());
        }
        int k = next.getAsInt();
        keptTunnel = cut.tunnel() > 0 ? cut.tunnel() : -1;
        BlockPos from = cut.stand();
        standAt = new Position(from.x() + 0.5, from.y(), from.z() + 0.5);
        if (standingTunnel != cut.tunnel()) {
            standingTunnel = cut.tunnel();
            unreachableTicks = 0;
        }
        if (k != lastStep) {
            if (cut.tunnel() < 0) {
                LOG.info("{} cuts step {} of {} down at {}", name, k + 1, stairs.steps(), cut.feet());
            } else if (lastStep < 0 || lastStep >= cuts.size() || cuts.get(lastStep).tunnel() != cut.tunnel()) {
                // Past the end when its mine changed under it - a level deeper has fewer cuts than the
                // stretches run before it: live (field312), every tick on the new level failed here.
                LOG.info("{} cuts {} of the mine from {}", name, cut.tunnel() == 0 ? "the main tunnel" : "branch " + cut.tunnel(), cut.feet());
            }
            lastStep = k;
        }
        boolean on = Math.hypot(soldier.x() - standAt.x(), soldier.z() - standAt.z()) < ON_CELL && Math.abs(soldier.y() - from.y()) < ON_CELL;
        if (!free || !on) {
            breacher.stop();
            return new Progress.Working(k, cuts.size());
        }
        // On the stairs, its well kept whole: holes in the pillar, the walls and the floor round the
        // step it cuts noted to fill (operator, 2026-11-15).
        if (cut.tunnel() < 0) {
            holesBeside(world, stairs, cut).forEach(refill::add);
        }
        Optional<BlockPos> seen = oreInSight(world, stairs, from, cut, tunnelFloors(cuts), bestPickaxe());
        // The ore it took the last tick, gone now: its cell is a hole to put back - on the stairs or off a
        // tunnel - but never one of the mine's own cells, which stay open (the rules of a mine: the
        // vein followed, then backfilled; the grid's strips left).
        if (ore != null && !world.isOre(ore.x(), ore.y(), ore.z()) && !Staircase.uncut(world, ore) && !mineCells(stairs).contains(ore)) {
            refill.add(ore);
        }
        if (seen.isEmpty()) {
            // The vein done: what it took out of the well's walls put back, last taken first, and the holes
            // it found filled - each against a solid face, in cobblestone, else dirt.
            // Never into a cell the force keeps open - another squad's stairs or tunnels (WorldView.noBuild):
            // live (field319), a step of the stairs under a squad's level was found solid, and two
            // soldiers stood above it with no way down to theirs.
            refill.removeIf(c -> world.isSolid(c.x(), c.y(), c.z()) || world.isHazard(c.x(), c.y(), c.z()) || !reach(from, c)
                    || world.noBuild(c.x(), c.y(), c.z()));
            Optional<BlockPos> hole = refill.isEmpty() ? Optional.empty() : Optional.of(refill.getLast());
            Optional<BlockFace> face = hole.flatMap(h -> faceOf(world, h));
            if (hole.isPresent() && refillTicks.merge(hole.get(), 1, Integer::sum) > ORE_PATIENCE_TICKS) {
                LOG.warn("{} leaves the hole at {} in the mine's wall: not filled in {} ticks", name, hole.get(), ORE_PATIENCE_TICKS);
                refill.remove(hole.get());
            } else if (hole.isPresent() && face.isPresent() && bridging.isPresent()) {
                breacher.stop();
                if (refillTicks.get(hole.get()) == 1) {
                    LOG.info("{} fills the hole at {} in the mine's wall", name, hole.get());
                }
                footing.place(hole.get(), bridging.get(), face.get());
                footing.tick();
                return new Progress.Working(k, cuts.size());
            }
            hole.filter(h -> face.isEmpty()).ifPresent(refill::remove);
        }
        if (seen.isPresent()) {
            if (!seen.get().equals(ore)) {
                ore = seen.get();
                oreTicks = 0;
                oreFound++;
                LOG.info("{} mines the ore at {} beside the stairs", name, ore);
            }
            if (++oreTicks > ORE_PATIENCE_TICKS) {
                LOG.warn("{} leaves the ore at {}: not broken in {} ticks", name, ore, ORE_PATIENCE_TICKS);
                oreLeft++;
                leftOre.add(ore);
                breacher.stop();
            } else {
                breacher.tick(world, List.of(ore));
            }
            return new Progress.Working(k, cuts.size());
        }
        // Ore in a tunnel's own way that its best pickaxe gets nothing from: the tunnel is given up there, not cut through -
        // cut as rock, a diamond met with a stone pickaxe was broken for nothing. The stairs go on: they're the only way down.
        int best = bestPickaxe();
        Optional<BlockPos> beyond = cut.tunnel() < 0 ? Optional.empty() : cut.cells().stream().filter(c -> world.isOre(c.x(), c.y(), c.z())
                && world.hardness(c.x(), c.y(), c.z()).filter(h -> !h.drops(best)).isPresent()).findFirst();
        if (beyond.isPresent()) {
            wanting(beyond.get(), world.hardness(beyond.get().x(), beyond.get().y(), beyond.get().z()).orElseThrow().pickaxeTier(), best);
            LOG.warn("{} gives up tunnel {} of the mine: the ore at {} is in its way, and its pickaxe gets nothing from it", name, cut.tunnel(), beyond.get());
            blocked.add(cut.tunnel());
            breacher.stop();
            return new Progress.Working(k, cuts.size());
        }
        breacher.keepStations(cut.recess());
        breacher.tick(world, cut.cells());
        return new Progress.Working(k, cuts.size());
    }

    /** Ore seen that its best pickaxe gets no drop from, and the tier it wants: left in the rock, noted once, for a soldier with the pickaxe to come back for. */
    public record OreLeft(BlockPos at, int tier) {
    }

    private final Set<BlockPos> wanted = new HashSet<>();
    private final List<OreLeft> notes = new ArrayList<>();

    /** Notes {@code at} as ore wanting a pickaxe of {@code tier}, its best one of {@code best} (operator, 2026-11-22: leave it there, make a note, and we will come back). */
    private void wanting(BlockPos at, int tier, int best) {
        if (wanted.add(at)) {
            notes.add(new OreLeft(at, tier));
            LOG.info("{} leaves the ore at {} in the rock: it wants a pickaxe of tier {}, its best is {} - noted, to come back for", name, at, tier, best);
        }
    }

    /** The ore noted since last asked, for whoever keeps the notes. */
    public synchronized List<OreLeft> takeOreLeft() {
        List<OreLeft> taken = List.copyOf(notes);
        notes.clear();
        return taken;
    }

    /** Ore blocks it set about mining, and of them those it left unbroken: what it took is the difference. */
    private int oreFound, oreLeft;

    /** Ore blocks it has mined since it was made - the night's yield is the change over the night ({@code [Outcome]}). */
    public synchronized int oreTaken() {
        return oreFound - oreLeft;
    }

    /** Every cell {@code stairs} cuts, worked out once a staircase: a vein's hole in one of them isn't filled. */
    private Set<BlockPos> mineCells(Staircase stairs) {
        if (!stairs.equals(cellsOf)) {
            cellsOf = stairs;
            cells = stairs.cutCells();
        }
        return cells;
    }

    private Staircase cellsOf;
    private Set<BlockPos> cells = Set.of();

    /** Holes to fill in the well, last found last: what was taken out of its walls, and what it found open. */
    private final java.util.LinkedHashSet<BlockPos> refill = new java.util.LinkedHashSet<>();
    /** Ticks spent filling each hole: one the server won't take is left after {@link #ORE_PATIENCE_TICKS}. */
    private final java.util.Map<BlockPos, Integer> refillTicks = new java.util.HashMap<>();

    /**
     * The open cells round step {@code cut} that should be solid: its pillar beside it, the wall
     * outside the shaft, and the floor under its feet - not any cell the mine cuts, which is meant
     * to be open.
     */
    static List<BlockPos> holesBeside(WorldView world, Staircase stairs, Staircase.Cut cut) {
        Set<BlockPos> cutCells = stairs.cutCells();
        List<BlockPos> holes = new ArrayList<>();
        List<BlockPos> around = new ArrayList<>();
        for (BlockPos cell : cut.cells()) {
            for (int[] d : FACES) {
                if (d[1] == 0) {
                    around.add(cell.offset(d[0], 0, d[2]));
                }
            }
        }
        around.add(cut.feet().offset(0, -1, 0));
        for (BlockPos at : around) {
            boolean shouldStand = stairs.inPillar(at.x(), at.z()) || !stairs.inShaft(at.x(), at.z()) || at.equals(cut.feet().offset(0, -1, 0));
            if (shouldStand && !cutCells.contains(at) && !world.isSolid(at.x(), at.y(), at.z()) && !world.isHazard(at.x(), at.y(), at.z())
                    && underground(world, at) && !holes.contains(at)) {
                holes.add(at);
            }
        }
        return holes;
    }

    /** How far up a hole looks for the rock over it. */
    static final int COVER = 24;

    /**
     * Whether {@code cell} is under rock - something solid over it in its column within
     * {@link #COVER}: a cave's mouth or a gap in the pillar, not the open air of a hillside the stairs'
     * top steps cut into. Live, the cutter walled the open air round the mine's head.
     */
    static boolean underground(WorldView world, BlockPos cell) {
        for (int y = cell.y() + 1; y <= cell.y() + COVER; y++) {
            if (world.isSolid(cell.x(), y, cell.z())) {
                return true;
            }
        }
        return false;
    }

    /** A face of {@code cell} with a solid block against it, to put a block there against: the floor first. */
    private static Optional<BlockFace> faceOf(WorldView world, BlockPos cell) {
        return java.util.stream.Stream.of(BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.WEST, BlockFace.EAST, BlockFace.UP)
                .filter(f -> world.isSolid(cell.x() + f.dx, cell.y() + f.dy, cell.z() + f.dz)).findFirst();
    }

    /** Whether {@code cell} is in reach of the eyes of one standing on {@code from}. */
    private static boolean reach(BlockPos from, BlockPos cell) {
        return Math.sqrt(Math.pow(cell.x() + 0.5 - (from.x() + 0.5), 2) + Math.pow(cell.y() + 0.5 - (from.y() + EYE_HEIGHT), 2)
                + Math.pow(cell.z() + 0.5 - (from.z() + 0.5), 2)) <= ORE_REACH;
    }

    /** A block to put in the bridge over a tunnel's cave: its cell, and the side of it the block it goes against is on. */
    record Bridge(BlockPos cell, BlockFace support) {
    }

    /**
     * The next block of the bridge over the gap under {@code cut}'s feet, if the cut's only hazard
     * is that gap - nothing liquid near. The gap itself, against a solid block beside or under it;
     * with none - a wide cave, the stand diagonal to the gap, as off the stairs' last step - a block
     * beside the gap first, against the solid it touches, and the gap against that next. Empty
     * when neither can go anywhere.
     */
    static Optional<Bridge> bridgeable(WorldView world, Staircase.Cut cut) {
        BlockPos floor = cut.feet().offset(0, -1, 0);
        if (world.isSolid(floor.x(), floor.y(), floor.z()) || besideLiquid(world, floor)
                || cut.cells().stream().anyMatch(c -> besideLiquid(world, c) || world.isHazard(c.x(), c.y(), c.z()))) {
            return Optional.empty();
        }
        BlockPos under = cut.stand().offset(0, -1, 0);
        Optional<BlockFace> direct = supportOf(world, floor, under);
        if (direct.isPresent()) {
            return Optional.of(new Bridge(floor, direct.get()));
        }
        // A block beside the gap, nearest the stand's floor first: in reach, and on the way to it.
        List<BlockFace> sides = new ArrayList<>(List.of(BlockFace.NORTH, BlockFace.SOUTH, BlockFace.WEST, BlockFace.EAST, BlockFace.DOWN));
        sides.sort(java.util.Comparator.comparingInt(f -> Math.abs(floor.x() + f.dx - under.x()) + Math.abs(floor.y() + f.dy - under.y())
                + Math.abs(floor.z() + f.dz - under.z())));
        for (BlockFace side : sides) {
            BlockPos beside = floor.offset(side.dx, side.dy, side.dz);
            if (world.isSolid(beside.x(), beside.y(), beside.z()) || world.isHazard(beside.x(), beside.y(), beside.z()) || besideLiquid(world, beside)) {
                continue;
            }
            Optional<BlockFace> support = supportOf(world, beside, under);
            if (support.isPresent()) {
                return Optional.of(new Bridge(beside, support.get()));
            }
        }
        return Optional.empty();
    }

    /** A side of {@code cell} with a solid block on it - {@code near}'s side first - for a block put in {@code cell}. */
    private static Optional<BlockFace> supportOf(WorldView world, BlockPos cell, BlockPos near) {
        List<BlockFace> sides = new ArrayList<>(List.of(BlockFace.NORTH, BlockFace.SOUTH, BlockFace.WEST, BlockFace.EAST, BlockFace.DOWN));
        sides.sort(java.util.Comparator.comparing(f -> cell.offset(f.dx, f.dy, f.dz).equals(near) ? 0 : 1));
        return sides.stream().filter(f -> world.isSolid(cell.x() + f.dx, cell.y() + f.dy, cell.z() + f.dz)).findFirst();
    }

    /** Why {@code cut}'s gap isn't floored, for the log: which of {@link #bridgeable}'s checks failed. */
    static String whyNotBridgeable(WorldView world, Staircase.Cut cut, int bridgedSoFar) {
        BlockPos floor = cut.feet().offset(0, -1, 0);
        if (bridgedSoFar >= BRIDGE_TRIES) {
            return bridgedSoFar + " blocks put under it already";
        }
        for (BlockPos c : List.of(floor, cut.cells().get(0), cut.cells().get(cut.cells().size() - 1))) {
            for (int[] d : new int[][]{{0, 0, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}}) {
                if (world.isHazard(c.x() + d[0], c.y() + d[1], c.z() + d[2])) {
                    return "a hazard at " + c.offset(d[0], d[1], d[2]) + " beside " + c;
                }
            }
        }
        return "nothing solid within two blocks of the gap at " + floor + " to build out from";
    }

    /** From the cut's stand, cobblestone in the gap under its feet, against {@code support}; the cut goes on once the world shows it. */
    private Progress bridge(Position soldier, Staircase.Cut cut, int k, int steps, Bridge next, ItemClassRegistry.ItemClass block, boolean free) {
        breacher.stop();
        BlockPos from = cut.stand();
        standAt = new Position(from.x() + 0.5, from.y(), from.z() + 0.5);
        boolean on = Math.hypot(soldier.x() - standAt.x(), soldier.z() - standAt.z()) < ON_CELL && Math.abs(soldier.y() - from.y()) < ON_CELL;
        if (free && on) {
            int n = bridged.merge(cut.tunnel(), 1, Integer::sum);
            LOG.info("{} floors {} of the mine over a cave at {} ({} of {})", name,
                    cut.tunnel() < 0 ? "the stairs" : cut.tunnel() == 0 ? "the main tunnel" : "branch " + cut.tunnel(), next.cell(), n, BRIDGE_TRIES);
            footing.place(next.cell(), block, next.support());
        }
        footing.tick();
        return new Progress.Working(k, steps);
    }

    /** Steps behind the stairs' cutter a miner waiting for its share stands. */
    public static final int WAIT_BEHIND = 3;

    /** The tunnels it cuts this tick ({@link #tick(Position, WorldView, Staircase, boolean, Optional)}). */
    private Optional<Set<Integer>> share = Optional.empty();

    /** Whether a cut of a tunnel not {@code skipped} is still to cut - its stand not open yet. */
    /** Whether {@code cut}'s stand is open to stand in - its root cut to. */
    private static boolean standOpen(WorldView world, Staircase.Cut cut) {
        BlockPos stand = cut.stand();
        return !world.isSolid(stand.x(), stand.y(), stand.z()) && !world.isSolid(stand.x(), stand.y() + 1, stand.z());
    }

    /** Whether the main tunnel its share leaves to the first cutter is still to cut, stairs and all, and not given up. */
    private boolean mainOpen(WorldView world, List<Staircase.Cut> cuts) {
        return !blocked.contains(0) && share.filter(mine -> !mine.contains(0)).isPresent()
                && notReached(world, cuts.stream().filter(c -> c.tunnel() <= 0).toList(), Set.of());
    }

    private static boolean notReached(WorldView world, List<Staircase.Cut> cuts, Set<Integer> skipped) {
        return cuts.stream().anyMatch(c -> !skipped.contains(c.tunnel())
                && c.cells().stream().anyMatch(cell -> c.toCut(world, cell)));
    }

    /** The first cut, all open, with ore in sight of its stand ({@link #oreInSight}) - empty when none has. */
    private OptionalInt prospect(WorldView world, Staircase stairs, List<Staircase.Cut> cuts) {
        Set<BlockPos> floors = tunnelFloors(cuts);
        int tier = bestPickaxe();
        for (int k = 0; k < cuts.size(); k++) {
            Staircase.Cut cut = cuts.get(k);
            if (blocked.contains(cut.tunnel()) || share.filter(mine -> !mine.contains(cut.tunnel())).isPresent()
                    || cut.cells().stream().anyMatch(c -> cut.toCut(world, c))) {
                continue;
            }
            if (oreInSight(world, stairs, cut.stand(), cut, floors, tier).isPresent()) {
                return OptionalInt.of(k);
            }
        }
        return OptionalInt.empty();
    }

    /** How far from the eyes ore is broken: the server's block reach. */
    static final double ORE_REACH = 4.5;
    /** How far out across from the stand ore is followed: its drop near enough to be picked up. */
    static final int ORE_ACROSS = 2;
    /**
     * Ore beside the body standing on {@code from}, or beside the cut's cells - and any other ore in
     * reach of it with a face open, nearest first: the next block of a vein whose first block was
     * just mined, or the wall of a cave the tunnel crosses (operator, 2026-11-15: miners left coal
     * and copper behind - a vein runs eight to twenty blocks, and only those touching the tunnel were
     * taken). Outside the shaft's 3x3, not under a tunnel's floor, not left before, its drop got with
     * the pickaxe carried, nothing liquid beside it.
     */
    Optional<BlockPos> oreInSight(WorldView world, Staircase stairs, BlockPos from, Staircase.Cut cut) {
        return oreInSight(world, stairs, from, cut, tunnelFloors(stairs.cuts()), bestPickaxe());
    }

    /** The cells under the tunnels' floors - ore there is left, so as not to hole a floor. */
    private static Set<BlockPos> tunnelFloors(List<Staircase.Cut> cuts) {
        return cuts.stream().filter(c -> c.tunnel() >= 0).map(c -> c.feet().offset(0, -1, 0)).collect(Collectors.toSet());
    }

    /**
     * As {@link #oreInSight(WorldView, Staircase, BlockPos, Staircase.Cut)}, with the tunnels' floors
     * and the pickaxe's tier worked out once by a caller asking it of every cut: live (commit 512's
     * profile), each cut's ask built every cut of the mine again, a sixth of the garrison's CPU.
     */
    private Optional<BlockPos> oreInSight(WorldView world, Staircase stairs, BlockPos from, Staircase.Cut cut, Set<BlockPos> floors, int tier) {
        java.util.function.Predicate<BlockPos> takeable = at -> {
            if (!world.isOre(at.x(), at.y(), at.z()) || stairs.inShaft(at.x(), at.z()) || floors.contains(at) || leftOre.contains(at)) {
                return false;
            }
            Optional<Hardness> hardness = world.hardness(at.x(), at.y(), at.z());
            hardness.filter(h -> !h.drops(tier)).ifPresent(h -> wanting(at, h.pickaxeTier(), tier));
            return hardness.map(h -> h.drops(tier)).orElse(false) && !besideLiquid(world, at);
        };
        List<BlockPos> near = new ArrayList<>(List.of(from, from.offset(0, 1, 0)));
        near.addAll(cut.cells());
        for (BlockPos cell : near) {
            for (int[] d : FACES) {
                BlockPos at = cell.offset(d[0], d[1], d[2]);
                if (takeable.test(at)) {
                    return Optional.of(at);
                }
            }
        }
        double ex = from.x() + 0.5, ey = from.y() + EYE_HEIGHT, ez = from.z() + 0.5;
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -ORE_ACROSS; dx <= ORE_ACROSS; dx++) {
            for (int dy = -1; dy <= 3; dy++) {
                for (int dz = -ORE_ACROSS; dz <= ORE_ACROSS; dz++) {
                    BlockPos at = from.offset(dx, dy, dz);
                    double distance = Math.sqrt(Math.pow(at.x() + 0.5 - ex, 2) + Math.pow(at.y() + 0.5 - ey, 2) + Math.pow(at.z() + 0.5 - ez, 2));
                    // Ore first: nearly every cell isn't, and that's one lookup against open()'s six.
                    if (distance <= ORE_REACH && distance < bestDistance && takeable.test(at) && open(world, at)) {
                        best = at;
                        bestDistance = distance;
                    }
                }
            }
        }
        return Optional.ofNullable(best);
    }

    private static final int[][] FACES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    /** Whether a face of {@code cell} is open to the air: a block can be got at, and what it drops falls out. */
    private static boolean open(WorldView world, BlockPos cell) {
        for (int[] d : FACES) {
            if (!world.isSolid(cell.x() + d[0], cell.y() + d[1], cell.z() + d[2])) {
                return true;
            }
        }
        return false;
    }

    private static boolean besideLiquid(WorldView world, BlockPos cell) {
        for (int[] d : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}}) {
            if (world.isHazard(cell.x() + d[0], cell.y() + d[1], cell.z() + d[2])) {
                return true;
            }
        }
        return false;
    }

    /** The best pickaxe's mining tier carried, or {@link Hardness#HAND} with none. */
    private int bestPickaxe() {
        int best = Hardness.HAND;
        for (int slot = 0; slot < Inventory.SLOTS; slot++) {
            OptionalInt tier = ItemClassRegistry.miningTier(inventory.itemAt(slot));
            if (tier.isPresent()) {
                best = Math.max(best, tier.getAsInt());
            }
        }
        return best;
    }

    /** The water and lava cells in or beside {@code cut}'s cells: what's blocked before it's closed. */
    static List<BlockPos> hazardCells(WorldView world, Staircase.Cut cut) {
        List<BlockPos> wet = new ArrayList<>();
        for (BlockPos cell : cut.cells()) {
            for (int[] d : new int[][]{{0, 0, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}}) {
                BlockPos c = cell.offset(d[0], d[1], d[2]);
                if (world.isHazard(c.x(), c.y(), c.z()) && !wet.contains(c)) {
                    wet.add(c);
                }
            }
        }
        return wet;
    }

    /** Ticks spent walking to a cut's stand to block its water, so one it can't reach is closed unblocked. */
    private final java.util.Map<BlockPos, Integer> sealWalkTicks = new java.util.HashMap<>();
    /** How long it walks to block water before closing the path without: a minute and a half. */
    static final int SEAL_WALK_TICKS = 1_800;

    /** Ticks spent blocking each water or lava cell, so one that won't take a block is left. */
    private final java.util.Map<BlockPos, Integer> sealTicks = new java.util.HashMap<>();
    /** Why the stairs are closed below {@link #stairsClosedAt}, once water or lava is met beside a step - null till then. */
    private String stairsClosed;
    private int stairsClosedAt = Integer.MAX_VALUE;
    /** The head of the stairs {@link #stairsClosed} is for. */
    private BlockPos stairsClosedFor;

    /** Why making cut {@code k} would let in water or lava, or leave a body nothing to stand on. */
    static Optional<String> hazard(WorldView world, Staircase.Cut cut, int k) {
        String what = cut.tunnel() < 0 ? "step " + (k + 1) : cut.tunnel() == 0 ? "the main tunnel" : "branch " + cut.tunnel();
        for (BlockPos cell : cut.cells()) {
            for (int[] d : new int[][]{{0, 0, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}}) {
                if (world.isHazard(cell.x() + d[0], cell.y() + d[1], cell.z() + d[2])) {
                    return Optional.of("water or lava beside " + what + " at " + cell.offset(d[0], d[1], d[2]));
                }
            }
        }
        BlockPos floor = cut.feet().offset(0, -1, 0);
        if (!world.isSolid(floor.x(), floor.y(), floor.z())) {
            return Optional.of("no floor under " + what + " at " + floor + " - an open cave below");
        }
        return Optional.empty();
    }

    /**
     * Whether a block is being broken now. Between blocks the soldier's hands are free, so a routine
     * ranked above this one - making a stone pickaxe from the cobblestone the stairs gave - gets its
     * turn; one ranked below doesn't, since this one starts its next block first.
     */
    public synchronized boolean active() {
        return breacher.active();
    }

    /** Stops the dig under way. */
    public synchronized void stop() {
        breacher.stop();
        standAt = null;
    }
}
