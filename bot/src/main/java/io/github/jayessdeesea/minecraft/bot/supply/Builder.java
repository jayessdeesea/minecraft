package io.github.jayessdeesea.minecraft.bot.supply;

import static io.github.jayessdeesea.minecraft.bot.BodyMeasures.BODY_HEIGHT;
import static io.github.jayessdeesea.minecraft.bot.BodyMeasures.EYE_HEIGHT;
import static io.github.jayessdeesea.minecraft.bot.BodyMeasures.HALF_WIDTH;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.script.Answer;
import io.github.jayessdeesea.minecraft.bot.script.BlockAnswer;
import io.github.jayessdeesea.minecraft.bot.script.Script;
import io.github.jayessdeesea.minecraft.bot.script.Timings;
import io.github.jayessdeesea.minecraft.bot.script.Script.Expect;
import io.github.jayessdeesea.minecraft.bot.script.Script.Step;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.protocol.BlockFace;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * One soldier building: filling a plan of cells with blocks it carries - cobblestone first, then
 * planks, then logs, which it would rather keep for tools. Each cell is placed against a solid
 * neighbour, from within reach and clear of the soldier's own body; a cell that won't take a block
 * after a few tries is skipped. A cell someone stands in - a squadmate, a mob, a player watching -
 * is waited on, not tried: the server won't place a block into a body, and the body moves on. What to build is decided elsewhere; this only lays it. Driven by the
 * soldier's tick, like {@link Handover}.
 *
 * <p>A loop of short expect scripts, one per cell (docs/architecture.md § Behavior modeling): the material is
 * in hand when the server's resent inventory says so, and a block is in when the server's answer to the placement says
 * so - its block update. Acknowledged with no block, the placement is refused at once, and one never answered by
 * {@link Answer#BLOCK}'s deadline didn't land either: each a try that didn't land. A material swap that's never
 * answered stops the building, loudly.
 *
 * <p>The material goes into a hotbar slot holding no weapon or tool, so the soldier stays armed;
 * the slot it held before is selected again when the building stops.
 */
public final class Builder {

    private static final Logger LOG = LogManager.getLogger(Builder.class);

    /** Building material, in the order it's spent. */
    static final List<ItemClass> MATERIALS = List.of(ItemClass.COBBLESTONE, ItemClass.DIRT, ItemClass.PLANKS, ItemClass.LOG);
    /** Eyes to the centre of the cell: inside the server's 4.5-block interaction range. */
    static final double REACH = 4.0;
    /** For the server to resend the inventory after a swap. */
    static final int ANSWER_TICKS = 40;
    static final int ATTEMPTS = 3;
    /**
     * Before a try after one that didn't land, a wait: {@link #RETRY_TICKS}, doubling each try, and up to
     * {@link #RETRY_SPREAD} more by the soldier's name, so squadmates refused together don't try again together. A retry
     * changes something (AGENTS.md): a body in the cell has the time to move on.
     */
    static final int RETRY_TICKS = 10, RETRY_SPREAD = 10;
    /** How long a try waits on a body come into its cell before its act - not a try - and the cell goes back to being waited on. */
    static final int BODY_TICKS = 40;

    /** The ticks {@code soldier} waits before its next try at a cell, {@code tries} made and none landed. */
    static int retryWait(String soldier, int tries) {
        return (RETRY_TICKS << (tries - 1)) + Math.floorMod(soldier.hashCode(), RETRY_SPREAD);
    }

    /** How a tick went. */
    public sealed interface Progress {
        /** Building, or on the way to. */
        record Working() implements Progress {
        }

        /** Every cell of the plan is solid. */
        record Done() implements Progress {
        }

        /** Can't go on: {@code why}. */
        record Failed(String why) implements Progress {
        }
    }

    private final String name;
    private final PlaySession session;
    private final Inventory inventory;

    /**
     * How long a cell skipped is passed over, the first time - longer each time again, up to {@link #SKIP_MOST_TICKS}.
     * Skipped for good, a fixture whose stand a builder once couldn't get to was never put up: in the squad simulation a
     * chunk farm's chest, and one of its field torches (backlog/renewables.md).
     */
    static final long SKIP_TICKS = 1200, SKIP_MOST_TICKS = 12_000;

    private Setbacks<BlockPos> skipped = new Setbacks<>(SKIP_TICKS, SKIP_MOST_TICKS);
    private long ticks;
    private BlockPos target;
    private int attempts;
    private Script script;
    private WorldView world;
    /** Where the soldier stood at its last tick: its own body is never in the way of its block. */
    private Position at;
    private int previousHotbar = -1;
    private Position standAt;
    /** Ticks spent walking to reach {@link #target}: a stand it never reaches skips the cell. */
    private int walking;
    /** How long a walk to a stand may take before the cell it's for is given up. */
    static final int WALK_TICKS = 400;
    private Position lookAt;
    /** Where it may stand to put a block in a cell: anywhere in reach, unless the block's facing is taken from where it's put from. */
    private java.util.function.BiPredicate<BlockPos, Position> from = (cell, stand) -> true;

    /** Its blocks are put only from a stand {@code from} allows for their cell: a gate faces the way its builder looks. */
    public synchronized void putFrom(java.util.function.BiPredicate<BlockPos, Position> from) {
        this.from = from;
    }
    private boolean done;

    /** What it builds with, in the order it's spent. */
    private final List<ItemClass> materials;
    /** Its routine's timed acts, where its scripts record them. */
    private final Timings.Kept timings;

    /** A builder of walls and steps whose scripts record their timed acts into {@code timings}, its routine's. */
    public Builder(String name, PlaySession session, Inventory inventory, Timings.Kept timings) {
        this(name, session, inventory, MATERIALS, timings);
    }

    /**
     * A builder with {@code materials} only - a workshop's fixture, say, built from its one item - whose scripts record
     * their timed acts into {@code timings}, its routine's.
     */
    public Builder(String name, PlaySession session, Inventory inventory, List<ItemClass> materials, Timings.Kept timings) {
        this.name = name;
        this.session = session;
        this.inventory = inventory;
        this.materials = List.copyOf(materials);
        this.timings = timings;
    }

    /** Whether the last tick found every cell of the plan solid. */
    public synchronized boolean done() {
        return done;
    }

    /** Where the soldier should stand to reach the cell it's working on, when it isn't within reach. */
    public synchronized Optional<Position> standAt() {
        return Optional.ofNullable(standAt);
    }

    /** What to face this tick: the face being built against. */
    public synchronized Optional<Position> lookAt() {
        return Optional.ofNullable(lookAt);
    }

    /** One tick of building {@code plan}, in order, moving about as needed to reach each cell. */
    public synchronized Progress tick(Position soldier, WorldView world, List<BlockPos> plan) {
        return tick(soldier, world, plan, false);
    }

    /**
     * One tick of building {@code plan} from where the soldier stands - inside a hut it's walling in,
     * where walking off to reach a cell would leave it outside. A cell out of reach is skipped.
     */
    public synchronized Progress tickInPlace(Position soldier, WorldView world, List<BlockPos> plan) {
        return tick(soldier, world, plan, true);
    }

    private Progress tick(Position soldier, WorldView world, List<BlockPos> plan, boolean inPlace) {
        this.world = world;
        this.at = soldier;
        ticks++;
        lookAt = null;
        done = false;
        if (script != null) {
            switch (script.tick()) {
                case Script.Status.Running _, Script.Status.Interrupted _ -> {
                    return new Progress.Working();
                }
                case Script.Status.Done _ -> script = null; // on to the next cell
                case Script.Status.Failed(String step, String reason) -> {
                    script = null;
                    if (step.equals(MATERIAL_IN_HAND)) {
                        stop();
                        return new Progress.Failed("couldn't take a block in hand: " + reason);
                    }
                    // The act never went, and the block isn't in hand: no try, and no second wait. Another fault - nothing
                    // left to build against - is the script's warning alone.
                    if (attempts == triesAtScript && !materialInHand()) {
                        handLosses++;
                        LOG.info("{} lost the block from its hand before try {} at {}: taking it again, not counted", name, attempts + 1, target);
                    }
                    // A try that didn't land: counted, and tried again after a wait, up to ATTEMPTS.
                }
            }
        }
        if (target != null && holds(world, target)) {
            target = null;
            fresh();
            walking = 0;
        }
        if (target != null && attempts >= ATTEMPTS) {
            LOG.warn("{} couldn't place a block at {} - skipping it", name, target);
            skipped.failed(target, ticks);
            target = null;
            fresh();
        }
        Set<BlockPos> passed = skipped.barredNow(ticks);
        List<BlockPos> remaining = plan.stream().filter(cell -> !holds(world, cell) && !passed.contains(cell)).toList();
        if (remaining.isEmpty()) {
            stop();
            done = passed.isEmpty();
            return done ? new Progress.Done() : new Progress.Failed(passed.size() + " cell(s) wouldn't take a block");
        }
        if (target == null) {
            target = remaining.stream().filter(cell -> support(world, cell).isPresent()).findFirst().orElse(null);
            if (target == null) {
                stop();
                return new Progress.Failed("nothing to build against for the " + remaining.size() + " cell(s) left");
            }
        }
        int material = materials.stream().mapToInt(inventory::slotOf).filter(slot -> slot >= 0).findFirst().orElse(-1);
        if (material < 0) {
            stop();
            return new Progress.Failed("no blocks to build with");
        }
        if (!withinReach(soldier, target) || overlaps(soldier, target) || !from.test(target, soldier)) {
            standAt = inPlace ? null : standingSpot(world, soldier, target, from).orElse(null);
            // A stand the soldier never gets to - no route there - gives the cell up, as one with no
            // stand does: live in the squad simulation, a filler stood still for good walking nowhere.
            if (standAt != null && ++walking > WALK_TICKS) {
                LOG.info("{} couldn't get to {} to build {} - skipping it", name, standAt, target);
                standAt = null;
            }
            if (standAt == null) {
                skipped.failed(target, ticks);
                target = null;
                fresh();
                walking = 0;
            }
            return new Progress.Working();
        }
        standAt = null;
        walking = 0;
        if (occupied(world, soldier, target)) {
            if (!waitingOn) {
                LOG.info("{} waits for whoever is standing at {} to move", name, target);
                waitingOn = true;
            }
            return new Progress.Working();
        }
        waitingOn = false;
        // A torch standing where a block of ground goes is taken up first - it breaks at a touch - and the block put in
        // its cell on the next try. Live (field698), a torch in a farm's ground cell, a block under the farm's level, read
        // as the cell filled already: its squad stood at it as fillers for hours, "1 left", and none of them sowed.
        if (world.isTorch(target.x(), target.y(), target.z()) && !materials.contains(ItemClass.TORCH)) {
            session.startDigging(target.x(), target.y(), target.z());
            session.finishDigging(target.x(), target.y(), target.z());
            return new Progress.Working();
        }
        script = place(target);
        script.tick();
        return new Progress.Working();
    }

    /** Whether it's waiting on a body in the cell it's building. */
    private boolean waitingOn;

    /** Whether a body other than the builder's own overlaps {@code cell}. */
    private static boolean occupied(WorldView world, Position soldier, BlockPos cell) {
        return world.bodiesNear(new Position(cell.x() + 0.5, cell.y(), cell.z() + 0.5), 2).stream()
                .filter(b -> Math.abs(b.x() - soldier.x()) > 1e-6 || Math.abs(b.y() - soldier.y()) > 1e-6 || Math.abs(b.z() - soldier.z()) > 1e-6)
                .anyMatch(b -> b.x() + HALF_WIDTH > cell.x() && b.x() - HALF_WIDTH < cell.x() + 1
                        && b.z() + HALF_WIDTH > cell.z() && b.z() - HALF_WIDTH < cell.z() + 1
                        && b.y() < cell.y() + 1 && b.y() + BODY_HEIGHT > cell.y());
    }

    private static final String MATERIAL_IN_HAND = "a block in hand";

    /** The tick the next try at the cell may act from, and the tries made when its wait was set: one wait a try. */
    private long readyAt;
    private int waitedFor;
    /** The tries made when the script under way was made: one not moved past it never acted. */
    private int triesAtScript;
    /** How often the block left the hand before a try's act - each said as it happens. */
    private int handLosses;

    /** No tries made, and no wait: a new cell is tried at once, never after what was left of the last one's wait. */
    private void fresh() {
        attempts = 0;
        waitedFor = 0;
        readyAt = ticks;
    }

    /** How often the block has left its hand before a try's act, taken again and not counted: what its log says, for a test. */
    synchronized int handLosses() {
        return handLosses;
    }

    /** The tries made at the cell under way. */
    synchronized int tries() {
        return attempts;
    }

    /**
     * Material in hand, then one try at putting a block in {@code cell}: after a wait, when one has been tried and didn't
     * land. The wait comes before the block is taken in hand, and a cell that comes to hold what it was to get meanwhile
     * is not tried (each step's {@code skipIf}); a block taken from the hand before the act is taken again and is not
     * counted as a try. A body in the cell is read again as the act comes up: nothing is sent while one is there, and one
     * there past {@link #BODY_TICKS} ends the script with no try made, the cell waited on as before it was chosen.
     */
    private Script place(BlockPos cell) {
        int[] sent = {0}; // the placement's sequence
        if (attempts > 0 && waitedFor != attempts) {
            readyAt = ticks + retryWait(name, attempts);
            waitedFor = attempts;
            LOG.info("{} tries {} again in {} ticks: try {} of {}", name, cell, readyAt - ticks, attempts + 1, ATTEMPTS);
        }
        triesAtScript = attempts;
        int wait = (int) Math.max(0, readyAt - ticks);
        return new Script(name, List.of(
                new Step(MATERIAL_IN_HAND, () -> holds(world, cell) || ticks >= readyAt && materialInHand(), () -> {
                    int material = materials.stream().mapToInt(inventory::slotOf).filter(slot -> slot >= 0).findFirst()
                            .orElseThrow(() -> new IllegalStateException("no blocks to build with"));
                    int hotbar = freeHotbarSlot();
                    if (previousHotbar < 0) {
                        previousHotbar = inventory.heldHotbarSlot();
                    }
                    if (material != Inventory.HOTBAR_FIRST + hotbar) {
                        session.swapWithHotbar(0, 0, material, hotbar); // stale state: the server resends the inventory
                    }
                    session.selectHotbarSlot(hotbar);
                    inventory.selectHotbar(hotbar);
                }, new Expect("building material in hand", this::materialInHand, ANSWER_TICKS), wait + 1).whenReady(() -> ticks >= readyAt),
                new Step("place a block at " + cell, () -> holds(world, cell), () -> {
                    // Never a tool or weapon used on the block: another routine's rearm can take the block from the hand
                    // between the steps - in the squad simulation a paver's footing put its sword back as a farmer's fill began.
                    if (!materialInHand()) {
                        throw new IllegalStateException("the block left the hand before it went in");
                    }
                    BlockFace face = support(world, cell).orElseThrow(() -> new IllegalStateException("nothing to build against"));
                    BlockPos against = cell.offset(face.dx, face.dy, face.dz);
                    BlockFace toward = face.opposite();
                    // DeterministicSoldier.lookAt aims at chest height above the position it's given.
                    lookAt = new Position(against.x() + 0.5 + toward.dx * 0.5, against.y() + 0.5 + toward.dy * 0.5 - 1.2,
                            against.z() + 0.5 + toward.dz * 0.5);
                    if (attempts > 0) {
                        // A block that didn't land: something not solid but not replaceable either - a
                        // flower, a sapling - fills the cell. Those break at a touch; an empty cell
                        // ignores the dig.
                        session.watch(cell.x(), cell.y(), cell.z());
                        session.startDigging(cell.x(), cell.y(), cell.z());
                        session.finishDigging(cell.x(), cell.y(), cell.z());
                    } else {
                        session.watch(cell.x(), cell.y(), cell.z());
                    }
                    sent[0] = session.useBlockFace(against.x(), against.y(), against.z(), toward); // its sequence covers the dig before it
                    attempts++;
                }, BlockAnswer.expect("the block at " + cell + " in", "place", 0, () -> sent[0], session, cell, () -> world, w -> holds(w, cell)),
                        BODY_TICKS).whenReady(() -> !occupied(world, at, cell))), List.of(), timings);
    }

    private boolean materialInHand() {
        Optional<ItemClass> held = ItemClassRegistry.classOf(inventory.itemAt(Inventory.HOTBAR_FIRST + inventory.heldHotbarSlot()));
        return held.isPresent() && materials.contains(held.get());
    }

    /** The cells it's given up on, for now. */
    public synchronized Set<BlockPos> skipped() {
        return skipped.barredNow(ticks);
    }

    /** Tries again every cell given up on - the ground changed (a breach found), so a cell that wouldn't take a block may now. */
    public synchronized void retrySkipped() {
        skipped = new Setbacks<>(SKIP_TICKS, SKIP_MOST_TICKS);
    }

    /** Stops building: the weapon or tool held before goes back in hand. */
    public synchronized void stop() {
        standAt = null;
        script = null;
        target = null;
        fresh();
        if (previousHotbar >= 0) {
            session.selectHotbarSlot(previousHotbar);
            inventory.selectHotbar(previousHotbar);
            previousHotbar = -1;
        }
    }

    /**
     * The side of {@code cell} with a solid block to build against, if any - below first. Not a
     * crafting table, furnace or chest: clicking one opens it, and no block goes in.
     */
    public static Optional<BlockFace> support(WorldView world, BlockPos cell) {
        for (BlockFace face : List.of(BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.WEST, BlockFace.EAST, BlockFace.UP)) {
            int x = cell.x() + face.dx, y = cell.y() + face.dy, z = cell.z() + face.dz;
            if (world.isSolid(x, y, z) && world.workstation(x, y, z).isEmpty() && !world.isChest(x, y, z)) {
                return Optional.of(face);
            }
        }
        return Optional.empty();
    }

    /** What a soldier keeps in its hotbar whatever it builds: its weapons and tools. */
    private static final Set<ItemClass> KEPT_IN_HAND = Set.of(ItemClass.WEAPON, ItemClass.PICKAXE, ItemClass.HOE, ItemClass.SHIELD);

    /**
     * The hotbar slot to build from - the last, out of the way: one empty or holding building
     * material, else one holding anything but a weapon or tool, swapped out to where the material
     * was. Live, two soldiers whose hotbars held bread, torches and seeds failed every block they
     * were given, three times a second.
     */
    private int freeHotbarSlot() {
        for (int hotbar = 8; hotbar >= 0; hotbar--) {
            Optional<ItemClass> held = ItemClassRegistry.classOf(inventory.itemAt(Inventory.HOTBAR_FIRST + hotbar));
            if (held.isEmpty() || materials.contains(held.get())) {
                return hotbar;
            }
        }
        for (int hotbar = 8; hotbar >= 0; hotbar--) {
            Optional<ItemClass> held = ItemClassRegistry.classOf(inventory.itemAt(Inventory.HOTBAR_FIRST + hotbar));
            if (held.isPresent() && !KEPT_IN_HAND.contains(held.get())) {
                return hotbar;
            }
        }
        // Every slot a weapon or a tool: a second of one carried, swapped out to the pack (Inventory.spareHotbarSlot).
        return inventory.spareHotbarSlot();
    }

    /**
     * Whether {@code cell} holds what was put there: a block in the cell itself - not the cell over a fence, which a
     * fence's collision makes read solid ({@link WorldView#solidHere}) - or a torch or a gate, neither of which is solid.
     * Read as solid, a torch was never seen to land, and its cell was tried again and skipped.
     */
    private static boolean solid(WorldView world, BlockPos cell) {
        return world.solidHere(cell.x(), cell.y(), cell.z()) || world.isTorch(cell.x(), cell.y(), cell.z())
                || world.isGate(cell.x(), cell.y(), cell.z());
    }

    /** Whether {@code cell} holds what this builder puts there ({@link #solid}): a torch does only for one that builds with torches. */
    private boolean holds(WorldView world, BlockPos cell) {
        return solid(world, cell) && (materials.contains(ItemClass.TORCH) || !world.isTorch(cell.x(), cell.y(), cell.z()));
    }

    static boolean withinReach(Position soldier, BlockPos cell) {
        return withinReach(soldier, cell, 0);
    }

    /**
     * How much nearer than reach a stand is chosen: a soldier is brought within 0.3 of a stand's centre, not onto it, and
     * in the squad simulation a filler stood 0.3 off a stand at the edge of reach, out of it, and gave its cell up.
     */
    static final double STAND_MARGIN = 0.45;

    private static boolean withinReach(Position soldier, BlockPos cell, double margin) {
        double dx = cell.x() + 0.5 - soldier.x();
        double dy = cell.y() + 0.5 - (soldier.y() + EYE_HEIGHT);
        double dz = cell.z() + 0.5 - soldier.z();
        return Math.sqrt(dx * dx + dy * dy + dz * dz) <= REACH - margin;
    }

    /** Whether the soldier's body - 0.6 wide, two cells tall - is in {@code cell}. */
    static boolean overlaps(Position soldier, BlockPos cell) {
        boolean horizontal = soldier.x() + HALF_WIDTH > cell.x() && soldier.x() - HALF_WIDTH < cell.x() + 1
                && soldier.z() + HALF_WIDTH > cell.z() && soldier.z() - HALF_WIDTH < cell.z() + 1;
        int feet = (int) Math.floor(soldier.y());
        return horizontal && (cell.y() == feet || cell.y() == feet + 1);
    }

    /**
     * The nearest cell within reach of {@code cell} that a soldier can stand in without being in it
     * - up to two above it, as on a ledge building the stair down from it: live in the squad
     * simulation, a soldier with the blocks for its own stair skipped its top step, the one stand
     * that reaches it left unlooked at.
     */
    private static Optional<Position> standingSpot(WorldView world, Position soldier, BlockPos cell, java.util.function.BiPredicate<BlockPos, Position> from) {
        Position best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int dy = -3; dy <= 2; dy++) {
                    int x = cell.x() + dx;
                    int y = cell.y() + dy;
                    int z = cell.z() + dz;
                    Position spot = new Position(x + 0.5, y, z + 0.5);
                    if (!world.isSolid(x, y - 1, z) || world.isSolid(x, y, z) || world.isSolid(x, y + 1, z) || world.isHazard(x, y, z)
                            || !withinReach(spot, cell, STAND_MARGIN) || overlaps(spot, cell) || !from.test(cell, spot)) {
                        continue;
                    }
                    double distance = Math.hypot(spot.x() - soldier.x(), spot.z() - soldier.z()) + Math.abs(spot.y() - soldier.y());
                    if (distance < bestDistance) {
                        best = spot;
                        bestDistance = distance;
                    }
                }
            }
        }
        return Optional.ofNullable(best);
    }
}
