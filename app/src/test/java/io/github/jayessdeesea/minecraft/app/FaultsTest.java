package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.telemetry.Incident;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FaultsTest {

    private long now;
    private final Faults faults = new Faults(() -> now);

    @Test
    void aTaskThatFailsRunsAgainNextTick() {
        AtomicInteger runs = new AtomicInteger();
        Runnable task = faults.guard("the squad loop", () -> {
            if (runs.incrementAndGet() == 1) {
                throw new NoSuchElementException("No value present");
            }
        });

        task.run();
        task.run();

        assertEquals(2, runs.get(), "the fault didn't end it");
    }

    @Test
    void theReviewCountsEachFaultThenStartsAgain() {
        Runnable task = faults.guard("Alpha's orders", () -> {
            throw new IllegalStateException("no SECURE objective");
        });
        for (int i = 0; i < 3; i++) {
            task.run();
            now += 1_000;
        }

        List<String> review = faults.review();

        assertEquals(1, review.size());
        assertTrue(review.getFirst().contains("Alpha's orders - IllegalStateException") && review.getFirst().endsWith("x3"), review.toString());
        assertEquals(List.of("  no faults"), faults.review());
    }

    private static final IllegalStateException REFUSED = new IllegalStateException("the store refused: HTTP 500");

    /** F1: a tick with nothing to try is no recovery - the fault lasts, and a failure after it is the same fault's. */
    @Test
    void aTickWithNothingToTryLeavesTheFaultStanding() {
        now = 0;
        faults.failed("telemetry's flush", REFUSED);
        assertEquals(1, faults.failures("telemetry's flush"));
        now = 5_000;
        assertFalse(faults.untried("telemetry's flush"), "no alarm inside the minute");
        assertEquals(1, faults.failures("telemetry's flush"), "still in the fault");
        now = 10_000;
        faults.failed("telemetry's flush", REFUSED);
        assertFalse(faults.untried("telemetry's flush"));
        assertEquals(2, faults.failures("telemetry's flush"), "counted on, not begun again");
    }

    /** F2: while nothing is tried, the fault standing is still alarmed once a minute. */
    @Test
    void aFaultStandingWithNothingTriedIsAlarmedOnceAMinute() {
        now = 0;
        faults.failed("telemetry's flush", REFUSED);
        now = 60_000;
        assertTrue(faults.untried("telemetry's flush"));
        now = 90_000;
        assertFalse(faults.untried("telemetry's flush"));
        now = 120_000;
        assertTrue(faults.untried("telemetry's flush"));
    }

    /** F3: nothing tried in no fault says nothing; a run through after a failure ends the fault. */
    @Test
    void nothingTriedInNoFaultIsNothingAndARunThroughEndsOne() {
        assertFalse(faults.untried("telemetry's flush"));
        assertEquals(0, faults.failures("telemetry's flush"));
        faults.failed("telemetry's flush", REFUSED);
        faults.ran("telemetry's flush");
        assertEquals(0, faults.failures("telemetry's flush"));
    }

    /** F4: a fault whose message carries its input is named by its caller: two inputs, one fault. */
    @Test
    void aFaultTheCallerNamesIsOneWhateverItsMessage() {
        faults.failed("rows - Activity", "its event dropped", new IllegalArgumentException("x"));
        faults.failed("rows - Activity", "its event dropped", new IllegalArgumentException("y"));
        assertEquals(2, faults.failures("rows - Activity"));
        assertEquals(List.of("  fault: rows - Activity - its event dropped x2"), faults.lines());
    }

    /** F5: a signature is where it was thrown and what it said. */
    @Test
    void aSignatureIsItsSiteAndItsMessage() {
        IllegalStateException e = new IllegalStateException("the store refused: HTTP 500");
        assertEquals(Faults.site(e) + " - " + e.getMessage(), Faults.signature(e));
        assertTrue(Faults.site(e).startsWith("IllegalStateException at FaultsTest."), Faults.site(e));
    }

    /** F6: two tasks failing by turns are two faults, neither begun again by the other. */
    @Test
    void twoTasksFailingByTurnsAreTwoFaults() {
        for (int i = 0; i < 2; i++) {
            faults.failed("A", "sig", new IllegalArgumentException("a"));
            faults.failed("B", "sig", new IllegalArgumentException("b"));
        }
        assertEquals(2, faults.failures("A"));
        assertEquals(2, faults.failures("B"));
    }

    /** F7: a fault never run through is alarmed in its minute, and never said to recover. */
    @Test
    void aFaultNeverRunThroughIsAlarmedAndNeverRecovers() {
        try (LogLines lines = new LogLines(Faults.class)) {
            for (long t : new long[]{0, 30_000, 60_000}) {
                now = t;
                faults.failed("rows - F7", "sig", new IllegalArgumentException("z"));
            }
            List<String> alarms = lines.containing("ALARM: rows - F7");
            assertEquals(1, alarms.size(), alarms.toString());
            assertTrue(alarms.getFirst().contains("3 times now"), alarms.getFirst());
            assertEquals(List.of(), lines.containing("rows - F7 runs again"));
        }
    }

    /** F8: kept with a journal, a fault's first failure is a row and its stack; its alarms and its recovery are rows alone. */
    @Test
    void withAJournalAFaultsLifeIsRowsItsFirstFailureItsStackToo() {
        List<Incident.Note> rows = new ArrayList<>();
        Faults journalled = new Faults(() -> now, rows::add);
        try (LogLines lines = new LogLines(Faults.class)) {
            now = 0;
            journalled.failed("Alice's tick", "sig", new IllegalArgumentException("a"));
            assertEquals(List.of("failed 1 0"), phases(rows), "the first failure, a row");
            assertEquals(1, lines.containing("Alice's tick failed").size(), "and its stack, as without");
            assertEquals(Incident.Kind.FAULT, rows.getFirst().kind());
            assertEquals("Alice's tick", rows.getFirst().what());
            assertEquals("sig", rows.getFirst().cause());
            assertEquals(Optional.empty(), rows.getFirst().at());
            now = 30_000;
            journalled.failed("Alice's tick", "sig", new IllegalArgumentException("a"));
            assertEquals(1, rows.size(), "within the minute: nothing");
            now = 60_000;
            journalled.failed("Alice's tick", "sig", new IllegalArgumentException("a"));
            assertEquals(List.of("failed 1 0", "alarm 3 60000"), phases(rows), "a minute on: an alarm, how often and how long");
            now = 125_000;
            assertTrue(journalled.untried("Alice's tick"));
            assertEquals("alarm 3 125000", phases(rows).getLast(), "untried a minute on: still an alarm");
            now = 130_000;
            journalled.ran("Alice's tick");
            assertEquals("recovered 3 130000", phases(rows).getLast());
            now = 140_000;
            journalled.failed("Alice's tick", "sig", new IllegalArgumentException("a"));
            journalled.failed("Alice's tick", "another", new IllegalStateException("b"));
            assertEquals(List.of("failed 1 0", "failed 1 0"), phases(rows).subList(4, 6), "a new fault, and a new signature: each failed");
            assertEquals(3, lines.containing("Alice's tick failed").size(), "each with its stack");
            assertEquals(List.of(), lines.containing("ALARM"), "an alarm is a row, not a line");
            assertEquals(List.of(), lines.containing("runs again"), "and so is the recovery");
        }
    }

    /** F9: the sink's own faults - the store they'd go to may be down - are lines as ever, no rows. */
    @Test
    void withNoJournalAlarmsAndRecoveriesAreLines() {
        try (LogLines lines = new LogLines(Faults.class)) {
            now = 0;
            faults.failed("telemetry's flush", "sig", new IllegalArgumentException("a"));
            now = 60_000;
            faults.failed("telemetry's flush", "sig", new IllegalArgumentException("a"));
            faults.ran("telemetry's flush");
            assertEquals(1, lines.containing("ALARM: telemetry's flush").size());
            assertEquals(1, lines.containing("telemetry's flush runs again").size());
        }
    }

    /** F10: the stack is in the log before the row is written; a row that can't be written is said once, and the task goes on. */
    @Test
    void theStackComesFirstAndARowThatCantBeWrittenIsSaidOnce() {
        try (LogLines lines = new LogLines(Faults.class)) {
            List<Integer> stacksSeenAtRow = new ArrayList<>();
            Faults journalled = new Faults(() -> now, n -> {
                stacksSeenAtRow.add(lines.containing("Alice's tick failed").size());
                throw new IllegalStateException("the journal refused");
            });
            AtomicInteger runs = new AtomicInteger();
            Runnable tick = journalled.guard("Alice's tick", () -> {
                runs.incrementAndGet();
                throw new IllegalArgumentException("bad read");
            });
            now = 0;
            tick.run();
            now = 60_000;
            tick.run();
            assertEquals(2, runs.get(), "a row that can't be written ends nothing");
            assertEquals(List.of(1, 1), stacksSeenAtRow, "the stack logged before the row was tried");
            assertEquals(1, lines.containing("Alice's tick failed").size(), "the stack, once");
            assertEquals(1, lines.containing("couldn't be written").size(), "a row unwritten, said once: " + lines.containing("row"));
        }
    }

    private static List<String> phases(List<Incident.Note> rows) {
        return rows.stream().map(n -> n.detail().get("phase") + " " + n.detail().get("count") + " " + n.heldMillis()).toList();
    }

    @Test
    void theVmFailingIsNotCaught() {
        assertThrows(StackOverflowError.class, () -> faults.run("a tick", () -> {
            throw new StackOverflowError();
        }));
    }
}
