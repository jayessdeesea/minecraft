package io.github.jayessdeesea.minecraft.bot.script;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * A routine as an expect script: each {@link Step} does something, then waits for what confirms it
 * - an update the server sends, read back through the soldier's own model of the world - or for its
 * deadline. A step never moves on because time has passed; it moves on because the thing it was
 * waiting for happened. A deadline missed fails the whole script, loudly, with what was expected
 * and how long it was waited for: never a guess that the server has probably answered by now.
 *
 * <p>Two ways a script ends early, kept apart on purpose:
 * <ul>
 *   <li><b>Failed</b> - a fault: a deadline missed, an answer that rules the step out, an action
 *       that can't start. Logged as a warning; the owner backs off before trying again.
 *   <li><b>Interrupted</b> - a {@link Guard} stopped holding: something more important than this
 *       work came up (a hostile near) or the work's reason went away. Not a fault, so no backoff.
 * </ul>
 * Either way the owner can simply run a new script later: a step whose result is already there
 * ({@link Step#skipIf}) is skipped, so a re-run picks up where the last one stopped.
 *
 * <p>Each {@link Expect} reads the world, the inventory or a window, never a tick count alone. A wait the protocol
 * imposes - a dig's break time, which no answer ends - is a step's precondition ({@link Step#ready}), not its
 * confirmation. An expectation with an expected time records its answer - confirmed, refused or unanswered, and the
 * ticks it took from the act - into the routine's {@link Timings.Kept}; one confirmed past 1.25 x is an [Overrun] the shell
 * writes. An expected time flags and never finishes: only the deadline fails a wait.
 *
 * <p>Driven by the soldier's tick ({@link #tick}): an action runs on the tick its step starts and its
 * expectation is checked on every tick after; guards are checked every tick, after any answer that
 * has come in is recorded. Pure, apart from
 * the actions and checks it's given, so a test can drive it with fake ones. Not thread-safe: its
 * owner synchronizes.
 */
public final class Script {

    private static final Logger LOG = LogManager.getLogger(Script.class);

    /**
     * What confirms a step, said in words for when it never comes. {@code met} throws
     * {@link IllegalStateException} when what came instead rules the step out - the wrong window
     * opened - and the step fails then, not at its deadline. {@code withinTicks} is its own
     * deadline, or 0 for the step's. {@code expectedTicks}, when more than 0, is the time the answer is
     * expected in from the act, and {@code act} names the kind of act it times - "place", "slot".
     */
    public record Expect(String description, BooleanSupplier met, int withinTicks, int expectedTicks, String act) {

        public Expect {
            if (expectedTicks < 0) {
                throw new IllegalArgumentException(description + " expected in " + expectedTicks + " ticks: never negative");
            }
            if (expectedTicks > 0 && act.isBlank()) { // its act is what the count of overruns is by
                throw new IllegalArgumentException(description + " expected in " + expectedTicks + " ticks names no act");
            }
        }

        /** An expectation with no expected time: its answer is not timed. */
        public Expect(String description, BooleanSupplier met, int withinTicks) {
            this(description, met, withinTicks, 0, "");
        }

        public Expect(String description, BooleanSupplier met) {
            this(description, met, 0);
        }

        /**
         * What confirms an act the server answers, {@code answer} saying where it stands: confirmed, refused - the step
         * fails then, saying why - or waiting. Expected in {@code kind}'s time, and given its deadline, or
         * {@code withinTicks} if that is longer.
         */
        public static Expect answered(String description, Answer kind, String act, int withinTicks, Supplier<Answered> answer) {
            return new Expect(description, () -> switch (answer.get()) {
                case Answered.Confirmed _ -> true;
                case Answered.Waiting _ -> false;
                case Answered.Unanswered _ -> false; // past knowing: the step's deadline says it went unanswered
                case Answered.Refused(String why) -> throw new IllegalStateException(why);
            }, Math.max(kind.deadlineTicks(), withinTicks), kind.expectedTicks(), act);
        }
    }

    /** A condition the whole script runs under, said in words for when it stops holding. */
    public record Guard(String description, BooleanSupplier holds) {
    }

    /**
     * One step: {@code act} does something and says what confirms it, which must come within
     * {@code timeoutTicks} (or the expectation's own deadline). Skipped, action and all, when
     * {@code skipIf} holds as the step comes up - the thing is already done. A {@code repeat} step
     * goes round again after each confirmation until {@code skipIf} holds: a batch made as many
     * times as it takes, each round confirmed on its own. It acts only once {@code ready} holds, and
     * never once {@code timeoutTicks} have gone by without it, guards checked meanwhile; its answer
     * then has its own deadline, counted from the act, as are its ticks.
     */
    public record Step(String name, BooleanSupplier skipIf, BooleanSupplier ready, Supplier<Expect> act, int timeoutTicks, boolean repeat) {

        public Step {
            if (timeoutTicks <= 0) {
                throw new IllegalArgumentException("step " + name + " needs a deadline, not " + timeoutTicks + " ticks");
            }
        }

        /** A step ready to act as it comes up. */
        public Step(String name, BooleanSupplier skipIf, Supplier<Expect> act, int timeoutTicks, boolean repeat) {
            this(name, skipIf, () -> true, act, timeoutTicks, repeat);
        }

        /** A step skipped when {@code skipIf} holds: {@code action}, then {@code expect}. */
        public Step(String name, BooleanSupplier skipIf, Runnable action, Expect expect, int timeoutTicks) {
            this(name, skipIf, new Said(action, expect), timeoutTicks, false);
        }

        /** A step that's never skipped. */
        public Step(String name, Runnable action, Expect expect, int timeoutTicks) {
            this(name, () -> false, action, expect, timeoutTicks);
        }

        /** A step done over and over, each time confirmed, until {@code goal} holds. */
        public static Step until(String name, BooleanSupplier goal, Runnable action, Expect expect, int timeoutTicks) {
            return new Step(name, goal, new Said(action, expect), timeoutTicks, true);
        }

        /** A step done over and over until {@code goal} holds, each round saying what confirms it. */
        public static Step untilEach(String name, BooleanSupplier goal, Supplier<Expect> act, int timeoutTicks) {
            return new Step(name, goal, act, timeoutTicks, true);
        }

        /** What confirms the step, known before it acts: an expected time with no timings is refused at the script's making. */
        private record Said(Runnable action, Expect expect) implements Supplier<Expect> {
            @Override
            public Expect get() {
                action.run();
                return expect;
            }
        }

        /** This step, acting only once {@code ready} holds - each round, for a repeated one. */
        public Step whenReady(BooleanSupplier ready) {
            return new Step(name, skipIf, ready, act, timeoutTicks, repeat);
        }
    }

    /** Where a script stands after a tick. */
    public sealed interface Status {
        record Running() implements Status {
        }

        record Done() implements Status {
        }

        /** Failed at {@code step}, because {@code reason}: a fault. */
        record Failed(String step, String reason) implements Status {
        }

        /** Stopped at {@code step} because {@code guard} no longer held: not a fault. */
        record Interrupted(String step, String guard) implements Status {
        }
    }

    private final String owner;
    private final List<Step> steps;
    private final List<Guard> guards;
    private final Optional<Timings.Kept> timings;
    private int index;
    private boolean acted;
    /** Ticks the step under way has waited since its act. */
    private int waited;
    /** Ticks the step under way - this round of it - waited before it was ready to act: bounded by its timeout. */
    private int readied;
    private Expect expecting;
    private Status status = new Status.Running();

    /** A script for {@code owner} - a soldier's name, for the log - with no guards. */
    public Script(String owner, List<Step> steps) {
        this(owner, steps, List.of());
    }

    /** A script for {@code owner} that runs only while every one of {@code guards} holds, and times none of its acts. */
    public Script(String owner, List<Step> steps, List<Guard> guards) {
        this(owner, steps, guards, Optional.empty());
    }

    /** A script for {@code owner}, under {@code guards}, recording each act with an expected time into {@code timings}. */
    public Script(String owner, List<Step> steps, List<Guard> guards, Timings.Kept timings) {
        this(owner, steps, guards, Optional.of(timings));
    }

    /** A script that records its timed acts into {@code timings}, when its routine has some to give. */
    public Script(String owner, List<Step> steps, List<Guard> guards, Optional<Timings.Kept> timings) {
        if (steps.isEmpty()) {
            throw new IllegalArgumentException("a script needs steps");
        }
        if (timings.isEmpty()) { // refused before anything is sent; a step that says its expectation only as it acts fails then
            for (Step step : steps) {
                if (step.act() instanceof Step.Said said && said.expect().expectedTicks() > 0) {
                    throw new IllegalArgumentException("step " + step.name() + ": " + noTimings(said.expect()));
                }
            }
        }
        this.owner = owner;
        this.steps = List.copyOf(steps);
        this.guards = List.copyOf(guards);
        this.timings = timings;
    }

    private static String noTimings(Expect expect) {
        return expect.act() + " expected in " + expect.expectedTicks() + " ticks, and the script has no timings to record it in";
    }

    public Status status() {
        return status;
    }

    /** The step under way, or the last one, once the script has ended. */
    public String currentStep() {
        return steps.get(Math.min(index, steps.size() - 1)).name();
    }

    /** Whether the step under way has acted and is now waiting on its expectation. */
    public boolean waiting() {
        return status instanceof Status.Running && acted;
    }

    /**
     * One tick: record the answer the step under way was waiting for, if it's come; then, if the
     * guards still hold, start the next step or keep waiting. An answer already in is never thrown
     * away by an interruption - the sword made is made - but nothing new is started against a
     * guard.
     */
    public Status tick() {
        if (!(status instanceof Status.Running)) {
            return status;
        }
        Step step = steps.get(index);
        if (acted) {
            waited++;
            boolean met;
            try {
                met = expecting.met().getAsBoolean();
            } catch (IllegalStateException e) {
                timed(step, Timed.Outcome.REFUSED);
                return fail(step, "after " + waited + " ticks: " + e.getMessage());
            }
            if (met) {
                LOG.debug("{}: {} - {} after {} ticks", owner, step.name(), expecting.description(), waited);
                timed(step, Timed.Outcome.CONFIRMED);
                acted = false;
                readied = 0;
                if (!step.repeat() || step.skipIf().getAsBoolean()) {
                    advance(); // otherwise round again: the goal doesn't hold yet
                }
                return status;
            }
        }
        for (Guard guard : guards) {
            if (!guard.holds().getAsBoolean()) {
                LOG.info("{}: '{}' interrupted - {}", owner, step.name(), guard.description());
                // An act awaiting its answer is left untimed: overruns are a share of confirmed answers, which this isn't.
                status = new Status.Interrupted(step.name(), guard.description());
                return status;
            }
        }
        if (acted) {
            int deadline = expecting.withinTicks() > 0 ? expecting.withinTicks() : step.timeoutTicks();
            if (waited >= deadline) { // the answer's own deadline, from the act: the wait for ready is bounded apart
                timed(step, Timed.Outcome.UNANSWERED);
                return fail(step, "expected " + expecting.description() + " within " + deadline + " ticks; it didn't come");
            }
            return status;
        }
        if (step.skipIf().getAsBoolean()) {
            LOG.debug("{}: {} - already done", owner, step.name());
            return advance();
        }
        if (readied >= step.timeoutTicks()) { // first, whatever ready says now: never an act past the deadline
            return fail(step, "not ready to act within " + step.timeoutTicks() + " ticks");
        }
        if (!step.ready().getAsBoolean()) { // a wait the protocol imposes - a dig's break time - not an answer awaited
            readied++;
            return status;
        }
        try {
            expecting = step.act().get();
        } catch (IllegalStateException e) {
            return fail(step, "couldn't start: " + e.getMessage());
        }
        if (expecting.expectedTicks() > 0 && timings.isEmpty()) {
            return fail(step, "couldn't start: " + noTimings(expecting));
        }
        acted = true;
        waited = 0;
        return status;
    }

    /** The answer to the act under way, {@code outcome} after the ticks waited since it, when it had an expected time. */
    private void timed(Step step, Timed.Outcome outcome) {
        if (expecting.expectedTicks() > 0) {
            timings.orElseThrow().timed(step.name(), expecting.act(), expecting.expectedTicks(), waited, outcome);
        }
    }

    /** Stops the script from outside - no longer wanted - as a failure with {@code reason}. */
    public Status cancel(String reason) {
        if (status instanceof Status.Running) { // an act awaiting its answer is left untimed, as at an interruption
            status = new Status.Failed(currentStep(), reason);
        }
        return status;
    }

    private Status advance() {
        index++;
        acted = false;
        readied = 0;
        status = index >= steps.size() ? new Status.Done() : new Status.Running();
        return status;
    }

    private Status fail(Step step, String reason) {
        LOG.warn("{}: step '{}' failed - {}", owner, step.name(), reason);
        status = new Status.Failed(step.name(), reason);
        return status;
    }
}
