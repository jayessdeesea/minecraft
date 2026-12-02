package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.protocol.PlayerPosition;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import static io.github.jayessdeesea.minecraft.app.SimItems.drop;
import static io.github.jayessdeesea.minecraft.app.SimItems.uses;

/**
 * One soldier's digging in the squad simulation: when each of its digs began, and what finishing one does - the
 * server's refusals (out of reach, too soon for what's in hand), the drop, a chest's spill, the water that flows in, and
 * the pickaxe's wear.
 */
final class SimDigs {

    /** How far from the eyes a block may be broken or clicked: the server's interaction range, with slack. */
    private static final double REACH = 6;

    private final SimServer world;
    private final SimClock clock;
    private final String name;
    private final Supplier<PlayerPosition> position;
    private final Supplier<Optional<Integer>> heldItem;
    private final IntConsumer give;
    private final int[][] slots;
    private final IntSupplier held;
    private final Map<int[], Integer> worn;
    private final IntConsumer sendSlot;
    /** When each dig of this player's began, by its cell: the server times a dig from its start. */
    private final Map<Long, Long> started = new HashMap<>();

    SimDigs(SimServer world, SimClock clock, String name, Supplier<PlayerPosition> position, Supplier<Optional<Integer>> heldItem,
            IntConsumer give, int[][] slots, IntSupplier held, Map<int[], Integer> worn, IntConsumer sendSlot) {
        this.world = world;
        this.clock = clock;
        this.name = name;
        this.position = position;
        this.heldItem = heldItem;
        this.give = give;
        this.slots = slots;
        this.held = held;
        this.worn = worn;
        this.sendSlot = sendSlot;
    }

    void start(int x, int y, int z) {
        started.put(SimServer.key(x, y, z), clock.millis());
    }

    /** Whether the cell's centre is within the server's reach of the eyes at {@code at}: it refuses past that. */
    static boolean reaches(PlayerPosition at, int x, int y, int z) {
        double dx = x + 0.5 - at.x(), dy = y + 0.5 - (at.y() + 1.62), dz = z + 0.5 - at.z();
        return dx * dx + dy * dy + dz * dz <= REACH * REACH;
    }

    /** Whether the dig at the cell finished too soon for what's in hand ({@link SimItems#dugTooFast}). */
    private boolean dugTooFast(int x, int y, int z, int state) {
        return SimItems.dugTooFast(state, heldItem.get().orElse(-1), started.remove(SimServer.key(x, y, z)), clock.millis());
    }

    void finish(int x, int y, int z) {
        if (!reaches(position.get(), x, y, z)) {
            world.log.add(name + " REFUSED: dig at " + x + "," + y + "," + z + " from " + position.get());
            return;
        }
        int state = world.block(x, y, z);
        if (state == SimServer.AIR || state == SimServer.WATER) {
            return;
        }
        if (dugTooFast(x, y, z, state)) {
            world.log.add(name + " REFUSED: dug " + state + " at " + x + "," + y + "," + z + " too fast for what's in hand");
            world.set(x, y, z, state); // the server sends the block back
            return;
        }
        if (state == SimServer.BEDROCK) {
            throw new AssertionError(name + " dug at bedrock at " + x + "," + y + "," + z);
        }
        drop(state, heldItem.get()).ifPresent(give::accept);
        if (state == SimServer.WHEAT_RIPE) {
            give.accept(SimServer.itemOf(ItemClass.SEEDS)); // ripe wheat drops its seed too
        }
        if (state == SimServer.CHEST) {
            // A broken chest spills what it held; the digger beside it picks it up.
            int[][] spilled = world.chests.remove(SimServer.key(x, y, z));
            int holding = 0;
            for (int[] stack : spilled == null ? new int[0][] : spilled) {
                holding += stack == null ? 0 : stack[1];
            }
            world.log.add(name + " broke a chest at " + x + "," + y + "," + z + " holding " + holding + " item(s)");
            if (spilled != null) {
                for (int[] stack : spilled) {
                    for (int i = 0; stack != null && i < stack[1]; i++) {
                        give.accept(stack[0]);
                    }
                }
            }
        }
        world.set(x, y, z, SimServer.AIR);
        world.log.add(name + " dug " + state + " at " + x + "," + y + "," + z);
        SimBuckets.flow(world, x, y, z);
        int slot = 36 + held.getAsInt();
        int[] tool = slots[slot];
        if (tool != null && uses(tool[0]) != Integer.MAX_VALUE && worn.merge(tool, 1, Integer::sum) >= uses(tool[0])) {
            worn.remove(tool);
            slots[slot] = null;
            sendSlot.accept(slot);
            world.log.add(name + "'s pickaxe broke");
        }
    }
}
