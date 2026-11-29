package io.github.jayessdeesea.minecraft.landing;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static io.github.jayessdeesea.minecraft.landing.Fixtures.RUN;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.T0;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.batchId;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.id;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.sha;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.stacked;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link Triage}'s decisions (backlog/landing-batches.md, "What a failure hands over"): a failed ref's 14 days and its
 * item on main, the last ten batches' logs, and the audit's notes of the last 24 hours, one line each.
 */
class TriageTest {

    @Test
    void aFailedRefGoesAtFourteenDaysUnlessItsItemIsOnMain() {
        assertFalse(Triage.failedRefGoes(T0, false, T0.plus(Duration.ofDays(14)).minusSeconds(1)));
        assertTrue(Triage.failedRefGoes(T0, false, T0.plus(Duration.ofDays(14))));
        assertFalse(Triage.failedRefGoes(T0, true, T0.plus(Duration.ofDays(400))));
        assertEquals(Optional.empty(), Triage.failedAt(id(9), List.of()), "no Failed: the shell ages it by its commit");
    }

    @Test
    void theLastTenBatchesLogsAreKept() {
        List<JournalRecord> journal = new ArrayList<>();
        for (int b = 1; b <= 11; b++) {
            journal.addAll(stacked(b, b));
        }
        List<BatchId> kept = Triage.keptBatches(journal);
        assertEquals(10, kept.size());
        assertEquals(batchId(2), kept.getFirst());
        assertEquals(batchId(11), kept.getLast());
        assertEquals("3-tests.log", Triage.logName(3, Scope.TESTS));
    }

    /** A flake, a batch of two with no verdict and a culprit no waiter heard: a line each, oldest first. */
    @Test
    void eachNoteIsOneLine() {
        List<JournalRecord> journal = new ArrayList<>(stacked(1, 1));
        journal.add(new JournalRecord.Probe(RUN, T0, sha(101), Scope.WHOLE, List.of()));
        journal.add(new JournalRecord.Probed(RUN, T0, false, List.of("a.ATest"), List.of(), List.of()));
        journal.add(new JournalRecord.Probe(RUN, T0, sha(101), Scope.TESTS, List.of("a.ATest")));
        journal.add(new JournalRecord.Probed(RUN, T0, true, List.of(), List.of(), List.of()));
        journal.add(new JournalRecord.Flake(RUN, T0.plusSeconds(1), sha(101), List.of("a.ATest")));
        journal.addAll(stacked(2, 2, 3));
        journal.add(new JournalRecord.Fault(RUN, T0.plusSeconds(2), FaultKind.NO_VERDICT, null, "batch came to no verdict\n"
                + "more", batchId(2)));
        journal.addAll(stacked(3, 4));
        journal.add(new JournalRecord.Failed(RUN, T0.plusSeconds(3), id(4), FailReason.BUILD_FAILED, "red"));
        List<String> notes = Triage.notes(journal, T0.plus(Duration.ofHours(1)), e -> true);
        assertEquals(List.of(
                "[Triage] 2026-11-26T12:00:01Z flake: batch " + batchId(1) + ", " + sha(101)
                        + " red whole, passed on [a.ATest]",
                "[Triage] 2026-11-26T12:00:02Z no verdict: batch " + batchId(2) + " of 2: batch came to no verdict",
                "[Triage] 2026-11-26T12:00:03Z waiter gone: " + id(4) + " charged in batch " + batchId(3)
                        + ", landing state " + id(4)), notes);
        assertEquals(2, Triage.notes(journal, T0.plus(Duration.ofHours(1)), e -> false).size(), "a waiter heard it");
        assertEquals(List.of(), Triage.notes(journal, T0.plusSeconds(3).plus(Duration.ofHours(24)).plusSeconds(1),
                e -> true), "none older than 24 hours");
    }

    /** A batch of one ended by a stall is its entry's strikes, as before batches; main moved under a push is no probe's. */
    @Test
    void aBatchOfOnesStallAndAMovedMainAreNoNote() {
        List<JournalRecord> journal = new ArrayList<>(stacked(1, 1));
        journal.add(new JournalRecord.Fault(RUN, T0, FaultKind.VERIFY_STALLED, id(1), "stalled", batchId(1)));
        journal.addAll(stacked(2, 2, 3));
        journal.add(new JournalRecord.Fault(RUN, T0, FaultKind.OUTSIDE_PUSH, null, "main moved", batchId(2)));
        assertEquals(List.of(), Triage.notes(journal, T0, e -> true));
    }
}
