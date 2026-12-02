package io.github.jayessdeesea.minecraft.bot.supply;

import io.github.jayessdeesea.minecraft.bot.script.Timings;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * One soldier on an {@code Order.Fill} ({@code bot.engineer.Clearing.toFill}): cobblestone or
 * dirt into each open cell of its box, lowest first, nearest first among the lowest -
 * a {@link Builder} that stands where it reaches each and skips one it can't reach.
 * Out of blocks, it stops: a mason's dirt dig is the soldier's to make.
 */
public final class Filler {

    private static final Logger LOG = LogManager.getLogger(Filler.class);

    /** What a hollow is filled with: never planks or logs, which are tools and torches. */
    static final List<ItemClass> MATERIALS = List.of(ItemClass.COBBLESTONE, ItemClass.DIRT);
    /** What a floor endermen can't take apart is filled with: the keep's slab. */
    public static final List<ItemClass> STONE = List.of(ItemClass.COBBLESTONE);
    /** What ground to grow on is filled with: a soil site's top. */
    public static final List<ItemClass> SOIL = List.of(ItemClass.DIRT);

    private final String name;
    private final Inventory inventory;
    private final Builder builder;
    private final List<ItemClass> materials;
    private boolean active;
    private String failure;
    /** Ticks to wait after a fill that couldn't go on, before trying again. */
    static final int COOLDOWN_TICKS = 200;
    /** How many blocks' walk a layer higher is worth, choosing the next cell to fill. */
    static final double LAYER_WEIGHT = 3;
    private int cooldown;

    /** A filler whose builds record their timed acts into {@code timings}, its routine's. */
    public Filler(String name, PlaySession session, Inventory inventory, Timings.Kept timings) {
        this(name, session, inventory, MATERIALS, timings);
    }

    /** A filler that fills with {@code materials} only, in that order. */
    public Filler(String name, PlaySession session, Inventory inventory, List<ItemClass> materials, Timings.Kept timings) {
        this.name = name;
        this.inventory = inventory;
        this.materials = List.copyOf(materials);
        this.builder = new Builder(name, session, inventory, this.materials, timings);
    }

    public synchronized boolean active() {
        return active;
    }

    public synchronized Optional<Position> standAt() {
        return active ? builder.standAt() : Optional.empty();
    }

    public synchronized Optional<Position> lookAt() {
        return active ? builder.lookAt() : Optional.empty();
    }

    /** Why the last fill stopped, if it couldn't go on. */
    public synchronized Optional<String> failure() {
        return Optional.ofNullable(failure);
    }

    /** Each tick: fills {@code hollows} while {@code free} and carrying blocks; anything else stops it. */
    public synchronized void tick(Position soldier, WorldView world, List<BlockPos> hollows, boolean free) {
        if (cooldown > 0) {
            cooldown--;
        }
        if (!free || cooldown > 0 || hollows.isEmpty() || materials.stream().noneMatch(m -> inventory.count(m) > 0)) {
            stop();
            return;
        }
        // The lowest first, nearest first among them; one out of reach - over water nobody can stand
        // in, deep below the rim - is the builder's to skip for the next. A block put in high can
        // seal a pocket of air or water under it: underground and harmless, and a flooded shaft is
        // capped that way from its rim, as live one had to be with soldiers afloat in it.
        // Nearness weighed against height - a layer up costs as much as a few blocks' walk - so each
        // soldier fills its own patch upward instead of crossing the camp for every lowest cell. One
        // out of reach is the builder's to skip for the next.
        int lowest = hollows.stream().mapToInt(BlockPos::y).min().orElse(0);
        // Never over its own head: a cell above its feet in its own column or one beside it walls it
        // into a shaft. It fills round itself at its own level, then stands on what it laid. In the
        // squad simulation a soldier filling a pit from inside buried itself, and its way out dug the
        // pit open again.
        BlockPos feet = BlockPos.containing(soldier.x(), soldier.y(), soldier.z());
        List<BlockPos> plan = hollows.stream()
                .filter(c -> c.y() <= feet.y() || Math.max(Math.abs(c.x() - feet.x()), Math.abs(c.z() - feet.z())) > 1)
                .sorted(Comparator.comparingDouble(c -> Math.hypot(c.x() + 0.5 - soldier.x(), c.z() + 0.5 - soldier.z())
                        + LAYER_WEIGHT * (c.y() - lowest)))
                .toList();
        active = true;
        switch (builder.tick(soldier, world, plan)) {
            case Builder.Progress.Working _, Builder.Progress.Done _ -> failure = null;
            case Builder.Progress.Failed(String why) -> {
                if (!why.equals(failure)) {
                    LOG.info("{} stops filling for now - {}", name, why);
                }
                failure = why;
                builder.retrySkipped();
                cooldown = COOLDOWN_TICKS;
                stop();
            }
        }
    }

    public synchronized void stop() {
        if (active) {
            builder.stop();
        }
        active = false;
    }
}
