package io.github.jayessdeesea.minecraft.bot.craft;

import static io.github.jayessdeesea.minecraft.bot.BodyMeasures.EYE_HEIGHT;
import io.github.jayessdeesea.minecraft.bot.Acts;
import io.github.jayessdeesea.minecraft.command.telemetry.Act;
import io.github.jayessdeesea.minecraft.bot.craft.CraftPlan.Batch;
import io.github.jayessdeesea.minecraft.bot.craft.CraftPlan.Session;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.script.Script;
import io.github.jayessdeesea.minecraft.bot.script.Script.Expect;
import io.github.jayessdeesea.minecraft.bot.script.Script.Guard;
import io.github.jayessdeesea.minecraft.bot.script.Script.Step;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.bot.world.Workstation;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.protocol.ContainerUpdate;
import io.github.jayessdeesea.minecraft.protocol.ItemSlot;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;

/**
 * A soldier making what it wants from what it carries: a {@link CraftPlan} run as an expect
 * {@link Script}. Each batch is made in rounds - as many crafts at once as the stacks allow - and
 * each round is confirmed by more of the thing in the inventory, not by time passing. A table or
 * furnace already standing within reach is used, whoever put it there; one is placed only when
 * none is.
 *
 * <p>It runs under three guards. <b>Still wanted</b>: what it's asked for now is all in what it's making - asked
 * for less, it keeps on; asked for something new, or more, it stops and plans again. In the squad simulation a farmer
 * asked for fences and a chest, then for the chest alone once the fences were made, dropped the chest's run each time
 * and went round again a log at a time. <b>Stations
 * still in reach</b>: a table or furnace the plan found standing, and so doesn't make, hasn't gone
 * out of reach. <b>No
 * threat</b>: a hostile near interrupts it - the windows close and the soldier is free to fight
 * with what it has - except when it has no weapon, a weapon is part of the plan, and the table is
 * open: then the weapon is a click away, and it finishes it first. An interruption isn't a fault:
 * there's no backoff, and the next run picks up where this one stopped, since a fresh plan counts
 * what's already made - and what it left smelting in a furnace still in reach, which the next run
 * collects first: a furnace keeps smelting with nobody at it. A fault - an answer that doesn't come - fails loudly and backs off
 * {@link #COOLDOWN_TICKS}.
 *
 * <p>A table is shared - each player's grid is its own - but a furnace isn't: what's in it is
 * whoever's takes it. So a soldier holds the furnace it smelts in, in the {@code furnaces} every
 * soldier shares, until it has collected what it left there; another soldier finds a held furnace
 * as good as absent, and puts down its own. A furnace is held by the soldier, not by one of its
 * crafters: its torchmaking and its armourer use the same one.
 *
 * <p>Every click goes out with a stale state ID, so the server answers with the whole window and
 * {@link Inventory} stays exact. Held items go through a hotbar slot with no weapon or tool, so the
 * soldier stays armed. Driven by the soldier's tick and its connection's container updates;
 * synchronized because those are two threads.
 */
public final class Crafter {

    private static final Logger LOG = LogManager.getLogger(Crafter.class);

    /** The server answers a click, a placement or an open within a tick or two; this is the margin. */
    static final int ANSWER_TICKS = 40;
    /** One smelt takes 200 ticks; the margin covers the furnace lighting its fuel. */
    static final int SMELT_TICKS = 300;
    static final int COOLDOWN_TICKS = 1200;
    /** Menu registry IDs: {@code minecraft:crafting} and {@code minecraft:furnace}. */
    static final int CRAFTING_MENU = 12;
    static final int FURNACE_MENU = 14;
    /** Slots before the inventory's in each window: a table's result and 3x3 grid; a furnace's in, fuel, out. */
    static final int TABLE_SLOTS = 10;
    static final int FURNACE_SLOTS = 3;
    private static final int RESULT = 0;
    private static final int FURNACE_IN = 0;
    private static final int FURNACE_FUEL = 1;
    private static final int FURNACE_OUT = 2;
    private static final int MAX_STACK = 64;
    /** How far a player can use a block from, eye to block centre (the player's block_interaction_range, 4.5). */
    static final double REACH = 4.5;

    /** How a tick left things. */
    public enum Outcome { IDLE, WORKING, MADE, FAILED, INTERRUPTED }

    private final String name;
    private final PlaySession session;
    private final Inventory inventory;

    private Script script;
    private CraftPlan plan;
    /** The stations the plan under way found within reach, and so doesn't make. */
    private Set<Workstation> plannedOn = Set.of();
    private Map<Recipe, Integer> wanted = Map.of();
    private Map<Recipe, Integer> asked = Map.of();
    private boolean threatened;
    private int cooldown;
    private String failure;
    /** Whether a step of the run under way found no slot free for what it makes: the run ends failed. */
    private boolean noRoom;
    private Position soldier;
    private WorldView world;
    private int windowId = -1;
    private int windowSlots;
    private int openedMenu = -1;
    private boolean contentsSeen;
    /** Whether it has asked for a window and not yet heard it opened: the only open it claims. */
    private boolean opening;
    @SuppressWarnings("unchecked")
    private final Optional<ItemSlot>[] furnace = new Optional[FURNACE_SLOTS];
    /** The furnace whose window is open. */
    private BlockPos furnaceAt;
    /** What it left smelting, by furnace: made by now or soon, though not yet in the inventory. */
    private final Map<BlockPos, Map<ItemClass, Integer>> smelting = new HashMap<>();

    /** Each furnace in use, and the soldier holding it - shared between soldiers. */
    private final Map<BlockPos, String> furnaces;
    /**
     * The one table its orders name it to work at - a baker's, its duty order's (command.DutyOrder) - else none, and any
     * table near is used. Named, no other table is: where it's worked is its squad leader's, not the soldier's.
     */
    private Optional<BlockPos> table = Optional.empty();

    /** @param acts where each craft is noted: the acts of the routine it crafts for */
    public Crafter(String name, PlaySession session, Inventory inventory, Map<BlockPos, String> furnaces, Acts.Kept acts) {
        this.acts = acts;
        this.name = name;
        this.session = session;
        this.inventory = inventory;
        this.furnaces = furnaces;
        Arrays.fill(furnace, Optional.empty());
    }

    private final Acts.Kept acts;

    public synchronized boolean active() {
        return script != null;
    }

    /** Works at {@code table} only, from now - none, at any table near. */
    public synchronized void workAt(Optional<BlockPos> table) {
        this.table = table;
    }

    /** Why the last run failed, while the soldier waits out its cooldown. */
    public synchronized Optional<String> failure() {
        return cooldown > 0 ? Optional.ofNullable(failure) : Optional.empty();
    }

    /** What the run under way makes, empty when none is. */
    public synchronized Map<Recipe, Integer> making() {
        return script == null ? Map.of() : wanted;
    }

    /** The plan for having {@code wanted}, from what's carried and the stations within reach of {@code soldier} it may use. */
    public synchronized CraftPlan plan(Map<Recipe, Integer> wanted, WorldView world, Position soldier) {
        return CraftPlan.of(wanted, Stock.of(inventory), stationsInReach(world, soldier));
    }

    private Set<Workstation> stationsInReach(WorldView world, Position soldier) {
        Set<Workstation> inReach = EnumSet.noneOf(Workstation.class);
        for (Workstation station : Workstation.values()) {
            if (usable(world, soldier, station).isPresent()) {
                inReach.add(station);
            }
        }
        return inReach;
    }

    /**
     * The nearest {@code station} block within {@code radius} blocks across (and four up or down) of
     * {@code soldier} that this soldier may use - one to walk to rather than make again.
     */
    public synchronized Optional<BlockPos> nearestUsable(WorldView world, Position soldier, Workstation station, int radius) {
        BlockPos feet = BlockPos.containing(soldier.x(), soldier.y(), soldier.z());
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -4; dy <= 4; dy++) {
                    BlockPos cell = feet.offset(dx, dy, dz);
                    double distance = dx * dx + dy * dy + dz * dz;
                    if (distance < bestDistance && world.workstation(cell.x(), cell.y(), cell.z()).equals(Optional.of(station))
                            && furnaces.getOrDefault(cell, name).equals(name) && (station == Workstation.FURNACE || table.isEmpty() || table.get().equals(cell))) {
                        best = cell;
                        bestDistance = distance;
                    }
                }
            }
        }
        return Optional.ofNullable(best);
    }

    /** Whether a {@code station} this soldier may use is within reach of {@code soldier}. */
    public synchronized boolean usableInReach(WorldView world, Position soldier, Workstation station) {
        return usable(world, soldier, station).isPresent();
    }

    /** The nearest {@code station} in reach this soldier may use: any table - the one named, if one is - a furnace nobody else holds. */
    private Optional<BlockPos> usable(WorldView world, Position soldier, Workstation station) {
        if (station != Workstation.FURNACE) {
            return table.isEmpty() ? inReach(world, soldier, station)
                    : table.filter(t -> withinReach(soldier, t) && world.workstation(t.x(), t.y(), t.z()).equals(Optional.of(station)));
        }
        Set<BlockPos> others = new HashSet<>();
        furnaces.forEach((at, holder) -> {
            if (!holder.equals(name)) {
                others.add(at);
            }
        });
        return inReach(world, soldier, station, others);
    }

    /**
     * Each tick: starts making {@code wanted} - at least that many of what each recipe makes - when it can and
     * isn't {@code threatened}, and advances the run under way. Empty {@code wanted} asks for nothing.
     */
    public synchronized Outcome tick(Position soldier, WorldView world, Map<Recipe, Integer> wanted, boolean threatened) {
        this.soldier = soldier;
        this.world = world;
        this.asked = wanted;
        this.threatened = threatened;
        if (cooldown > 0) {
            cooldown--;
        }
        if (script == null) {
            if (wanted.isEmpty() || threatened || cooldown > 0) {
                return Outcome.IDLE;
            }
            // What it left smelting in a furnace in reach counts as made: collected first.
            Map<BlockPos, Map<ItemClass, Integer>> collecting = new LinkedHashMap<>();
            smelting.forEach((at, items) -> {
                if (withinReach(soldier, at) && world.workstation(at.x(), at.y(), at.z()).equals(Optional.of(Workstation.FURNACE))) {
                    collecting.put(at, items);
                }
            });
            Map<ItemClass, Integer> collected = new EnumMap<>(ItemClass.class);
            collecting.values().forEach(items -> items.forEach((itemClass, count) -> collected.merge(itemClass, count, Integer::sum)));
            Set<Workstation> inReach = stationsInReach(world, soldier);
            CraftPlan next = CraftPlan.of(wanted, Stock.of(inventory).plus(collected), inReach);
            List<Step> steps = new ArrayList<>();
            collecting.keySet().forEach(at -> {
                steps.add(open(Workstation.FURNACE, FURNACE_MENU, Optional.of(at)));
                steps.add(collect(at));
            });
            if (next.feasible()) {
                steps.addAll(steps(next));
            }
            if (steps.isEmpty()) {
                return Outcome.IDLE;
            }
            // What's made is taken into the pack, and wants a slot to go in: with none free the server leaves it in the
            // grid, and the run waits on an inventory that never comes. Said, and tried again once the pack has room.
            if (!slotFree()) {
                failure = "can't make " + describe(wanted) + ": no room in its pack for it";
                LOG.warn("{} {} - {}", name, failure, inventory.summary());
                cooldown = COOLDOWN_TICKS;
                return Outcome.FAILED;
            }
            noRoom = false;
            plan = next;
            plannedOn = inReach;
            this.wanted = Map.copyOf(wanted);
            failure = null;
            LOG.info("{} crafts {} - {}{} - {}", name, describe(wanted), collecting.isEmpty() ? "" : "collecting " + collecting + " first, then ",
                    next.feasible() ? describe(next) : "short of " + next.short_(), inventory.summary());
            script = new Script(name, steps, List.of(
                    new Guard("no longer wanted", () -> within(this.asked, this.wanted)),
                    // The plan didn't make what it found standing: gone out of reach, it's planned again.
                    new Guard("a station it planned on still in reach", () -> plannedOn.stream()
                            .allMatch(s -> usable(this.world, this.soldier, s).isPresent())),
                    new Guard("a hostile near", () -> !this.threatened || finishingWeapon()),
                    // A step's make took the last free slot - planks, sticks - and the next has nowhere to go.
                    new Guard("room in its pack for what it makes", () -> !noRoom)));
        }
        return switch (script.tick()) {
            case Script.Status.Running() -> Outcome.WORKING;
            case Script.Status.Done() -> {
                // What it made is a CRAFT act a gain (bot.Acts), not a line.
                end(0);
                yield Outcome.MADE;
            }
            case Script.Status.Interrupted(String step, String guard) -> {
                if (noRoom) {
                    failure = "can't make " + describe(this.wanted) + ": no room in its pack for it";
                    LOG.warn("{} {} at '{}' - {}", name, failure, step, inventory.summary());
                    end(COOLDOWN_TICKS);
                    yield Outcome.FAILED;
                }
                if (!asked.equals(this.wanted)) {
                    // What changed, so a run dropped over and over shows why: live, a loaf was
                    // started and dropped 518 times, and the log never said what it was asked instead.
                    LOG.info("{} was asked for {} and is now asked for {}", name, describe(this.wanted),
                            asked.isEmpty() ? "nothing" : describe(asked));
                }
                end(0);
                yield Outcome.INTERRUPTED;
            }
            case Script.Status.Failed(String step, String reason) -> {
                LOG.warn("{} gives up crafting {} at '{}' - {} - {}", name, describe(this.wanted), step, reason, inventory.summary());
                failure = "can't make " + describe(this.wanted) + ": " + step + ": " + reason;
                end(COOLDOWN_TICKS);
                yield Outcome.FAILED;
            }
        };
    }

    /** A weapon it lacks, at an open table: finished before it turns to fight. */
    private boolean finishingWeapon() {
        return plan.makes(ItemClass.WEAPON) && inventory.count(ItemClass.WEAPON) == 0 && openedMenu == CRAFTING_MENU && windowId >= 0;
    }

    private List<Step> steps(CraftPlan plan) {
        List<Step> steps = new ArrayList<>();
        for (Session visit : plan.sessions()) {
            switch (visit.station()) {
                case GRID -> visit.batches().forEach(b -> steps.add(craft(b, false)));
                case TABLE -> {
                    steps.add(open(Workstation.CRAFTING_TABLE, CRAFTING_MENU, Optional.empty()));
                    visit.batches().forEach(b -> steps.add(craft(b, true)));
                }
                case FURNACE -> {
                    steps.add(open(Workstation.FURNACE, FURNACE_MENU, Optional.empty()));
                    visit.batches().forEach(b -> steps.add(smelt(b)));
                }
            }
        }
        return steps;
    }

    /** Whether the pack has a slot with nothing in it. */
    private boolean slotFree() {
        return java.util.stream.IntStream.rangeClosed(Inventory.MAIN_FIRST, Inventory.HOTBAR_LAST).anyMatch(slot -> inventory.itemAt(slot) < 0);
    }

    /** A batch in rounds, each as many crafts at once as the stacks allow, each confirmed by more of what it makes. */
    private Step craft(Batch batch, boolean atTable) {
        Recipe recipe = batch.recipe();
        int[] made = {0};
        return Step.untilEach(recipe.name() + " x" + batch.yield(), () -> made[0] >= batch.yield(), () -> {
            int window;
            if (atTable) {
                window = windowId;
            } else {
                close(); // the grid's clicks go nowhere while another window is open
                window = 0;
            }
            if (!slotFree()) {
                noRoom = true;
                return new Expect("room in its pack for " + recipe.makes(), () -> false);
            }
            int crafts = (batch.yield() - made[0] + recipe.yield() - 1) / recipe.yield();
            int before = inventory.count(recipe.makes());
            Map<Integer, Integer> held = inventory.countsOf(recipe.makes());
            lay(window, atTable ? 3 : 2, recipe, crafts);
            session.quickMove(window, 0, RESULT);
            if (!atTable) {
                session.closeContainer(0); // anything left in the grid back to the inventory
            }
            return new Expect("more " + recipe.makes() + " in the inventory", () -> {
                int now = inventory.count(recipe.makes());
                if (now > before) {
                    made[0] += now - before;
                    acts.gained(Act.Kind.CRAFT, held, inventory.countsOf(recipe.makes()), Map.of("recipe", recipe.name()));
                    return true;
                }
                return false;
            });
        }, ANSWER_TICKS);
    }

    /**
     * Lays {@code crafts} crafts' worth of {@code recipe} into the grid of {@code window}, as many as
     * one stack per cell allows: a cell holds one kind of item, so an oak plank can't go on a birch one.
     */
    private void lay(int window, int width, Recipe recipe, int crafts) {
        Map<Integer, ItemClass> cells = recipe.cells(width);
        int times = Math.min(crafts, MAX_STACK);
        Map<Integer, Integer> source = assign(cells, times);
        while (source == null && --times > 0) {
            source = assign(cells, times);
        }
        if (source == null) {
            throw new IllegalStateException("not enough in any one stack to lay out a " + recipe.name() + " - " + inventory.summary());
        }
        Map<Integer, List<Integer>> bySource = new LinkedHashMap<>();
        source.forEach((cell, slot) -> bySource.computeIfAbsent(slot, s -> new ArrayList<>()).add(cell));
        int each = times;
        bySource.forEach((slot, into) -> {
            int windowSlot = window == 0 ? slot : slot - Inventory.MAIN_FIRST + windowSlots;
            session.click(window, 0, windowSlot, false); // the stack onto the cursor,
            for (int cell : into) {
                for (int i = 0; i < each; i++) {
                    session.click(window, 0, cell, true); // one at a time into each of its cells,
                }
            }
            session.click(window, 0, windowSlot, false); // the rest back
        });
    }

    /** For each cell, an inventory slot of its class with {@code each} to spare for it - or null if they won't go round. */
    private Map<Integer, Integer> assign(Map<Integer, ItemClass> cells, int each) {
        Map<Integer, Integer> left = new HashMap<>();
        Map<Integer, Integer> source = new LinkedHashMap<>();
        for (Map.Entry<Integer, ItemClass> cell : cells.entrySet()) {
            Integer chosen = null;
            for (int slot = Inventory.MAIN_FIRST; slot < Inventory.HOTBAR_FIRST + 9; slot++) {
                if (ItemClassRegistry.classOf(inventory.itemAt(slot)).equals(Optional.of(cell.getValue()))
                        && left.computeIfAbsent(slot, inventory::countAt) >= each
                        && (chosen == null || source.containsValue(slot))) {
                    chosen = slot;
                }
            }
            if (chosen == null) {
                return null;
            }
            source.put(cell.getKey(), chosen);
            left.merge(chosen, -each, Integer::sum);
        }
        return source;
    }

    /** Smelting a batch in one furnace: loaded, each smelt taken out as it's done. */
    private Step smelt(Batch batch) {
        Recipe recipe = batch.recipe();
        int[] made = {0};
        return Step.untilEach(recipe.name() + " x" + batch.yield(), () -> made[0] >= batch.yield(), () -> {
            if (furnace[FURNACE_OUT].isPresent()) {
                return takeOut(recipe.makes(), taken -> made[0] += taken);
            }
            if (furnace[FURNACE_IN].isEmpty()) {
                // What's loaded counts as smelting, for the soldier to come back for if it's called away.
                int loaded = load(recipe, batch.yield() - made[0]);
                smelting.computeIfAbsent(furnaceAt, a -> new EnumMap<>(ItemClass.class)).merge(recipe.makes(), loaded, Integer::sum);
                return new Expect("the furnace loaded", () -> furnace[FURNACE_IN].isPresent(), ANSWER_TICKS);
            }
            // Something to smelt and nothing to burn: a squadmate's batch, left when it gave up with its
            // fuel spent. Burned for it, the furnace comes free - its smelts are taken out as they're done,
            // whoever's they were. Live, each soldier in turn waited on a cold furnace, gave up, and left
            // its own batch for the next.
            // With no planks to spare from its own smelts, the batch comes out instead: carried, not lost.
            if (furnace[FURNACE_FUEL].isEmpty() && !fuel(furnace[FURNACE_IN].get().count(), Recipe.fuelFor(batch.yield() - made[0]))) {
                session.quickMove(windowId, 0, FURNACE_IN);
                return new Expect("the furnace emptied", () -> furnace[FURNACE_IN].isEmpty(), ANSWER_TICKS);
            }
            return smeltDone();
        }, SMELT_TICKS);
    }

    /**
     * Planks into the empty fuel slot, enough to burn {@code smelts}, keeping {@code keep} for its
     * own: whether it had them to spare.
     */
    private boolean fuel(int smelts, int keep) {
        int coal = biggest(ItemClass.COAL, -1);
        if (coal >= 0 && inventory.countAt(coal) >= Recipe.coalFor(smelts)) {
            int window = windowId;
            session.click(window, 0, coal - Inventory.MAIN_FIRST + windowSlots, false);
            for (int i = 0; i < Recipe.coalFor(smelts); i++) {
                session.click(window, 0, FURNACE_FUEL, true);
            }
            session.click(window, 0, coal - Inventory.MAIN_FIRST + windowSlots, false);
            return true;
        }
        int planks = biggest(ItemClass.PLANKS, -1);
        int fuel = Recipe.fuelFor(smelts);
        if (planks < 0 || inventory.count(ItemClass.PLANKS) - fuel < keep || inventory.countAt(planks) < fuel) {
            return false;
        }
        int window = windowId;
        session.click(window, 0, planks - Inventory.MAIN_FIRST + windowSlots, false);
        for (int i = 0; i < fuel; i++) {
            session.click(window, 0, FURNACE_FUEL, true);
        }
        session.click(window, 0, planks - Inventory.MAIN_FIRST + windowSlots, false);
        return true;
    }

    /** Collecting what was left smelting in the furnace at {@code at}: each smelt taken out as it's done. */
    private Step collect(BlockPos at) {
        return Step.untilEach("collect from the furnace at " + at, () -> !smelting.containsKey(at), () -> {
            Map<ItemClass, Integer> items = smelting.get(at);
            if (furnace[FURNACE_OUT].isPresent()) {
                return takeOut(items.keySet().iterator().next(), taken -> { });
            }
            if (furnace[FURNACE_IN].isEmpty()) {
                smelting.remove(at);
                throw new IllegalStateException("the furnace at " + at + " holds none of the " + describeItems(items) + " left smelting in it");
            }
            return smeltDone();
        }, SMELT_TICKS);
    }

    /**
     * The furnace's result into the inventory; what came out is no longer smelting. The result slot
     * emptied is the step done, whatever was in it: live, a squadmate's copper was there, came out
     * into the soldier's inventory, and waiting for charcoal it gave up.
     */
    private Expect takeOut(ItemClass makes, IntConsumer onTaken) {
        int before = inventory.count(makes);
        BlockPos at = furnaceAt;
        session.quickMove(windowId, 0, FURNACE_OUT);
        return new Expect(makes + " out of the furnace", () -> {
            int now = inventory.count(makes);
            if (now <= before) {
                return furnace[FURNACE_OUT].isEmpty();
            }
            int taken = now - before;
            onTaken.accept(taken);
            Map<ItemClass, Integer> items = smelting.get(at);
            if (items != null) {
                items.computeIfPresent(makes, (c, n) -> n > taken ? n - taken : null);
                if (items.isEmpty()) {
                    smelting.remove(at);
                }
            }
            return true;
        }, ANSWER_TICKS);
    }

    /** The next smelt done: something in the result slot, or less left to smelt. */
    private Expect smeltDone() {
        int left = furnace[FURNACE_IN].get().count();
        return new Expect("a smelt done", () -> furnace[FURNACE_OUT].isPresent() || furnace[FURNACE_IN].map(i -> i.count() < left).orElse(true),
                SMELT_TICKS);
    }

    /**
     * Up to {@code smelts} of the recipe's ingredient into the furnace, and fuel enough to burn for
     * them: how many went in. Fuel first: of the kind already burning, topped up - or what's there
     * taken out - from one stack of planks or logs, which burn as long; and with no stack that covers
     * them all, as many smelts as the biggest one does, the rest in the next load. Live, a soldier
     * with two kinds of planks, two of each, and ten logs gave up its smelts for want of three planks
     * of a kind; another, seven planks of two kinds, gave up eight.
     */
    private int load(Recipe recipe, int smelts) {
        ItemClass ingredient = recipe.key().values().iterator().next();
        int from = biggest(ingredient, -1);
        int count = Math.min(Math.min(smelts, MAX_STACK), inventory.countAt(from));
        int window = windowId;
        Optional<ItemSlot> burning = furnace[FURNACE_FUEL];
        // What's in the fuel slot already, in smelts: coal burns eight, a plank or log one and a half.
        double covered = burning.map(b -> b.count() * rateOf(b.itemId())).orElse(0.0);
        int fuelFrom = -1;
        if (count > covered) {
            int kind = burning.map(ItemSlot::itemId).orElse(-1);
            fuelFrom = fuelSlot(kind, count - covered);
            if (fuelFrom < 0) {
                fuelFrom = biggestFuel(kind);
            }
            if (fuelFrom < 0 && burning.isPresent()) {
                session.quickMove(window, 0, FURNACE_FUEL);
                covered = 0;
                fuelFrom = fuelSlot(-1, count);
                if (fuelFrom < 0) {
                    fuelFrom = biggestFuel(-1);
                }
            }
            if (fuelFrom < 0) {
                throw new IllegalStateException("no coal, planks or logs to burn for " + count + " smelts - " + inventory.summary());
            }
            count = Math.min(count, (int) Math.floor(covered + inventory.countAt(fuelFrom) * rateOf(inventory.itemAt(fuelFrom))));
        }
        session.click(window, 0, from - Inventory.MAIN_FIRST + windowSlots, false);
        for (int i = 0; i < count; i++) {
            session.click(window, 0, FURNACE_IN, true);
        }
        session.click(window, 0, from - Inventory.MAIN_FIRST + windowSlots, false);
        int fuel = fuelFrom < 0 ? 0 : (int) Math.ceil(Math.max(0, count - covered) / rateOf(inventory.itemAt(fuelFrom)));
        if (fuel > 0) {
            session.click(window, 0, fuelFrom - Inventory.MAIN_FIRST + windowSlots, false);
            for (int i = 0; i < fuel; i++) {
                session.click(window, 0, FURNACE_FUEL, true);
            }
            session.click(window, 0, fuelFrom - Inventory.MAIN_FIRST + windowSlots, false);
        }
        return count;
    }

    /** Smelts one of item {@code itemId} burns. */
    private static double rateOf(int itemId) {
        return ItemClassRegistry.classOf(itemId).map(Recipe::smeltsPer).orElse(Recipe.SMELTS_PER_PLANK);
    }

    /** The fuels, in the order they're burned: coal, as the plan counts it first, then planks, then logs. */
    private static final List<ItemClass> FUELS = List.of(ItemClass.COAL, ItemClass.PLANKS, ItemClass.LOG);

    /** The biggest stack of coal, or failing that of planks, or of logs - of item {@code itemId}, unless -1 - or -1. */
    private int biggestFuel(int itemId) {
        for (ItemClass fuel : FUELS) {
            int slot = biggest(fuel, itemId);
            if (slot >= 0) {
                return slot;
            }
        }
        return -1;
    }

    /**
     * The slot of coal, planks or logs - in that order, of item {@code itemId} unless -1 - that burns
     * {@code smelts} or more: planks before logs, as the plan counted them, so logs it meant for
     * planks aren't burned. Or -1.
     */
    private int fuelSlot(int itemId, double smelts) {
        for (ItemClass fuel : FUELS) {
            int slot = biggest(fuel, itemId);
            if (slot >= 0 && inventory.countAt(slot) * Recipe.smeltsPer(fuel) >= smelts) {
                return slot;
            }
        }
        return -1;
    }

    /** The inventory slot with the most of {@code itemClass} - of item {@code itemId}, unless -1 - or -1. */
    private int biggest(ItemClass itemClass, int itemId) {
        int best = -1;
        for (int slot = Inventory.MAIN_FIRST; slot < Inventory.HOTBAR_FIRST + 9; slot++) {
            if (ItemClassRegistry.classOf(inventory.itemAt(slot)).equals(Optional.of(itemClass))
                    && (itemId < 0 || inventory.itemAt(slot) == itemId)
                    && (best < 0 || inventory.countAt(slot) > inventory.countAt(best))) {
                best = slot;
            }
        }
        return best;
    }

    private void claim(BlockPos furnaceAt) {
        furnaces.put(furnaceAt, name);
    }

    /** The table or furnace {@code which}, or the nearest in reach, opened: confirmed by its window and contents. */
    private Step open(Workstation station, int menu, Optional<BlockPos> which) {
        String label = label(station);
        return new Step("open the " + label, () -> {
            close();
            BlockPos at = which.or(() -> usable(world, soldier, station))
                    .orElseThrow(() -> new IllegalStateException("no " + label + " within reach of " + soldier));
            furnaceAt = station == Workstation.FURNACE ? at : null;
            if (furnaceAt != null) {
                claim(furnaceAt);
            }
            openedMenu = -1;
            contentsSeen = false;
            opening = true;
            session.useBlock(at.x(), at.y(), at.z());
        }, new Expect("the " + label + "'s window", () -> {
            if (openedMenu >= 0 && openedMenu != menu) {
                throw new IllegalStateException("menu type " + openedMenu + " opened, not " + menu);
            }
            return openedMenu == menu && contentsSeen;
        }), ANSWER_TICKS);
    }

    /** Whether the update was this crafter's window's - an open while it crafts, its window's contents or close - and, if so, applies it. */
    public synchronized boolean onContainer(ContainerUpdate update) {
        switch (update) {
            case ContainerUpdate.Opened(int id, int menuType) -> {
                if (script == null || !opening) {
                    return false; // not one it asked for: a step put against a chest's face, say
                }
                opening = false;
                windowId = id;
                openedMenu = menuType;
                windowSlots = menuType == FURNACE_MENU ? FURNACE_SLOTS : TABLE_SLOTS;
                contentsSeen = false;
                Arrays.fill(furnace, Optional.empty());
                return true;
            }
            // While a table or furnace is open, the inventory's changes arrive only through its window.
            case ContainerUpdate.Contents(int id, int stateId, var slots, boolean complete) -> {
                if (id != windowId) {
                    return false;
                }
                for (int slot = 0; slot < slots.size(); slot++) {
                    apply(slot, slots.get(slot));
                }
                contentsSeen = true;
                return true;
            }
            case ContainerUpdate.Slot(int id, int stateId, int slot, var item) -> {
                if (id != windowId) {
                    return false;
                }
                apply(slot, item);
                return true;
            }
            case ContainerUpdate.Closed(int id) -> {
                if (id != windowId || script == null) {
                    return false;
                }
                windowId = -1;
                openedMenu = -1;
                script.cancel("the server closed the window");
                return true;
            }
        }
    }

    private void apply(int slot, Optional<ItemSlot> item) {
        if (windowSlots == FURNACE_SLOTS && slot < FURNACE_SLOTS) {
            furnace[slot] = item;
        } else if (slot >= windowSlots) {
            inventory.setWindowSlot(slot, windowSlots, item.map(i -> new int[]{i.itemId(), i.count()}).orElse(null));
        }
    }

    /** Whether the centre of {@code cell} is within reach of the soldier's eyes. */
    private static boolean withinReach(Position soldier, BlockPos cell) {
        double ex = cell.x() + 0.5 - soldier.x();
        double ey = cell.y() + 0.5 - (soldier.y() + EYE_HEIGHT);
        double ez = cell.z() + 0.5 - soldier.z();
        return ex * ex + ey * ey + ez * ez <= REACH * REACH;
    }

    /** The nearest {@code station} block whose centre is within reach of the soldier's eyes. */
    public static Optional<BlockPos> inReach(WorldView world, Position soldier, Workstation station) {
        return inReach(world, soldier, station, Set.of());
    }

    /** {@link #inReach}, passing over the blocks in {@code excluded}. */
    private static Optional<BlockPos> inReach(WorldView world, Position soldier, Workstation station, Set<BlockPos> excluded) {
        BlockPos feet = BlockPos.containing(soldier.x(), soldier.y(), soldier.z());
        int r = (int) Math.ceil(REACH);
        BlockPos best = null;
        double bestDistance = REACH * REACH;
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    BlockPos cell = feet.offset(dx, dy, dz);
                    double ex = cell.x() + 0.5 - soldier.x();
                    double ey = cell.y() + 0.5 - (soldier.y() + EYE_HEIGHT);
                    double ez = cell.z() + 0.5 - soldier.z();
                    double distance = ex * ex + ey * ey + ez * ez;
                    if (distance <= bestDistance && !excluded.contains(cell)
                            && world.workstation(cell.x(), cell.y(), cell.z()).equals(Optional.of(station))) {
                        best = cell;
                        bestDistance = distance;
                    }
                }
            }
        }
        return Optional.ofNullable(best);
    }

    private void close() {
        if (windowId >= 0) {
            session.closeContainer(windowId);
            windowId = -1;
            openedMenu = -1;
        }
    }

    private void end(int cooldownTicks) {
        opening = false;
        close();
        session.closeContainer(0); // anything left in the 2x2 grid or on the cursor goes back
        script = null;
        plan = null;
        // A furnace this run left nothing in is free for the next soldier.
        if (furnaceAt != null && !smelting.containsKey(furnaceAt)) {
            furnaces.remove(furnaceAt, name);
        }
        smelting.keySet().forEach(this::claim);
        cooldown = cooldownTicks;
    }

    private static String label(Workstation station) {
        return station == Workstation.CRAFTING_TABLE ? "crafting table" : "furnace";
    }

    /** Whether everything {@code asked} - something, at least - is in {@code making}, as many or more. */
    static boolean within(Map<Recipe, Integer> asked, Map<Recipe, Integer> making) {
        return !asked.isEmpty() && asked.entrySet().stream().allMatch(e -> making.getOrDefault(e.getKey(), 0) >= e.getValue());
    }

    static String describe(Map<Recipe, Integer> wanted) {
        return wanted.entrySet().stream().map(e -> e.getValue() + " " + e.getKey().name()).collect(Collectors.joining(", "));
    }

    private static String describeItems(Map<ItemClass, Integer> items) {
        return items.entrySet().stream().map(e -> e.getValue() + " " + e.getKey()).collect(Collectors.joining(", "));
    }

    static String describe(CraftPlan plan) {
        return plan.sessions().stream().map(s -> s.station() + "[" + s.batches().stream()
                .map(b -> b.recipe().name() + " x" + b.yield()).collect(Collectors.joining(", ")) + "]").collect(Collectors.joining(" -> "));
    }
}
