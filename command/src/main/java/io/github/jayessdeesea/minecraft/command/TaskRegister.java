package io.github.jayessdeesea.minecraft.command;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Supplier;

/**
 * An echelon's register of what it has tasked and to whom, followed to completion
 * (docs/military-doctrine.md § 4; ATP 3-21.8, "supervise and refine"). Each cycle it's told what each
 * member is on, what the member reports, and what's left of the task as the world measures it.
 * It trusts the report and verifies it: a member that reports working while what's left hasn't
 * fallen in {@link #VERIFY_MILLIS} is a finding, the tasking STALLED - live, a soldier reported
 * stockpiling all night at a chest that wasn't there. A CANTCO is held open against its tasking
 * until the tasking changes, and belongs to the work it was raised on: the same report still standing after the member
 * is given other work isn't the new tasking's - a member's report can still be the one made under the task before, and
 * filed on the next it makes a CANTCO of work never tried. Such a report is no evidence either way, so the tasking is
 * judged by the world as a working one is, and one that measures nothing is never stalled. Told by the report's value,
 * its reason: the same reason raised afresh on the new task, with no other report shown between (a member with no
 * tasking is shown none), reads as still standing, a limit a CANTCO typed by its work would lift
 * (backlog/one-home.md A2). A tasking done is counted for the dawn review and then forgotten; the sites a task leaves
 * are the operations map's to keep (backlog/operations-map.md).
 *
 * <p>Pure: the caller passes the time, and the ids of the taskings it gives. Not thread-safe; the squad loop keeps one
 * per squad.
 */
public final class TaskRegister {

    /** How long a member may report working with nothing left falling before it's checked out. */
    public static final long VERIFY_MILLIS = 120_000;
    /**
     * A tasking ended unfinished sooner than this is churn: the member taken off before it could
     * get anywhere. Live, 281 in half an hour, every one within this - a soldier's own walk moved it
     * between two jobs, and it finished neither.
     */
    public static final long CHURN_MILLIS = 30_000;

    public enum State { UNDER_WAY, STALLED, CANTCO, DONE }

    /** What a member is on this cycle: its task, its report, and what's left of the task, where that's measured. */
    public record Assignment(String task, Report report, OptionalInt left) {
    }

    /** One tasking: its id, who, what, since when, and how it stands. */
    public record Tasking(String id, String who, String task, long given, State state, Report report, OptionalInt best, long bestAt) {
        /** One line for the log and the review. */
        public String line(long now) {
            return who + ": " + task + " " + state + " for " + (now - given) / 1000 + " s, reports " + report
                    + (best.isPresent() ? ", " + best.getAsInt() + " left" : "");
        }
    }

    /** What a cycle changed of a tasking, carrying the tasking as the change left it. */
    public sealed interface Change {
        Tasking tasking();

        /** A tasking given: the member on a task it wasn't, or on one whose work came back after it was done. */
        record Given(Tasking tasking) implements Change {
        }

        /** What's left reached 0 - or the member moved off a task that now measures 0. */
        record Done(Tasking tasking) implements Change {
        }

        /** The member moved off its task unfinished; the tasking's state is how it stood: under way, stalled or in CANTCO. */
        record TakenOff(Tasking tasking) implements Change {
        }

        /** The member reports it can't, the first cycle it does. */
        record Cantco(Tasking tasking, String reason) implements Change {
        }

        /** Reporting work while what's left hasn't fallen in {@code notFallenMillis}: the report not borne out. */
        record Stalled(Tasking tasking, long notFallenMillis) implements Change {
        }

        /** What's left falling again after a stall. */
        record Resumed(Tasking tasking) implements Change {
        }
    }

    /** The CANTCO a member's tasking stood in, and the task it was raised on. */
    private record Held(Report.Cantco report, String task) {
    }

    private final Map<String, Tasking> open = new LinkedHashMap<>();
    /** By member: its CANTCO and the task it was raised on, held till the member reports anything else. */
    private final Map<String, Held> held = new LinkedHashMap<>();
    /** Taskings ended unfinished within {@link #CHURN_MILLIS} since last taken. */
    private int churned;

    /** How many taskings ended unfinished within {@link #CHURN_MILLIS} since last asked; the count starts again. */
    public int takeChurned() {
        int taken = churned;
        churned = 0;
        return taken;
    }
    /** Taskings ended since the last review: how each ended, by task. */
    private final Map<String, int[]> ended = new LinkedHashMap<>();

    /**
     * This cycle's {@code assignments}, by member: records each, and returns what changed - a new
     * tasking, one done or given up, one the world doesn't bear out, a CANTCO raised. {@code left}
     * is what's left of each task the echelon measures, by task: a member taken off a task that
     * measures 0 is done with it - the work ran out, as it does when the last log falls. Each tasking
     * given takes its id from {@code ids}, and no other change takes one.
     */
    public List<Change> update(long now, Map<String, Assignment> assignments, Map<String, Integer> left, Supplier<String> ids) {
        List<Change> changes = new ArrayList<>();
        for (Map.Entry<String, Tasking> entry : List.copyOf(open.entrySet())) {
            Assignment now_ = assignments.get(entry.getKey());
            if (now_ == null || !now_.task().equals(entry.getValue().task())) {
                Tasking ending = open.remove(entry.getKey());
                Tasking left_ = ending.state() != State.DONE && left.getOrDefault(ending.task(), -1) == 0
                        ? done(ending, now, changes) : ending;
                end(left_, left_.state() == State.DONE ? 0 : 1);
                if (left_.state() != State.DONE) {
                    if (now - left_.given() < CHURN_MILLIS) {
                        churned++;
                    }
                    changes.add(new Change.TakenOff(left_));
                }
            }
        }
        assignments.forEach((who, a) -> {
            Tasking t = open.get(who);
            // Done, and the work back - a torch washed away, a wall block broken: a new tasking.
            if (t != null && t.state() == State.DONE && a.left().orElse(0) > 0) {
                end(t, 0);
                t = null;
            }
            if (t == null) {
                t = new Tasking(ids.get(), who, a.task(), now, State.UNDER_WAY, a.report(), a.left(), now);
                changes.add(new Change.Given(t));
            }
            Held h = held.get(who);
            if (h != null && !h.report().equals(a.report())) {
                held.remove(who);
                h = null;
            }
            Tasking next = next(t, a, h == null || h.task().equals(a.task()), now, changes);
            if (next.state() == State.CANTCO && next.report() instanceof Report.Cantco c) {
                held.put(who, new Held(c, next.task()));
            }
            open.put(who, next);
        });
        return changes;
    }

    /** {@code who}'s tasking as it stands, if it has one. */
    public Optional<Tasking> of(String who) {
        return Optional.ofNullable(open.get(who));
    }

    private static Tasking done(Tasking t, long now, List<Change> changes) {
        Tasking done = new Tasking(t.id(), t.who(), t.task(), t.given(), State.DONE, t.report(), OptionalInt.of(0), now);
        changes.add(new Change.Done(done));
        return done;
    }

    /** {@code t} after this cycle's {@code a}; {@code ownReport} false when its CANTCO was raised on another task. */
    private static Tasking next(Tasking t, Assignment a, boolean ownReport, long now, List<Change> changes) {
        if (t.state() == State.DONE) {
            return t;
        }
        OptionalInt best = t.best();
        long bestAt = t.bestAt();
        if (a.left().isPresent() && (best.isEmpty() || a.left().getAsInt() < best.getAsInt())) {
            best = a.left();
            bestAt = now;
        }
        State state;
        if (a.left().isPresent() && a.left().getAsInt() == 0) {
            state = State.DONE;
        } else if (ownReport && a.report() instanceof Report.Cantco) {
            state = State.CANTCO;
        } else if ((!ownReport || Progress.working(a.report())) && best.isPresent() && now - bestAt >= VERIFY_MILLIS) {
            state = State.STALLED;
        } else if (t.state() == State.STALLED && bestAt != now) {
            state = State.STALLED; // stalled until what's left falls, not until the report changes
        } else {
            state = State.UNDER_WAY;
        }
        Tasking next = new Tasking(t.id(), t.who(), t.task(), t.given(), state, a.report(), best, bestAt);
        if (state == State.DONE) {
            changes.add(new Change.Done(next));
        } else if (state == State.CANTCO && state != t.state() && a.report() instanceof Report.Cantco(String reason)) {
            changes.add(new Change.Cantco(next, reason));
        } else if (state != t.state() && state == State.STALLED) {
            changes.add(new Change.Stalled(next, now - bestAt));
        } else if (t.state() == State.STALLED && state == State.UNDER_WAY) {
            changes.add(new Change.Resumed(next));
        }
        return next;
    }

    private void end(Tasking t, int column) {
        ended.computeIfAbsent(t.task(), k -> new int[2])[column]++;
    }

    /** The taskings open now. */
    public List<Tasking> open() {
        return List.copyOf(open.values());
    }

    /** What the echelon acts on of {@code tasking}: done, its failures forgotten; else its soldier taken off it for now, {@code why}. */
    public record Relief(Tasking tasking, String why) {
        public boolean done() {
            return tasking.state() == State.DONE;
        }
    }

    /**
     * Each open tasking to act on at {@code now}: STALLED, the world showing no progress; DONE. A tasking carrying another
     * task's CANTCO is under way, judged by the world, so listed only once that shows it stalled.
     */
    public List<Relief> relieve(long now) {
        return open.values().stream().<Relief>mapMulti((t, out) -> {
            switch (t.state()) {
                case STALLED -> out.accept(new Relief(t, "stalled: the world shows no progress"));
                case DONE -> out.accept(new Relief(t, ""));
                case UNDER_WAY, CANTCO -> { }
            }
        }).toList();
    }

    /**
     * The dawn review: each task's taskings done and given up unfinished since the last review, then
     * each one still open; the ended ones are forgotten.
     */
    public List<String> review(long now) {
        List<String> lines = new ArrayList<>();
        ended.forEach((task, counts) -> lines.add("  " + task + ": " + counts[0] + " done, " + counts[1] + " taken off unfinished"));
        ended.clear();
        open.values().forEach(t -> lines.add("    open: " + t.line(now)));
        return lines;
    }
}
