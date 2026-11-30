package io.github.jayessdeesea.minecraft.bot;

import io.github.jayessdeesea.minecraft.command.telemetry.Activity;

import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * One soldier's activity over time: what it's doing now and since when, which routine has its hands, how often its
 * activity has changed, and how often a change was a return - back to the activity it had just left, having held
 * the one between for under {@link #RETURN_MILLIS}. Changes and returns are the soldier's churn, countable in a
 * simulation as in the field. Each span of an activity - closed at a change, at a death and at least once a minute
 * ({@link #spans}) - is an event of the force's telemetry.
 *
 * <p>Written by the soldier's tick alone ({@link #observe}); read by anyone ({@link #now}), as one value.
 */
public final class ActivityTrack {

    /** Held for less than this, an activity left for the one before it was a return, not a piece of work. */
    public static final long RETURN_MILLIS = 10_000;

    /** What the soldier is doing and since when, the routine that has its hands, and its counts so far. */
    public record Now(SoldierActivity activity, Optional<Hands.Routine> hands, long since, int changes, int returns) {
    }

    /** Returns inside this long are counted together: a soldier going to and fro between two activities. */
    public static final long LOOP_MILLIS = 5 * 60_000;
    /** So many returns inside {@link #LOOP_MILLIS} is a loop, said then and at each as many again. */
    public static final int LOOP_RETURNS = 8;

    /**
     * A change of activity: what was left, after how long, for what - whether it's a return, and how many returns it has
     * made inside {@link #LOOP_MILLIS}.
     */
    public record Change(SoldierActivity from, SoldierActivity to, long heldMillis, boolean returned, int returnsLately) {

        /** Whether this return makes a loop to say: the soldier's own report that it's getting nowhere. */
        public boolean loops() {
            return returned && returnsLately > 0 && returnsLately % LOOP_RETURNS == 0;
        }

        /** Whether it takes the soldier off its task for a fight or a recovery: the task interrupted, not left. */
        public boolean interrupts() {
            return from instanceof SoldierActivity.OnTask
                    && (to instanceof SoldierActivity.Fighting || to instanceof SoldierActivity.Recovering);
        }

        /** The log's line for it, less the soldier's name. */
        public String describe() {
            return from.label() + " -> " + to.label() + " after " + heldMillis / 1000 + " s" + (returned ? " (back again)" : "");
        }
    }

    /** A span of activity ends at least this often while the activity holds, so a spell still going is rows already. */
    public static final long SEGMENT_MILLIS = 60_000;

    /** A span of one activity to close: from {@code from} to {@code to}, ended {@code by}. */
    public record Span(long from, long to, Activity.EndedBy by) {
    }

    /**
     * The spans to close at {@code now}, the last having closed at {@code emittedTo}: at a death said since the last
     * reading, at its time, held to no later than now and no earlier than {@code emittedTo} - never dropped: the death is
     * said on the connection's thread, and a tick may close a span past it first, so one at or before {@code emittedTo}
     * is a span of no length there, the mark that the span just closed was the one open at it; at a change of activity -
     * from the death, after one; and otherwise once {@link #SEGMENT_MILLIS} have passed - one span however long the tick
     * stalled, never one a minute of the stall, and none in a death's tick: the next minute counts from the death.
     */
    public static List<Span> spans(long emittedTo, long now, Optional<Change> change, OptionalLong died) {
        return spans(emittedTo, now, change.isPresent(), died);
    }

    /** The spans to close at {@code now}, as {@link #spans(long, long, Optional, OptionalLong)}, for whatever {@code changed}. */
    public static List<Span> spans(long emittedTo, long now, boolean changed, OptionalLong died) {
        if (died.isPresent()) {
            Span ended = new Span(emittedTo, Math.max(emittedTo, Math.min(died.getAsLong(), now)), Activity.EndedBy.DEATH);
            return changed ? List.of(ended, new Span(ended.to(), now, Activity.EndedBy.CHANGE)) : List.of(ended);
        }
        if (changed) {
            return List.of(new Span(emittedTo, now, Activity.EndedBy.CHANGE));
        }
        return now - emittedTo >= SEGMENT_MILLIS ? List.of(new Span(emittedTo, now, Activity.EndedBy.SEGMENT)) : List.of();
    }

    private volatile Now now;
    private SoldierActivity before;
    private final java.util.ArrayDeque<Long> returnedAt = new java.util.ArrayDeque<>();

    /** What it's doing, or empty before its first tick. */
    public Optional<Now> now() {
        return Optional.ofNullable(now);
    }

    /**
     * The tick's reading at {@code millis}: its activity, and the routine that has its hands.
     *
     * @return the change, if the activity differs from the last reading's; empty for the first
     */
    public Optional<Change> observe(long millis, SoldierActivity activity, Optional<Hands.Routine> hands) {
        Now was = now;
        if (was == null) {
            now = new Now(activity, hands, millis, 0, 0);
            return Optional.empty();
        }
        if (was.activity().equals(activity)) {
            if (!was.hands().equals(hands)) {
                now = new Now(activity, hands, was.since(), was.changes(), was.returns());
            }
            return Optional.empty();
        }
        long held = millis - was.since();
        boolean returned = activity.equals(before) && held < RETURN_MILLIS;
        before = was.activity();
        now = new Now(activity, hands, millis, was.changes() + 1, was.returns() + (returned ? 1 : 0));
        if (returned) {
            returnedAt.add(millis);
        }
        while (!returnedAt.isEmpty() && millis - returnedAt.peek() > LOOP_MILLIS) {
            returnedAt.poll();
        }
        return Optional.of(new Change(was.activity(), activity, held, returned, returnedAt.size()));
    }
}
