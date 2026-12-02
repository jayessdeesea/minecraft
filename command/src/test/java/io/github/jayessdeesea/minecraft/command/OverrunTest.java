package io.github.jayessdeesea.minecraft.command;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** An act's time against its expected time: over 1.25 x is an overrun, which flags and never finishes (docs/conventions.md). */
class OverrunTest {

    private static void row(int expected, int ticks, boolean overrun) {
        assertEquals(overrun ? Optional.of(new Overrun("place", expected, ticks)) : Optional.empty(), Overrun.of("place", expected, ticks),
                "expected " + expected + ", took " + ticks);
    }

    @Test
    void overOneAndAQuarterTimesExpectedIsAnOverrun() {
        assertAll(
                () -> row(4, 4, false),   // on time
                () -> row(4, 5, false),   // 5 is exactly 1.25 x 4: strict, as the landing queue's
                () -> row(4, 6, true),
                () -> row(3, 4, true),    // 4 > 3.75
                () -> row(0, 500, false), // no expected time states none
                () -> row(40, 50, false), // exactly 1.25 x
                () -> row(40, 51, true));
    }

    @Test
    void aNegativeExpectedTimeIsAFault() {
        assertThrows(IllegalArgumentException.class, () -> Overrun.of("place", -1, 3));
    }

    @Test
    void itsLineSaysWhoseActAndBothTimes() {
        assertEquals("[Overrun] Alice's place took 6 ticks, over 1.25 x the 4 expected",
                Overrun.of("place", 4, 6).orElseThrow().line("Alice"));
    }
}
