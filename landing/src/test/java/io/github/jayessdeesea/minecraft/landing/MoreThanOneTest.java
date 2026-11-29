package io.github.jayessdeesea.minecraft.landing;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static io.github.jayessdeesea.minecraft.landing.Fixtures.T0;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.batchId;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.failed;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.fault;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.id;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.journal;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.landed;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.passed;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.probe;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.red;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.sha;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.stacked;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.verified;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The integrator's step and the waiter's line once a batch holds more than one (backlog/landing-batches.md, commit 6):
 * at a largest batch of more than one, an entry whose last batch was of more than one is not taken up first and alone -
 * the batch is resumed, or, over, its members re-formed; at 1, commit 5's rule stands. A batch's fault with no entry is
 * its members' newest fault and, main moved under its push, counts toward the halt.
 */
class MoreThanOneTest {

    private static final Policy EIGHT = new Policy(8, false);
    private static final Policy ONE = new Policy(1, false);

    private static Step next(List<JournalRecord> journal, Set<EntryId> queued, Policy policy) {
        return Integrator.next(new Snapshot(journal, landed(), queued, Set.of(), T0.plus(Duration.ofHours(1)),
                Map.of()), policy);
    }

    /** At 1, an attempted entry is formed first and alone, whatever batch it was attempted in: commit 5's rule. */
    @Test
    void atOneAnAttemptedEntryGoesFirst() {
        assertEquals(new Step.Form(List.of(id(2)), Optional.empty()),
                next(journal(stacked(1, 2, 3), probe(103, Scope.WHOLE), red("a.ATest")), Set.of(id(1), id(2), id(3)),
                        ONE));
    }

    /**
     * Above 1, a batch of more than one left with no probe - a run that died before one, no try - sends its members
     * next alone, where tries count: a crash that repeats there is bounded.
     */
    @Test
    void aBatchLeftWithNoProbeSendsItsMembersAlone() {
        assertEquals(new Step.Form(List.of(id(1)), Optional.of("in a batch left with no probe")),
                next(journal(stacked(1, 1, 2)), Set.of(id(1), id(2)), EIGHT));
    }

    /** A batch's fault, then a later probe of the batch taken up again: the waiter is back to its verify. */
    @Test
    void aBatchsFaultPastWhichTheSearchWentOnIsNotNewest() {
        Instant started = T0.plus(Duration.ofMinutes(20));
        List<JournalRecord> journal = journal(stacked(1, 1, 2, 3), probe(103, Scope.WHOLE), red("a.ATest"),
                probe(101, Scope.TESTS, "a.ATest"), fault(FaultKind.VERIFY_NO_RESULT, 0, 1, 5),
                probe(101, Scope.TESTS, "a.ATest"));
        VerifyProgress running = new VerifyProgress(Optional.of(batchId(1)), List.of(id(1), id(2), id(3)), sha(101),
                started, started, started, 10, Duration.ofMinutes(10), Duration.ofMinutes(90),
                new MavenProgress(Optional.of("bot"), 5, 7, 61, 0), Optional.empty());
        String text = Waiting.line(id(3), new EntryState.Verifying(1), journal, Optional.of(running), Optional.empty(),
                List.of(), 8, started.plusSeconds(30)).text();
        assertTrue(text.contains("verifying, attempt 1, batch " + batchId(1) + ", 3 of 3"), text);
        String before = Waiting.line(id(3), new EntryState.Verifying(1), journal.subList(0, journal.size() - 1),
                Optional.empty(), Optional.empty(), List.of(), 8, started).text();
        assertTrue(before.contains("[Fault] VERIFY_NO_RESULT"), before);
    }

    /** Above 1, the culprit charged: the rest join the next batch with whoever queued, oldest first. */
    @Test
    void theRestOfAChargedBatchJoinTheNext() {
        assertEquals(new Step.Form(List.of(id(1), id(3), id(4)), Optional.empty()),
                next(journal(stacked(1, 1, 2, 3), probe(103, Scope.WHOLE), red("a.ATest"),
                        probe(101, Scope.TESTS, "a.ATest"), passed(), probe(102, Scope.TESTS, "a.ATest"), red("a.ATest"),
                        failed(2)), Set.of(id(1), id(3), id(4)), EIGHT));
    }

    /** The step on main at {@code main}. */
    private static Step nextOn(int main, List<JournalRecord> journal, Set<EntryId> queued) {
        return Integrator.next(new Snapshot(journal, landed(), queued, Set.of(), T0.plus(Duration.ofHours(1)), Map.of(),
                Optional.of(sha(main))), EIGHT);
    }

    /** Above 1, a batch whose search is under way when the run ended is resumed where its records leave it. */
    @Test
    void anOpenBatchIsResumed() {
        assertEquals(new Step.Resume(batchId(1)),
                nextOn(1, journal(stacked(1, 1, 2), probe(102, Scope.WHOLE), red("a.ATest")), Set.of(id(1), id(2))));
    }

    /** Main moved under an open batch: over, its members formed again on the new main. */
    @Test
    void anOpenBatchMainMovedUnderIsFormedAgain() {
        assertEquals(new Step.Form(List.of(id(1), id(2)), Optional.empty()),
                nextOn(9, journal(stacked(1, 1, 2), probe(102, Scope.WHOLE), red("a.ATest")), Set.of(id(1), id(2))));
    }

    /**
     * A run that died mid-probe: resumed, to say no verdict; once said, each member goes alone, oldest first.
     */
    @Test
    void aProbeWithNoAnswerIsResumedToSayNoVerdictThenTheMembersGoAlone() {
        List<JournalRecord> died = journal(stacked(1, 1, 2), probe(102, Scope.WHOLE));
        assertEquals(new Step.Resume(batchId(1)), nextOn(1, died, Set.of(id(1), id(2))));
        assertEquals(new Step.Form(List.of(id(1)), Optional.of("in a probe with no verdict")),
                nextOn(1, journal(died, fault(FaultKind.NO_VERDICT, 0, 1, 5)), Set.of(id(1), id(2))));
    }

    /** A batch its records leave open, with no word on main to resume it on, is refused, not guessed at. */
    @Test
    void anOpenBatchWithNoWordOnMainIsRefused() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> next(
                journal(stacked(1, 1, 2), probe(102, Scope.WHOLE), red("a.ATest")), Set.of(id(1), id(2)), EIGHT));
    }

    /** An integrator's fault on a probe: backed off, then the same batch taken up - not formed again. */
    @Test
    void aProbesIntegratorFaultResumesAfterTheBackOff() {
        assertEquals(new Step.Resume(batchId(1)), nextOn(1, journal(stacked(1, 1, 2), probe(102, Scope.WHOLE),
                fault(FaultKind.VERIFY_NO_RESULT, 0, 1, 5)), Set.of(id(1), id(2))));
    }

    /** Main moved under three batches' pushes running: halted, no member charged. */
    @Test
    void threeMainMovesUnderBatchesRunningHalt() {
        List<JournalRecord> journal = journal(
                stacked(1, 1, 2), probe(102, Scope.WHOLE), passed(), verified(1, 101), verified(2, 102),
                fault(FaultKind.OUTSIDE_PUSH, 0, 1, 1),
                stacked(2, 1, 2), probe(102, Scope.WHOLE), passed(), fault(FaultKind.OUTSIDE_PUSH, 0, 2, 2),
                stacked(3, 1, 2), probe(102, Scope.WHOLE), passed(), fault(FaultKind.OUTSIDE_PUSH, 0, 3, 3));
        Step step = next(journal, Set.of(id(1), id(2)), EIGHT);
        assertEquals("Halt", step.getClass().getSimpleName(), step.toString());
    }

    /** A batch's fault with no entry is the newest thing said of each member: no strikes, which are an entry's. */
    @Test
    void aBatchsFaultIsItsMembersNewest() {
        List<JournalRecord> journal = journal(stacked(1, 1, 2), probe(102, Scope.WHOLE),
                fault(FaultKind.VERIFY_STALLED, 0, 1, 5));
        String text = Waiting.line(id(2), new EntryState.Verifying(1), journal, Optional.empty(), Optional.empty(),
                List.of(), 8, T0.plus(Duration.ofMinutes(6))).text();
        assertTrue(text.contains("[Fault] VERIFY_STALLED"), text);
        assertTrue(!text.contains(" of 2"), text);
    }

    /** A member's verify says its batch and its place in it. */
    @Test
    void aMembersVerifyNamesItsBatchAndPlace() {
        Instant started = T0.plus(Duration.ofMinutes(1));
        VerifyProgress running = new VerifyProgress(Optional.of(batchId(1)), List.of(id(1), id(2), id(3)), sha(103),
                started, started, started, 10, Duration.ofMinutes(10), Duration.ofMinutes(90),
                new MavenProgress(Optional.of("bot"), 5, 7, 61, 0), Optional.empty());
        String text = Waiting.line(id(2), new EntryState.Verifying(1), journal(stacked(1, 1, 2, 3)), Optional.of(running),
                Optional.empty(), List.of(), 8, started.plusSeconds(30)).text();
        assertTrue(text.contains("batch " + batchId(1) + ", 2 of 3"), text);
    }
}
