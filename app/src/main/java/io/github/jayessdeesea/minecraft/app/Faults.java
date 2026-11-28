package io.github.jayessdeesea.minecraft.app;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Every periodic task's faults, so none dies of one (docs/conventions.md, "No fallbacks"). A
 * scheduled task that throws is cancelled by its executor for good: live, the squad loop died at
 * midnight on one bad read, and for seven hours the soldiers worked their last orders with no squad
 * leader or platoon leader. So each tick runs guarded: an exception is logged with its stack trace the
 * first time, counted after that and summed up once a {@link #SUMMARY_MILLIS}, its recovery said,
 * and every fault is in the dawn review. The next tick starts again from the world and the chain
 * of command as they stand, so nothing half-done is carried over. An {@link Error} - the VM itself
 * failing - is not caught.
 */
final class Faults {

    private static final Logger LOG = LogManager.getLogger(Faults.class);

    /** How often a fault that keeps happening is summed up in the log. */
    static final long SUMMARY_MILLIS = 60_000;

    private final LongSupplier clock;
    /** By task: the fault it's in now, if any. */
    private final Map<String, Fault> current = new ConcurrentHashMap<>();
    /** By task and fault: how many times since the last review. */
    private final Map<String, Integer> tally = new ConcurrentHashMap<>();

    private static final class Fault {
        final String signature;
        int count = 1;
        long summarisedAt;

        Fault(String signature, long now) {
            this.signature = signature;
            this.summarisedAt = now;
        }
    }

    Faults(LongSupplier clock) {
        this.clock = clock;
    }

    /** {@code task}, guarded: it can fail on any tick and still run the next. */
    Runnable guard(String what, Runnable task) {
        return () -> run(what, task);
    }

    /** Runs {@code task} once, guarded. */
    void run(String what, Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            failed(what, e);
            return;
        }
        ran(what);
    }

    /** {@code what} ran through, for a task that catches its own failure and says so with {@link #failed}: its recovery is said. */
    void ran(String what) {
        Fault ended = current.remove(what);
        if (ended != null) {
            LOG.info("[Fault] {} runs again, after failing {} times: {}", what, ended.count, ended.signature);
        }
    }

    /** {@code what} failed with {@code e}: logged with its stack the first time, counted after, summed up once a {@link #SUMMARY_MILLIS}. */
    void failed(String what, RuntimeException e) {
        failed(what, signature(e), e);
    }

    /**
     * {@code what} failed with {@code e}, the fault named by {@code signature}: for a fault whose message carries its
     * input - one event's, not the task's - the caller names it by its kind, so each input isn't a fault of its own. A
     * fault so named that its task never runs through ({@link #ran} is never called for it) stands for the run:
     * alarmed at most once a {@link #SUMMARY_MILLIS}, when it happens again that long or more after its stack or its
     * last alarm.
     */
    void failed(String what, String signature, RuntimeException e) {
        long now = clock.getAsLong();
        tally.merge(what + " - " + signature, 1, Integer::sum);
        Fault fault = current.get(what);
        if (fault == null || !fault.signature.equals(signature)) {
            current.put(what, new Fault(signature, now));
            LOG.error("[Fault] {} failed - it carries on next tick: {}", what, e.toString(), e);
            return;
        }
        fault.count++;
        alarm(what, fault, now);
    }

    /** {@code what} had nothing to try this tick: no recovery, and a fault it's in is still alarmed once a {@link #SUMMARY_MILLIS}. Whether it was. */
    boolean untried(String what) {
        Fault fault = current.get(what);
        return fault != null && alarm(what, fault, clock.getAsLong());
    }

    /** How many times running {@code what} has failed in the fault it's in now; 0 in none. */
    int failures(String what) {
        Fault fault = current.get(what);
        return fault == null ? 0 : fault.count;
    }

    /** {@code fault}, still standing at {@code now}: alarmed if a {@link #SUMMARY_MILLIS} has passed since it last was. Whether it was. */
    private boolean alarm(String what, Fault fault, long now) {
        if (now - fault.summarisedAt < SUMMARY_MILLIS) {
            return false;
        }
        LOG.error("[Fault] ALARM: {} still failing, {} times now: {}", what, fault.count, fault.signature);
        fault.summarisedAt = now;
        return true;
    }

    /** What {@code e} is and where it was thrown, with nothing of what it said: a fault's kind, bounded by the code. */
    static String site(RuntimeException e) {
        StackTraceElement[] trace = e.getStackTrace();
        return e.getClass().getSimpleName() + (trace.length == 0 ? "" : " at " + trace[0].getClassName().replaceAll(".*\\.", "")
                + "." + trace[0].getMethodName() + ":" + trace[0].getLineNumber());
    }

    /** The exception, where it was thrown and what it said: the same fault again is the same signature. */
    static String signature(RuntimeException e) {
        return site(e) + (e.getMessage() == null ? "" : " - " + e.getMessage());
    }

    /**
     * Each task's faults since this was last asked, a line each with how often; each taken out as it's read, so a
     * fault counted meanwhile on another thread is in this review or the next, never neither.
     */
    List<String> lines() {
        List<String> lines = new ArrayList<>();
        for (String fault : tally.keySet()) {
            Integer count = tally.remove(fault);
            if (count != null) {
                lines.add("  fault: " + fault + " x" + count);
            }
        }
        return lines;
    }

    /** The dawn review's faults since the last one: each task's, and how often; then cleared. */
    List<String> review() {
        return review(this);
    }

    /** The same over {@code all} of them as one - the squad loop's and the chain of command's. */
    static List<String> review(Faults... all) {
        return review(List.of(), all);
    }

    /** As {@link #review(Faults...)}, with {@code more} faults' lines (another's {@link #lines}) first. */
    static List<String> review(List<String> more, Faults... all) {
        List<String> lines = new ArrayList<>(more);
        for (Faults faults : all) {
            lines.addAll(faults.lines());
        }
        if (lines.isEmpty()) {
            lines.add("  no faults");
        }
        return lines;
    }
}
