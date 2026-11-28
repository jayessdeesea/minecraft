package io.github.jayessdeesea.minecraft.app;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.NoSuchElementException;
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

    @Test
    void theVmFailingIsNotCaught() {
        assertThrows(StackOverflowError.class, () -> faults.run("a tick", () -> {
            throw new StackOverflowError();
        }));
    }
}
