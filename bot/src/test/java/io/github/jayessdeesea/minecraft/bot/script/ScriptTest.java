package io.github.jayessdeesea.minecraft.bot.script;

import io.github.jayessdeesea.minecraft.bot.Hands;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScriptTest {

    private final List<String> done = new ArrayList<>();

    @Test
    void eachStepWaitsForWhatConfirmsItNotForTime() {
        AtomicBoolean opened = new AtomicBoolean();
        Script script = new Script("Alice", List.of(
                new Script.Step("open the chest", () -> done.add("useBlock"),
                        new Script.Expect("the chest's window", opened::get), 40),
                new Script.Step("take the sword", () -> done.add("quickMove"),
                        new Script.Expect("a sword in the inventory", () -> true), 40)));

        script.tick(); // acts
        for (int i = 0; i < 10; i++) {
            assertEquals(new Script.Status.Running(), script.tick(), "waits as long as it takes, within the deadline");
        }
        assertEquals(List.of("useBlock"), done, "and doesn't move on meanwhile");

        opened.set(true);
        script.tick(); // confirmed
        script.tick(); // next step acts
        assertEquals(new Script.Status.Done(), script.tick());
        assertEquals(List.of("useBlock", "quickMove"), done);
    }

    @Test
    void aDeadlineMissedFailsLoudlyWithWhatWasExpected() {
        Script script = new Script("Alice", List.of(
                new Script.Step("smelt", () -> { }, new Script.Expect("charcoal in the furnace", () -> false), 5)));

        Script.Status status = new Script.Status.Running();
        for (int i = 0; i < 10 && status instanceof Script.Status.Running; i++) {
            status = script.tick();
        }

        assertEquals(new Script.Status.Failed("smelt", "expected charcoal in the furnace within 5 ticks; it didn't come"), status);
    }

    @Test
    void aStepAlreadyDoneIsSkippedAndOneThatCantStartFails() {
        Script skipping = new Script("Alice", List.of(
                new Script.Step("craft a table", () -> true, () -> done.add("craft"), new Script.Expect("a table", () -> true), 40)));
        assertEquals(new Script.Status.Done(), skipping.tick());
        assertEquals(List.of(), done);

        Script missing = new Script("Alice", List.of(new Script.Step("place it", () -> {
            throw new IllegalStateException("no crafting table in the inventory");
        }, new Script.Expect("the table placed", () -> true), 40)));
        assertEquals(new Script.Status.Failed("place it", "couldn't start: no crafting table in the inventory"), missing.tick());
    }

    @Test
    void anAnswerThatRulesTheStepOutFailsItAtOnce() {
        AtomicBoolean wrongWindow = new AtomicBoolean();
        Script script = new Script("Alice", List.of(new Script.Step("open the table", () -> { },
                new Script.Expect("the crafting table's window", () -> {
                    if (wrongWindow.get()) {
                        throw new IllegalStateException("a furnace's window opened instead");
                    }
                    return false;
                }), 40)));

        script.tick();
        script.tick();
        wrongWindow.set(true);

        assertEquals(new Script.Status.Failed("open the table", "after 2 ticks: a furnace's window opened instead"), script.tick());
    }

    @Test
    void aGuardThatStopsHoldingInterruptsWithoutFaultAndARerunResumes() {
        AtomicBoolean clear = new AtomicBoolean(true);
        AtomicInteger planks = new AtomicInteger();
        Supplier<Script> script = () -> new Script("Alice", List.of(
                new Script.Step("planks", () -> planks.get() > 0, () -> done.add("planks"),
                        new Script.Expect("planks", () -> {
                            planks.set(4);
                            return true;
                        }), 40),
                new Script.Step("table", () -> done.add("table"), new Script.Expect("a table", () -> false), 40)),
                List.of(new Script.Guard("a hostile near", clear::get)));

        Script first = script.get();
        first.tick(); // planks
        first.tick(); // confirmed
        first.tick(); // table
        clear.set(false);
        assertEquals(new Script.Status.Interrupted("table", "a hostile near"), first.tick());

        clear.set(true);
        Script second = script.get();
        second.tick(); // planks already there: skipped
        second.tick(); // table
        assertEquals(List.of("planks", "table", "table"), done, "the re-run picks up at the table");
    }

    @Test
    void aRepeatStepGoesRoundUntilItsGoalHoldsEachRoundConfirmed() {
        AtomicInteger torches = new AtomicInteger();
        AtomicInteger before = new AtomicInteger();
        Script script = new Script("Alice", List.of(Script.Step.until("craft 12 torches", () -> torches.get() >= 12, () -> {
            before.set(torches.get());
            done.add("craft");
        }, new Script.Expect("more torches", () -> {
            torches.set(before.get() + 4); // the server's answer
            return true;
        }), 40)));

        Script.Status status = new Script.Status.Running();
        for (int i = 0; i < 20 && status instanceof Script.Status.Running; i++) {
            status = script.tick();
        }

        assertEquals(new Script.Status.Done(), status);
        assertEquals(List.of("craft", "craft", "craft"), done);
    }

    @Test
    void everyStepNeedsADeadline() {
        assertThrows(IllegalArgumentException.class,
                () -> new Script.Step("wait forever", () -> { }, new Script.Expect("anything", () -> false), 0));
    }

    // Timed acts: the answer's ticks are counted from the act, which is tick 1 of a step ready at once.

    private final AtomicInteger tick = new AtomicInteger();
    private final Timings.Kept timings = new Timings.Kept(Hands.Routine.BUILDER);

    /** Ticks {@code script} until it ends or {@code most} ticks have gone, counting them in {@link #tick}. */
    private Script.Status run(Script script, int most) {
        Script.Status status = new Script.Status.Running();
        while (tick.get() < most && status instanceof Script.Status.Running) {
            tick.incrementAndGet();
            status = script.tick();
        }
        return status;
    }

    /** A placement expected in 4 ticks, answered {@code answeredAfter} ticks after it was sent. */
    private Script placement(int answeredAfter, int deadline) {
        AtomicInteger sentAt = new AtomicInteger();
        return new Script("Alice", List.of(new Script.Step("place the wall", () -> sentAt.set(tick.get()),
                new Script.Expect("the block's update", () -> tick.get() - sentAt.get() >= answeredAfter, 0, 4, "place"), deadline)),
                List.of(), timings);
    }

    @Test
    void anActAnsweredInTimeIsTimedConfirmed() {
        assertEquals(new Script.Status.Done(), run(placement(4, 40), 100));
        assertEquals(List.of(new Timed("BUILDER", "place the wall", "place", 4, 4, Timed.Outcome.CONFIRMED)), timings.takeTimings());
        assertEquals(List.of(), timings.takeTimings(), "taken once");
    }

    @Test
    void anActAnsweredLateIsConfirmedAllTheSameItsTicksPastTheFactor() {
        assertEquals(new Script.Status.Done(), run(placement(6, 40), 100), "late is not failed: an expected time never finishes");
        Timed late = timings.takeTimings().getFirst();
        assertEquals(new Timed("BUILDER", "place the wall", "place", 4, 6, Timed.Outcome.CONFIRMED), late);
        assertTrue(late.ticks() > 1.25 * late.expectedTicks());
    }

    @Test
    void anActNeverAnsweredFailsAtItsDeadlineAndIsTimedUnanswered() {
        assertEquals(new Script.Status.Failed("place the wall", "expected the block's update within 10 ticks; it didn't come"),
                run(placement(1_000, 10), 100));
        assertEquals(List.of(new Timed("BUILDER", "place the wall", "place", 4, 10, Timed.Outcome.UNANSWERED)), timings.takeTimings());
    }

    @Test
    void anActRefusedFailsAtOnceAndIsTimedRefused() {
        AtomicInteger sentAt = new AtomicInteger();
        Script script = new Script("Alice", List.of(new Script.Step("place the wall", () -> sentAt.set(tick.get()),
                new Script.Expect("the block's update", () -> {
                    if (tick.get() - sentAt.get() >= 2) {
                        throw new IllegalStateException("processed, and the cell holds air");
                    }
                    return false;
                }, 0, 4, "place"), 40)), List.of(), timings);
        assertEquals(new Script.Status.Failed("place the wall", "after 2 ticks: processed, and the cell holds air"), run(script, 100));
        assertEquals(List.of(new Timed("BUILDER", "place the wall", "place", 4, 2, Timed.Outcome.REFUSED)), timings.takeTimings());
    }

    @Test
    void anActWithNoExpectedTimeIsNotTimed() {
        Script script = new Script("Alice", List.of(new Script.Step("open the chest", () -> { },
                new Script.Expect("the chest's window", () -> true), 40)), List.of(), timings);
        assertEquals(new Script.Status.Done(), run(script, 100));
        assertEquals(List.of(), timings.takeTimings());
    }

    @Test
    void anExpectedTimeWithNoTimingsToRecordItIsRefusedBeforeAnythingIsSent() {
        List<Script.Step> steps = List.of(new Script.Step("place the wall", () -> done.add("place"),
                new Script.Expect("the block's update", () -> true, 0, 4, "place"), 40));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> run(new Script("Alice", steps), 100));
        assertEquals("step place the wall: place expected in 4 ticks, and the script has no timings to record it in", e.getMessage());
        assertEquals(List.of(), done, "nothing sent");
    }

    /** A step that says what confirms it only as it acts can't be checked before: it fails as it acts, the packet sent. */
    @Test
    void anExpectedTimeSaidOnlyAsItActsWithNoTimingsFailsTheStepAsItActs() {
        Script script = new Script("Alice", List.of(Script.Step.untilEach("place the wall", () -> false, () -> {
            done.add("place");
            return new Script.Expect("the block's update", () -> true, 0, 4, "place");
        }, 40)));
        assertEquals(new Script.Status.Failed("place the wall",
                "couldn't start: place expected in 4 ticks, and the script has no timings to record it in"), run(script, 100));
    }

    @Test
    void anExpectedTimeNamesItsAct() {
        assertThrows(IllegalArgumentException.class, () -> new Script.Expect("the block's update", () -> true, 0, 4, ""));
        assertThrows(IllegalArgumentException.class, () -> new Script.Expect("the block's update", () -> true, 0, 4, " "));
    }

    /** A dig whose break time is over at tick {@code readyAt}, its block's update {@code answeredAfter} ticks after the finish. */
    private Script dig(int readyAt, int answeredAfter, int deadline) {
        AtomicInteger sentAt = new AtomicInteger();
        return new Script("Alice", List.of(new Script.Step("dig the stone", () -> {
            sentAt.set(tick.get());
            done.add("finish at " + tick.get());
        }, new Script.Expect("the stone gone", () -> tick.get() - sentAt.get() >= answeredAfter, 0, 3, "dig"), deadline)
                .whenReady(() -> tick.get() >= readyAt)), List.of(), timings);
    }

    @Test
    void aStepActsOnTheTickItsPreconditionHoldsAndTimesItsAnswerFromTheAct() {
        assertEquals(new Script.Status.Done(), run(dig(5, 3, 40), 100));
        assertEquals(List.of("finish at 5"), done, "not before its break time is over");
        assertEquals(List.of(new Timed("BUILDER", "dig the stone", "dig", 3, 3, Timed.Outcome.CONFIRMED)), timings.takeTimings(),
                "the break time is the precondition, not part of the answer's time");
    }

    @Test
    void aPreconditionThatNeverHoldsFailsTheStepAtItsDeadline() {
        Script.Status status = run(dig(1_000, 3, 20), 100);
        assertEquals("dig the stone", ((Script.Status.Failed) status).step());
        assertEquals(21, tick.get(), "20 ticks waited, as a step that acted at once and was never answered");
        assertEquals(List.of(), done, "it never acted");
        assertEquals(List.of(), timings.takeTimings(), "no act, nothing timed");
    }

    @Test
    void theAnswerIsWaitedForItsWholeDeadlineFromTheAct() {
        Script.Status status = run(dig(15, 1_000, 20), 100);
        assertEquals(new Script.Status.Failed("dig the stone", "expected the stone gone within 20 ticks; it didn't come"), status);
        assertEquals(35, tick.get(), "20 ticks from the act at 15: the wait for ready is bounded apart");
        assertEquals(List.of(new Timed("BUILDER", "dig the stone", "dig", 3, 20, Timed.Outcome.UNANSWERED)), timings.takeTimings());
    }

    @Test
    void aStepNeverActsOnceItsDeadlineHasPassedThoughReadyThen() {
        Script.Status status = run(dig(21, 1_000, 20), 100);
        assertEquals(new Script.Status.Failed("dig the stone", "not ready to act within 20 ticks"), status);
        assertEquals(21, tick.get());
        assertEquals(List.of(), done, "nothing sent");
    }

    @Test
    void theWaitForReadyIsNotChargedToTheExpectationsOwnDeadline() {
        AtomicInteger sentAt = new AtomicInteger();
        Script script = new Script("Alice", List.of(new Script.Step("dig the stone", () -> sentAt.set(tick.get()),
                new Script.Expect("the stone gone", () -> tick.get() - sentAt.get() >= 3, 5, 3, "dig"), 40)
                .whenReady(() -> tick.get() > 10)), List.of(), timings);
        assertEquals(new Script.Status.Done(), run(script, 100));
        assertEquals(List.of(new Timed("BUILDER", "dig the stone", "dig", 3, 3, Timed.Outcome.CONFIRMED)), timings.takeTimings());
    }

    @Test
    void guardsAreCheckedWhileAStepWaitsForItsPrecondition() {
        AtomicBoolean clear = new AtomicBoolean(true);
        Script script = new Script("Alice", List.of(new Script.Step("dig the stone", () -> done.add("finish"),
                new Script.Expect("the stone gone", () -> true), 40).whenReady(() -> false)),
                List.of(new Script.Guard("a hostile near", clear::get)));
        run(script, 3);
        clear.set(false);
        assertEquals(new Script.Status.Interrupted("dig the stone", "a hostile near"), script.tick());
        assertEquals(List.of(), done);
    }
}
