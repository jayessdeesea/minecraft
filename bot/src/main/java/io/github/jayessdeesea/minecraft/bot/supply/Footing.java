package io.github.jayessdeesea.minecraft.bot.supply;

import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.protocol.BlockFace;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;

import java.util.Optional;
import java.util.OptionalInt;

/**
 * Placing the block a soldier climbs on (a pillar step, {@code DeterministicSoldier}): cobblestone
 * into a spare hotbar slot, in hand, placed on the top face of the block below the cell. The
 * server takes the swap, the selection and the placement in the order they're sent, so all three
 * go in one tick. Once the soldier stops climbing, the slot it held before - its weapon - is
 * selected again. Driven by the soldier's tick.
 */
public final class Footing {

    /** Ticks without a placement before the weapon goes back in hand. */
    static final int REARM_TICKS = 20;

    private final PlaySession session;
    private final Inventory inventory;
    private int previousHotbar = -1;
    /** What it last put in hand to place: put back only while that's still in hand. */
    private ItemClass inHand;
    private int idleTicks;

    public Footing(PlaySession session, Inventory inventory) {
        this.session = session;
        this.inventory = inventory;
    }

    /** Places a block in {@code cell}, against the one under it. False when there's no cobblestone to place. */
    public synchronized boolean place(BlockPos cell) {
        return place(cell, ItemClass.COBBLESTONE);
    }

    /**
     * Places an item of {@code item} - cobblestone to climb on, a torch to light a patrol base - in
     * {@code cell}, on top of the block under it. False when there's none to place.
     */
    public synchronized boolean place(BlockPos cell, ItemClass item) {
        return place(cell, item, BlockFace.DOWN);
    }

    /**
     * A block for a pillar or built step in {@code cell}, against {@code support}: dirt, or
     * cobblestone once that's gone. Empty with neither.
     */
    public synchronized Optional<ItemClass> placeStep(BlockPos cell, BlockFace support) {
        return placeStep(cell, support, false);
    }

    /**
     * As {@link #placeStep(BlockPos, BlockFace)}, cobblestone first where the cell is {@code built}
     * - a wall line's, a slab's - so a step that lands there is the structure's own.
     */
    public synchronized Optional<ItemClass> placeStep(BlockPos cell, BlockFace support, boolean built) {
        // Dirt first: a step or a pillar is scaffolding, left behind or dug away, and cobblestone is
        // what a floor and a wall are made of (operator, 2026-11-12) - so on a wall line or in a slab,
        // cobblestone: a dirt step there is dirt in the wall, to be dug out and put back in stone. Logs
        // last: a soldier only plans steps on them out of the water, with nothing else to build with.
        ItemClass first = built ? ItemClass.COBBLESTONE : ItemClass.DIRT;
        ItemClass second = built ? ItemClass.DIRT : ItemClass.COBBLESTONE;
        ItemClass block = inventory.slotOf(first) >= 0 ? first : inventory.slotOf(second) >= 0 ? second : ItemClass.LOG;
        // Clearing the cell first: a flower in it - not solid, and no block replaces it - refuses the
        // step. Live, three builders stood minutes in the dig, each step into a cell of wildflowers
        // refused every 10 s, and the level waited on them.
        return placeClearing(cell, block, support) ? Optional.of(block) : Optional.empty();
    }

    /** As {@link #place(BlockPos, ItemClass)}, against the block on {@code support}'s side of {@code cell}. */
    public synchronized boolean place(BlockPos cell, ItemClass item, BlockFace support) {
        return placed(cell, item, support).isPresent();
    }

    /**
     * As {@link #place(BlockPos, ItemClass, BlockFace)}: the placement's sequence, for its answer, or empty with none to
     * place - or none it may: a block that needs a swap into the hotbar while another window is open isn't placed.
     */
    public synchronized OptionalInt placed(BlockPos cell, ItemClass item, BlockFace support) {
        if (swapBlocked(item)) {
            return OptionalInt.empty();
        }
        idleTicks = 0;
        inHand = item;
        int held = Inventory.HOTBAR_FIRST + inventory.heldHotbarSlot();
        if (!ItemClassRegistry.classOf(inventory.itemAt(held)).equals(Optional.of(item))) {
            int slot = inventory.slotOf(item);
            if (slot < 0) {
                return OptionalInt.empty();
            }
            int hotbar = spareHotbarSlot();
            if (previousHotbar < 0) {
                previousHotbar = inventory.heldHotbarSlot();
            }
            if (slot != Inventory.HOTBAR_FIRST + hotbar) {
                session.swapWithHotbar(0, 0, slot, hotbar);
            }
            session.selectHotbarSlot(hotbar);
            inventory.selectHotbar(hotbar);
        }
        return OptionalInt.of(session.useBlockFace(cell.x() + support.dx, cell.y() + support.dy, cell.z() + support.dz, support.opposite()));
    }

    /**
     * As {@link #place(BlockPos, ItemClass)}, first breaking whatever stands in {@code cell} that
     * isn't solid and a block can't replace - a torch, a flower, a sapling. They break at a touch,
     * and an empty cell ignores the dig; the server takes both in the order sent.
     */
    public synchronized boolean placeClearing(BlockPos cell, ItemClass item, BlockFace support) {
        return placedClearing(cell, item, support).isPresent();
    }

    /**
     * As {@link #placeClearing}: the placement's sequence, which covers the dig before it - the server takes both in the
     * order sent - or empty with none to place, or none it may (a swap with another window open: not even the dig goes).
     */
    public synchronized OptionalInt placedClearing(BlockPos cell, ItemClass item, BlockFace support) {
        if (inventory.slotOf(item) < 0 || swapBlocked(item)) {
            return OptionalInt.empty();
        }
        session.startDigging(cell.x(), cell.y(), cell.z());
        session.finishDigging(cell.x(), cell.y(), cell.z());
        return placed(cell, item, support);
    }

    /**
     * Whether placing {@code item} needs a swap into the hotbar the inventory's window won't take now - a window is open,
     * and the server would drop it unanswered.
     */
    private boolean swapBlocked(ItemClass item) {
        if (session.inventoryClickable() || ItemClassRegistry.classOf(inventory.itemAt(Inventory.HOTBAR_FIRST + inventory.heldHotbarSlot())).equals(Optional.of(item))) {
            return false;
        }
        int slot = inventory.slotOf(item);
        return slot >= 0 && slot != Inventory.HOTBAR_FIRST + spareHotbarSlot();
    }

    /**
     * Puts what's in inventory slot {@code slot} in hand - the tool for a dig - through the spare hotbar slot as a block to
     * place is ({@link #place}); the weapon goes back after ({@link #tick}).
     */
    public synchronized void hold(int slot) {
        idleTicks = 0;
        inHand = ItemClassRegistry.classOf(inventory.itemAt(slot)).orElse(null);
        if (slot == Inventory.HOTBAR_FIRST + inventory.heldHotbarSlot()) {
            return;
        }
        boolean inHotbar = slot >= Inventory.HOTBAR_FIRST && slot < Inventory.HOTBAR_FIRST + 9;
        int hotbar = inHotbar ? slot - Inventory.HOTBAR_FIRST : spareHotbarSlot();
        if (previousHotbar < 0) {
            previousHotbar = inventory.heldHotbarSlot();
        }
        if (!inHotbar) {
            session.swapWithHotbar(0, 0, slot, hotbar);
        }
        session.selectHotbarSlot(hotbar);
        inventory.selectHotbar(hotbar);
    }

    /** Starts digging the block at {@code cell}, its sequence returned: the server times the dig, so finish it only after its break time. */
    public synchronized int startDigging(BlockPos cell) {
        return session.startDigging(cell.x(), cell.y(), cell.z());
    }

    /** Finishes the dig at {@code cell} started by {@link #startDigging}: its sequence. */
    public synchronized int finishDigging(BlockPos cell) {
        return session.finishDigging(cell.x(), cell.y(), cell.z());
    }

    /** The connection its acts go out on, for their answers (bot.script.BlockAnswer). */
    public PlaySession session() {
        return session;
    }

    /** Watches {@code cell} as an act on it is sent ({@link PlaySession#watch}): its answer reads what this connection was sent. */
    public void watch(BlockPos cell) {
        session.watch(cell.x(), cell.y(), cell.z());
    }

    /**
     * Each tick: the weapon back in hand once the climbing has stopped - unless another routine has put something else
     * in hand since: in the squad simulation a paver's rearm took the seeds from its farming's hand, and the dirt from its fill's.
     */
    public synchronized void tick() {
        if (previousHotbar >= 0 && ++idleTicks >= REARM_TICKS) {
            if (ItemClassRegistry.classOf(inventory.itemAt(Inventory.HOTBAR_FIRST + inventory.heldHotbarSlot())).equals(Optional.ofNullable(inHand))) {
                session.selectHotbarSlot(previousHotbar);
                inventory.selectHotbar(previousHotbar);
            }
            previousHotbar = -1;
        }
    }

    private int spareHotbarSlot() {
        return inventory.spareHotbarSlot(); // Inventory.spareHotbarSlot: one rule for every routine
    }
}
