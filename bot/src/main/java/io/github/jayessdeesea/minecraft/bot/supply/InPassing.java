package io.github.jayessdeesea.minecraft.bot.supply;

import static io.github.jayessdeesea.minecraft.bot.BodyMeasures.EYE_HEIGHT;

import io.github.jayessdeesea.minecraft.bot.farm.FarmPlan;
import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.world.Inventory;
import io.github.jayessdeesea.minecraft.bot.world.ItemClassRegistry.ItemClass;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.protocol.BlockFace;
import io.github.jayessdeesea.minecraft.protocol.PlaySession;

import java.util.function.BooleanSupplier;

/**
 * What one {@link Farmer} does to its plot as it passes, whatever its job, and the counts of it: the ripe wheat within
 * reach broken, the bare farmland within reach sown. Called from the farmer's own synchronized methods, so it holds no
 * lock of its own.
 */
final class InPassing {

    /** How far from its eyes a farmer breaks a crop as it passes: inside the server's reach. */
    static final double PASSING_REACH = 4.0;
    /** Ticks between two crops broken in passing: a crop breaks at a touch, and the server takes one a tick. */
    static final int PASSING_TICKS = 2;
    /** Ticks a cell sown in passing is left for the server's answer before it's sown again. */
    static final int SOWN_ANSWER_TICKS = 20;

    private final PlaySession session;
    private final Inventory inventory;
    private final java.util.Set<BlockPos> claims;
    /** Cells sown in passing, the tick each was sent: not sent again till the server's had time to answer. */
    private final java.util.Map<BlockPos, Long> sownAt = new java.util.HashMap<>();
    private int harvested, sown;
    private long ripeTicks, bareTicks;

    InPassing(PlaySession session, Inventory inventory, java.util.Set<BlockPos> claims) {
        this.session = session;
        this.inventory = inventory;
        this.claims = claims;
    }

    /** A crop brought in by a harvest job. */
    void harvestDone() {
        harvested++;
    }

    /** A cell sown by a sowing job. */
    void sowDone() {
        sown++;
    }

    /**
     * Ripe wheat of its plot within reach broken as it goes, whatever its job - walking to the next crop, tilling,
     * sowing - one each {@link #PASSING_TICKS} (operator, 2026-11-20: harvest moving forward). Wheat breaks at a touch,
     * so a farmer walking a row brings it in: in the squad simulation, stopping at a stand for each crop, 25 a minute.
     * {@code ticks} is the farmer's own, {@code claimed} the cell its sowing job holds, {@code seedsInHand} read only
     * when a sow is looked for.
     */
    void harvestInPassing(Position soldier, WorldView world, FarmPlan farm, long ticks, BlockPos claimed, BooleanSupplier seedsInHand) {
        // Crop-ticks: each ripe crop of its plot a tick - over the crops brought in, how long one stands ripe before it's
        // in, whatever the field's size or how fast it grows (Little's law). So too each bare cell, with seeds carried.
        ripeTicks += farm.plot().stream().filter(c -> world.wheatAge(c.x(), c.y() + 1, c.z()).orElse(-1) == Digger.RIPE).count();
        if (inventory.count(ItemClass.SEEDS) > 0) {
            bareTicks += farm.plot().stream().filter(c -> world.isFarmland(c.x(), c.y(), c.z())
                    && world.wheatAge(c.x(), c.y() + 1, c.z()).isEmpty() && !world.isSolid(c.x(), c.y() + 1, c.z())).count();
        }
        if (ticks % PASSING_TICKS != 0) {
            return;
        }
        double ex = soldier.x(), ey = soldier.y() + EYE_HEIGHT, ez = soldier.z();
        farm.plot().stream().map(c -> c.offset(0, 1, 0))
                .filter(crop -> world.wheatAge(crop.x(), crop.y(), crop.z()).orElse(-1) == Digger.RIPE && !claims.contains(crop))
                .filter(crop -> Math.pow(crop.x() + 0.5 - ex, 2) + Math.pow(crop.y() + 0.5 - ey, 2) + Math.pow(crop.z() + 0.5 - ez, 2)
                        <= PASSING_REACH * PASSING_REACH)
                .min(java.util.Comparator.comparingDouble(crop -> Math.pow(crop.x() + 0.5 - ex, 2) + Math.pow(crop.z() + 0.5 - ez, 2)))
                .ifPresent(crop -> {
                    session.startDigging(crop.x(), crop.y(), crop.z());
                    session.finishDigging(crop.x(), crop.y(), crop.z());
                    harvested++;
                });
        sowInPassing(ex, ey, ez, world, farm, ticks, claimed, seedsInHand);
    }

    /**
     * With seeds already in hand, the bare farmland of its plot within reach sown as it goes, one each
     * {@link #PASSING_TICKS} (operator, 2026-11-20: tilling and sowing the way harvesting is done): a farmer walking to
     * the next cell to sow plants every one it passes. Seeds aren't taken in hand for it - the hand isn't swapped about.
     */
    private void sowInPassing(double ex, double ey, double ez, WorldView world, FarmPlan farm, long ticks, BlockPos claimed,
                              BooleanSupplier seedsInHand) {
        if (!seedsInHand.getAsBoolean()) {
            return;
        }
        sownAt.values().removeIf(at -> ticks - at > SOWN_ANSWER_TICKS);
        farm.plot().stream()
                .filter(c -> world.isFarmland(c.x(), c.y(), c.z()) && world.wheatAge(c.x(), c.y() + 1, c.z()).isEmpty()
                        && !world.isSolid(c.x(), c.y() + 1, c.z()) && !sownAt.containsKey(c) && (c.equals(claimed) || !claims.contains(c)))
                .filter(c -> Math.pow(c.x() + 0.5 - ex, 2) + Math.pow(c.y() + 1 - ey, 2) + Math.pow(c.z() + 0.5 - ez, 2)
                        <= PASSING_REACH * PASSING_REACH)
                .min(java.util.Comparator.comparingDouble(c -> Math.pow(c.x() + 0.5 - ex, 2) + Math.pow(c.z() + 0.5 - ez, 2)))
                .ifPresent(c -> {
                    session.useBlockFace(c.x(), c.y(), c.z(), BlockFace.UP);
                    sownAt.put(c, ticks);
                    sown++;
                });
    }

    /**
     * What it's brought about since last taken, for the ledger (backlog/simulator-fidelity.md), each kind's units and
     * the ticks there was work of that kind: "harvest", crops brought in over ticks its plot had ripe wheat; "sowing",
     * cells sown over ticks it carried seeds with farmland bare. A kind with nothing done isn't there.
     */
    java.util.Map<String, int[]> takeYields() {
        java.util.Map<String, int[]> taken = new java.util.TreeMap<>();
        if (harvested > 0) {
            taken.put("harvest", new int[]{harvested, (int) Math.min(Integer.MAX_VALUE, ripeTicks)});
            harvested = 0;
            ripeTicks = 0;
        }
        if (sown > 0) {
            taken.put("sowing", new int[]{sown, (int) Math.min(Integer.MAX_VALUE, bareTicks)});
            sown = 0;
            bareTicks = 0;
        }
        return taken;
    }
}
