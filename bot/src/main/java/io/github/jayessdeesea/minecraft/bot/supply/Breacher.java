package io.github.jayessdeesea.minecraft.bot.supply;

import io.github.jayessdeesea.minecraft.bot.script.BlockAnswer;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.script.Script;
import io.github.jayessdeesea.minecraft.bot.script.Timings;
import io.github.jayessdeesea.minecraft.bot.script.Script.Expect;
import io.github.jayessdeesea.minecraft.bot.script.Script.Step;
import io.github.jayessdeesea.minecraft.bot.world.Hardness;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * One soldier breaching an obstacle: breaking the blocks in its way, from where it stands. A doorway
 * out of the squad's patrol base (docs/military-doctrine.md §14), whose blocks are
 * {@code command.PatrolBase}'s, or a step cut into a slope, whose blocks are
 * {@code nav.Pathfinder#stepCut}'s; this only breaks them. With a pickaxe a cobblestone wall block
 * takes 1.5 seconds; bare-handed, 10. Soil takes about one second by hand. Each is the server's break
 * time with a margin, since the server times every dig.
 *
 * <p>An expect script (docs/architecture.md § Behavior modeling): the pickaxe is in hand when the server's
 * resent inventory says so; a dig's start when the server acknowledges it; and a block is broken when the server's
 * answer to the finish says so, its break time the finish's precondition. A block the server won't break - its finish
 * acknowledged with the block still there - fails the run loudly the tick that answer comes; it's tried again after a
 * pause. Driven by the soldier's tick.
 */
public final class Breacher {

    private static final Logger LOG = LogManager.getLogger(Breacher.class);

    /** Cobblestone, hardness 2: a wooden pickaxe (speed 2) breaks it in 30 ticks. */
    static final int PICKAXE_TICKS = 40;
    /** By hand, the wrong tool: speed 1 over hardness 2, at a hundredth a tick - 200 ticks. */
    static final int HAND_TICKS = 220;
    /** Soil, hardness 0.65 at most, needs no tool: speed 1 over 0.65, at a thirtieth a tick - 20 ticks. */
    static final int SOIL_TICKS = 25;
    /** For the server to answer: the inventory resent, a block update. */
    static final int ANSWER_TICKS = 40;
    /** Before trying again after a block the server wouldn't break. */
    static final int COOLDOWN_TICKS = 100;

    private final String name;
    private final PlaySession session;
    private final Inventory inventory;
    /** Its routine's timed acts, where its scripts record them. */
    private final Timings.Kept timings;

    private Script script;
    private List<BlockPos> scripted;
    private WorldView world;
    private int cooldown;
    private int previousHotbar = -1;
    private int ticks;
    private int digStarted;
    private int digTicks;

    /** A breacher whose scripts record their timed acts into {@code timings}, its routine's. */
    public Breacher(String name, PlaySession session, Inventory inventory, Timings.Kept timings) {
        this.name = name;
        this.session = session;
        this.inventory = inventory;
        this.timings = timings;
    }

    /** Each tick, breaking the first of {@code cells} still solid; true once none is. */
    /** Whether a block is being broken now: between blocks the hands are free. */
    public synchronized boolean active() {
        return script != null;
    }

    /** The block its last run failed to break - the server never said it broke - if one has, taken so it's said once. */
    public synchronized Optional<BlockPos> takeFailure() {
        BlockPos taken = failedAt;
        failedAt = null;
        return Optional.ofNullable(taken);
    }

    private BlockPos failedAt;

    public synchronized boolean tick(WorldView world, List<BlockPos> cells) {
        this.world = world;
        ticks++;
        if (cooldown > 0) {
            cooldown--;
        }
        if (cells.stream().noneMatch(this::solid)) {
            if (script != null && script.waiting()) {
                script.tick(); // the answer that opened the last of them is recorded, as any answer in is; nothing new is sent
            }
            stop();
            return true;
        }
        if (script != null && !cells.equals(scripted)) {
            stop();
        }
        if (script == null) {
            if (cooldown > 0) {
                return false;
            }
            needed = cells.stream().mapToInt(c -> world.hardness(c.x(), c.y(), c.z()).map(Hardness::pickaxeTier).orElse(0)).max().orElse(0);
            script = open(cells);
            scripted = List.copyOf(cells);
        }
        switch (script.tick()) {
            case Script.Status.Running _, Script.Status.Interrupted _ -> {
            }
            case Script.Status.Done _ -> stop(); // a block put back meanwhile gets a fresh run
            case Script.Status.Failed failed -> {
                LOG.warn("{} couldn't break through: {}: {}", name, failed.step(), failed.reason());
                failedAt = scripted.stream().filter(this::solid).findFirst().orElse(null);
                stop();
                cooldown = COOLDOWN_TICKS;
            }
        }
        return false;
    }

    private Script open(List<BlockPos> cells) {
        List<Step> steps = new ArrayList<>();
        // The pickaxe for the job, not the first found (Digger.Target.pickaxeFor): an ore wants its tier of pickaxe or drops
        // nothing, and the pack is searched before the hotbar - a spare wooden one in the pack dug iron ore for no iron.
        steps.add(new Step("pickaxe in hand", () -> pickaxe() < 0 || pickaxeInHand(), () -> {
            int pickaxe = pickaxe();
            previousHotbar = inventory.heldHotbarSlot();
            int hotbar = pickaxe >= Inventory.HOTBAR_FIRST ? pickaxe - Inventory.HOTBAR_FIRST : spareHotbarSlot();
            if (pickaxe < Inventory.HOTBAR_FIRST) {
                session.swapWithHotbar(0, 0, pickaxe, hotbar); // stale state: the server resends the inventory
            }
            session.selectHotbarSlot(hotbar);
            inventory.selectHotbar(hotbar);
        }, new Expect("the pickaxe in hand", this::pickaxeInHand), ANSWER_TICKS));
        for (BlockPos cell : cells) {
            // The server times the dig itself: finishing early is refused, so wait out its break time -
            // the block's own, from its hardness, where the world knows it. The deadline allows for a
            // dig by hand, whatever ends up in it.
            Optional<Hardness> hardness = world.hardness(cell.x(), cell.y(), cell.z());
            int deadline = hardness.map(h -> h.ticks(Hardness.HAND) + MARGIN_TICKS)
                    .orElse(HAND_TICKS);
            int[] sent = new int[2]; // the start's sequence and the finish's
            steps.add(new Step("dig " + cell, () -> !solid(cell), () -> {
                int held = pickaxeInHand() ? heldPickaxe() : Hardness.HAND;
                digTicks = hardness.map(h -> h.ticks(held) + MARGIN_TICKS)
                        .orElse(world.isSoil(cell.x(), cell.y(), cell.z()) ? SOIL_TICKS : pickaxeInHand() ? PICKAXE_TICKS : HAND_TICKS);
                digStarted = ticks;
                sent[0] = session.startDigging(cell.x(), cell.y(), cell.z());
            }, BlockAnswer.begun("the dig at " + cell + " begun", ANSWER_TICKS, () -> sent[0], session::acknowledged), ANSWER_TICKS));
            // The break time is the finish's precondition, the tick after it the finish goes; its answer then has its own deadline.
            steps.add(new Step("break " + cell, () -> !solid(cell), () -> {
                session.watch(cell.x(), cell.y(), cell.z());
                sent[1] = session.finishDigging(cell.x(), cell.y(), cell.z());
            }, BlockAnswer.expect(cell + " broken", "dig", ANSWER_TICKS, () -> sent[1], session, cell, () -> world, w -> !solid(w, cell)),
                    Math.max(deadline, HAND_TICKS) + 1)
                    .whenReady(() -> ticks - digStarted > digTicks));
        }
        return new Script(name, steps, List.of(), timings);
    }

    /** Ticks past a block's break time before the dig is ended: the server's clock and ours drift. */
    static final int MARGIN_TICKS = 5;

    private int heldPickaxe() {
        return ItemClassRegistry.miningTier(inventory.itemAt(Inventory.HOTBAR_FIRST + inventory.heldHotbarSlot()))
                .orElse(Hardness.HAND);
    }

    /**
     * Solid, and to be broken: a workshop's table, furnace or chest in a cut - the landing's recesses -
     * is left standing; with stations not kept, none is, a chest's contents spilt (Staircase.Cut#toCut) - live
     * (field588), a chest in Bravo's stair head read to cut and was never broken, the breacher leaving it.
     */
    private boolean solid(BlockPos cell) {
        return solid(world, cell);
    }

    /** As {@link #solid(BlockPos)}, in {@code world}: the shared one, or as its own connection saw the cell. */
    private boolean solid(WorldView world, BlockPos cell) {
        return keepStations ? Staircase.uncut(world, cell) : world.isSolid(cell.x(), cell.y(), cell.z());
    }

    /** Whether a table or furnace in the cells it's given is left standing: yes but for a mine's stairs and tunnels. */
    private boolean keepStations = true;

    /** Whether the cells it's given next keep their tables and furnaces standing (Staircase.Cut#toCut). */
    public synchronized void keepStations(boolean keep) {
        this.keepStations = keep;
    }

    /** The tier of pickaxe the cells being opened want for their drops: 0 for plain rock. */
    private int needed;

    /** The pickaxe for the cells being opened - with none carried that does the job, the best there is: the caller says what's left. */
    private int pickaxe() {
        int forTheJob = Digger.Target.pickaxeFor(inventory, needed);
        return forTheJob >= 0 ? forTheJob : Digger.Target.bestTool(inventory);
    }

    /** Whether the pickaxe for the job is the one in hand - one of its tier. */
    private boolean pickaxeInHand() {
        int pickaxe = pickaxe();
        int held = inventory.itemAt(Inventory.HOTBAR_FIRST + inventory.heldHotbarSlot());
        return pickaxe >= 0 && ItemClassRegistry.miningTier(held).equals(ItemClassRegistry.miningTier(inventory.itemAt(pickaxe)));
    }

    /** Stops: whatever was in hand before goes back. */
    public synchronized void stop() {
        if (previousHotbar >= 0) {
            session.selectHotbarSlot(previousHotbar);
            inventory.selectHotbar(previousHotbar);
            previousHotbar = -1;
        }
        script = null;
        scripted = null;
    }

    private int spareHotbarSlot() {
        for (int hotbar = 8; hotbar >= 0; hotbar--) {
            Optional<ItemClass> held = ItemClassRegistry.classOf(inventory.itemAt(Inventory.HOTBAR_FIRST + hotbar));
            if (held.isEmpty() || held.get() != ItemClass.WEAPON) {
                return hotbar;
            }
        }
        throw new IllegalStateException("every hotbar slot holds a weapon");
    }
}
