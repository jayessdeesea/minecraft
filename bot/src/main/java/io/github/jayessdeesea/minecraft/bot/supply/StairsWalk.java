package io.github.jayessdeesea.minecraft.bot.supply;

import io.github.jayessdeesea.minecraft.bot.nav.BlockPos;
import io.github.jayessdeesea.minecraft.bot.world.WorldView;
import io.github.jayessdeesea.minecraft.command.Position;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** A miner's way along its mine's stairs to where it works: pure, over the stairs and where it stands. */
public final class StairsWalk {

    private StairsWalk() {
    }

    /**
     * Where to walk for {@code stand}: itself, or - the cutter on its mine's stairs, the stand far along them -
     * the step {@link #STAIRS_LEG} on toward it, one leg at a time. Live (field458-463), Eli at the mine's head
     * stood all night with "no route" to his level 118 blocks down a thousand-step stair: one search can't
     * plan that, a dozen steps it can.
     */
    static Position byTheStairs(Staircase stairs, Position soldier, Position stand) {
        if (Math.abs(stand.y() - soldier.y()) <= STAIRS_LEG
                && Math.hypot(stand.x() - soldier.x(), stand.z() - soldier.z()) <= 2 * STAIRS_LEG) {
            return stand;
        }
        int on = nearestStep(stairs, soldier);
        if (on < 0 || stepDistance(stairs.step(on), soldier) > ON_THE_STAIRS) {
            // Off them and far over its stand - on the surface, the mine under it - to the stairs' head first, the
            // way down: live (field511), Eli, up from a restart at the farm, was sent straight for a branch 42 under his
            // feet at its far end, the stairs 135 blocks off, and walked in circles over it, "no route" all morning.
            BlockPos head = stairs.step(0);
            return soldier.y() - stand.y() > STAIRS_LEG ? new Position(head.x() + 0.5, head.y(), head.z() + 0.5) : stand;
        }
        // Toward the stand's own place on the stairs, by step - not by height: a long stair runs flat along its
        // level, and live (field466), its cutters were sent a leg down, then back up, each tick, all night.
        int to = nearestStep(stairs, stand);
        if (Math.abs(to - on) <= STAIRS_LEG) {
            return stand;
        }
        int k = to > on ? on + STAIRS_LEG : on - STAIRS_LEG;
        BlockPos leg = stairs.step(k);
        return new Position(leg.x() + 0.5, leg.y(), leg.z() + 0.5);
    }

    /** The index of {@code stairs}' step nearest {@code at}; -1 for none. */
    private static int nearestStep(Staircase stairs, Position at) {
        int nearest = -1;
        double best = Double.MAX_VALUE;
        for (int k = 0; k < stairs.steps(); k++) {
            double d = stepDistance(stairs.step(k), at);
            if (d < best) {
                best = d;
                nearest = k;
            }
        }
        return nearest;
    }

    private static double stepDistance(BlockPos step, Position at) {
        return Math.hypot(step.x() + 0.5 - at.x(), step.z() + 0.5 - at.z()) + Math.abs(step.y() - at.y());
    }

    /** Steps a leg down or up the stairs, and how far from them a cutter is still on them. */
    static final int STAIRS_LEG = 12;
    static final double ON_THE_STAIRS = 6;

    /**
     * What a miner does about the stairs between it and its tunnels: goes through them to its work, or - above a step
     * not cut, where no route goes on down - is given no tunnel and waits, behind their cutter while they're cut on, at
     * their head once they've stopped.
     */
    public enum Way { THROUGH, BEHIND_THE_CUTTER, AT_THE_HEAD }

    /**
     * The way for a miner at {@code soldier} on {@code stairs} cut {@code stepsCut} steps down: through when they're all
     * cut, or it's no higher than the first not cut - under the break, its work round it; else walled off by them.
     */
    static Way way(Staircase stairs, int stepsCut, Position soldier, boolean stairsStopped) {
        if (stepsCut >= stairs.steps() || soldier.y() <= stairs.step(stepsCut).y()) {
            return Way.THROUGH;
        }
        return stairsStopped ? Way.AT_THE_HEAD : Way.BEHIND_THE_CUTTER;
    }

    /**
     * As {@link #way(Staircase, int, Position, boolean)}, the steps cut read from {@code world} only when it stands above
     * the stairs' last step: at or under it, no step cut or not is higher than it, so it's through.
     */
    static Way way(Staircase stairs, WorldView world, Position soldier, boolean stairsStopped) {
        return soldier.y() <= stairs.step(stairs.steps() - 1).y() ? Way.THROUGH : way(stairs, stairs.stepsCut(world), soldier, stairsStopped);
    }

    /**
     * Where a crew walled off by stopped stairs waits, {@code place} its place among the level's cutters: a step each on
     * their top steps - place 1 the first - so none of the level's crew stands on another; the stairs' cutter, and a
     * place with no step cut for it, at the head.
     */
    static BlockPos atTheHead(Staircase stairs, int stepsCut, int place) {
        return place >= 1 && place <= stepsCut ? stairs.step(place - 1) : stairs.head();
    }

    /**
     * The level's stairs' stop: {@code crew}'s first - the stairs' cutter - stopped, as its last progress says; empty while
     * it cuts on, or has said nothing. Only a stairs cut says {@link Miner.Progress.Stopped}.
     */
    public static Optional<Miner.Progress.Stopped> stopOf(List<String> crew, Map<String, Miner.Progress> progress) {
        return crew.isEmpty() || !(progress.get(crew.get(0)) instanceof Miner.Progress.Stopped stopped) ? Optional.empty() : Optional.of(stopped);
    }
}
