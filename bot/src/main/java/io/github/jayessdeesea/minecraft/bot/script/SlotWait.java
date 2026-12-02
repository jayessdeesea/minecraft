package io.github.jayessdeesea.minecraft.bot.script;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;
import java.util.function.Predicate;

/**
 * A routine's container clicks with no {@link Script} - the pack's, a scout's swap - one act in flight at a time, decided
 * on its own answer's snapshot ({@link SlotAnswer}, the inventory's kept answers as {@code S}), never after a wait. Each
 * answer is timed against {@link Answer#SLOT} into the routine's timings: confirmed, refused, or unanswered - at the
 * deadline, or its answer no longer kept - when the count is re-aligned past it, so the next act's answer is its own. A
 * refused or unanswered act is said loud and holds the routine's clicks off, longer each time in a row, so the same act
 * is never sent again at once (docs/conventions.md, "A retry changes something"). Owned by its routine; its tick's only.
 */
public final class SlotWait<S> {

    private static final Logger LOG = LogManager.getLogger(SlotWait.class);

    /** The longest the clicks are held off after failures in a row: five minutes. */
    static final int MOST_HELD_OFF = 6000;

    /** An act ended this tick, and how. */
    public record Ended(SlotAct act, Timed.Outcome outcome) {
    }

    private final String owner;
    private Optional<SlotAct> inFlight = Optional.empty();
    private Predicate<S> outcome = s -> false;
    private int ticks;
    private int heldUntil;
    private int failures;

    /** The clicks of {@code owner} - a soldier's name, for the log. */
    public SlotWait(String owner) {
        this.owner = owner;
    }

    /**
     * One tick, before the routine clicks: the act in flight decided once its answer is in, on {@code answer}'s snapshot
     * of it, and timed into {@code timings}. {@code counted} is the inventory's count of Contents answers; {@code realign}
     * brings it up past a click given up as never answered. The act ended this tick, or empty.
     */
    public Optional<Ended> tick(IntSupplier counted, IntFunction<Optional<S>> answer, IntConsumer realign, Timings.Kept timings) {
        ticks++;
        if (inFlight.isEmpty()) {
            return Optional.empty();
        }
        SlotAct act = inFlight.get();
        int waited = ticks - act.sentTick();
        int countedNow = counted.getAsInt();
        Optional<S> snapshot = countedNow >= act.answerAt() ? answer.apply(act.answerAt()) : Optional.empty();
        return switch (SlotAnswer.of(act.answerAt(), countedNow, snapshot, outcome)) {
            case Answered.Confirmed confirmed -> {
                failures = 0;
                yield Optional.of(end(act, waited, Timed.Outcome.CONFIRMED, timings));
            }
            case Answered.Refused refused -> Optional.of(failed(act, waited, Timed.Outcome.REFUSED, refused.why(), timings));
            case Answered.Unanswered unanswered -> Optional.of(unanswered(act, waited, unanswered.why(), realign, timings));
            case Answered.Waiting waiting -> waited < Answer.SLOT.deadlineTicks() ? Optional.empty()
                    : Optional.of(unanswered(act, waited, "expected its answer within " + Answer.SLOT.deadlineTicks() + " ticks; it didn't come",
                    realign, timings));
        };
    }

    /** The act awaiting its answer: the inventory is the server's of before it till then. */
    public Optional<SlotAct> inFlight() {
        return inFlight;
    }

    /**
     * Whether the routine may not click now: an act in flight, its clicks held off after one failed, or the inventory's
     * window not taking clicks - another is open, and the server would drop them unanswered.
     */
    public boolean busy(BooleanSupplier inventoryClickable) {
        return inFlight.isPresent() || ticks < heldUntil || !inventoryClickable.getAsBoolean();
    }

    /**
     * {@code step}'s clicks just sent, the last of them with the connection's clicks sent then {@code answerAt}: in flight
     * till its answer is in, then done if {@code outcome} - what the act was for - holds in its answer's snapshot.
     */
    public void sent(String step, int answerAt, Predicate<S> outcome) {
        if (inFlight.isPresent() || ticks < heldUntil) {
            throw new IllegalStateException(owner + ": " + step + " sent with " + inFlight.map(SlotAct::act).orElse("its clicks held off"));
        }
        inFlight = Optional.of(new SlotAct(step, answerAt, ticks));
        this.outcome = outcome;
    }

    /** Given up as never answered: the count re-aligned past it, so the next act's answer is its own. */
    private Ended unanswered(SlotAct act, int waited, String why, IntConsumer realign, Timings.Kept timings) {
        realign.accept(act.answerAt());
        return failed(act, waited, Timed.Outcome.UNANSWERED, why, timings);
    }

    private Ended failed(SlotAct act, int waited, Timed.Outcome answer, String why, Timings.Kept timings) {
        Ended ended = end(act, waited, answer, timings);
        failures++;
        int off = Math.min(MOST_HELD_OFF, Answer.SLOT.deadlineTicks() << Math.min(failures - 1, 8));
        heldUntil = ticks + off;
        LOG.warn("{}: step '{}' failed - {}; {} in a row, nothing clicked for {} ticks", owner, act.act(), why, failures, off);
        return ended;
    }

    private Ended end(SlotAct act, int waited, Timed.Outcome answer, Timings.Kept timings) {
        timings.timed(act.act(), "slot", Answer.SLOT.expectedTicks(), waited, answer);
        inFlight = Optional.empty();
        outcome = s -> false;
        return new Ended(act, answer);
    }
}
