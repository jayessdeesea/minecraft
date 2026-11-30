package io.github.jayessdeesea.minecraft.bot.nav;

import java.util.ArrayList;
import java.util.List;

/**
 * How long a soldier waits before searching wide again for a goal a wide search failed to reach: five seconds, doubled
 * at each failure in a row at that goal's place, to {@link #WIDE_RETRY_MOST_TICKS}. The cheap search still runs at each
 * replan; only the wide one waits: a wide search is tens of thousands of cells, and one repeated for a place nothing
 * reaches costs a soldier's whole share of the garrison.
 *
 * <p>The place is the first goal of a run of failures, and any goal {@link #near} it counts at it, so a soldier sent
 * between goals a block or two apart - a miner's legs down stairs into rock - waits longer at each failure, not afresh
 * at each goal. Only a goal that has itself failed wide at the place waits: a goal's first wide search is never held,
 * since a stand beside one nothing reaches may be reached only wide, and given up unsearched if it waited. A goal
 * drifting with a point man leaves the place and starts again. A value, held by one soldier's tick loop.
 *
 * @param place     the first goal of the failures running, or null with none
 * @param failedAt  the tick the last of them failed at
 * @param failures  how many have failed running
 * @param failedHere the goals that failed at the place, the last {@link #MOST_GOALS}, oldest first
 */
public record WideWait(Goal place, int failedAt, int failures, List<Goal> failedHere) {

    /** No wide search has failed. */
    public static final WideWait NONE = new WideWait(null, 0, 0, List.of());
    /** Ticks after the first failure before the next wide search: five seconds. */
    public static final int WIDE_RETRY_TICKS = 100;
    public static final int WIDE_RETRY_MOST_TICKS = 1600;
    /**
     * How far apart two goals can be, centre to centre with height counted, and be one place. A soldier's goal moved
     * further than this, across, is a new task (the soldier's retask distance reads this): one fact, the same 8 blocks.
     */
    public static final double NEAR = 8;
    /** The most goals kept as failed at one place: a soldier's legs to one place alternate between a few. */
    static final int MOST_GOALS = 8;

    public WideWait {
        failedHere = List.copyOf(failedHere);
    }

    /** Whether {@code a} and {@code b} are one place: both set, and the same goal or within {@link #NEAR} in three dimensions. */
    public static boolean near(Goal a, Goal b) {
        return a != null && b != null
                && (a.equals(b) || Math.sqrt(square(a.x() - b.x()) + square(a.y() - b.y()) + square(a.z() - b.z())) <= NEAR);
    }

    /** Whether a wide search for {@code goal} at {@code tick} is held back: it failed here, inside the place's wait. */
    public boolean holds(Goal goal, int tick) {
        return failedHere.contains(goal)
                && tick - failedAt < Math.min(WIDE_RETRY_MOST_TICKS, WIDE_RETRY_TICKS << Math.min(4, Math.max(0, failures - 1)));
    }

    /**
     * A wide search for {@code goal} failed at {@code tick}: one more at this place, or the first at a new one - a goal
     * away from it, or any goal once a wide search has found its way since the last failure.
     */
    public WideWait failed(Goal goal, int tick) {
        if (failures == 0 || !near(place, goal)) {
            return new WideWait(goal, tick, 1, List.of(goal));
        }
        List<Goal> goals = new ArrayList<>(failedHere);
        goals.remove(goal);
        goals.add(goal);
        return new WideWait(place, tick, failures + 1, goals.subList(Math.max(0, goals.size() - MOST_GOALS), goals.size()));
    }

    /** A wide search found its way: the count starts again, and the next failure starts a new place. */
    public WideWait found() {
        return new WideWait(place, failedAt, 0, failedHere);
    }

    private static double square(double d) {
        return d * d;
    }
}
