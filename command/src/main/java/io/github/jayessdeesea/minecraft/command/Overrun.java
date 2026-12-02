package io.github.jayessdeesea.minecraft.command;

import java.util.Optional;

/**
 * An act that took longer than {@link #FACTOR} times its expected time (docs/conventions.md, "An expected time flags;
 * it never finishes"): a flag to dig into, never what ends a wait - only a deadline fails one. The landing queue keeps
 * its own copy of the factor, since {@code landing} depends on nothing of the force; {@code ArchitectureTest} holds the
 * two equal.
 *
 * @param act           what was done - a placement, a slot's change - awaiting the server's answer
 * @param expectedTicks the ticks it was expected to take
 * @param ticks         the ticks it took
 */
public record Overrun(String act, int expectedTicks, int ticks) {

    /** Over this times expected is an overrun: strictly over, as the landing queue's. */
    public static final double FACTOR = 1.25;

    /**
     * {@code act}'s overrun, when it took {@code ticks} against {@code expected}: present only when an expected time is
     * stated - more than 0 - and strictly exceeded by {@link #FACTOR} times.
     *
     * @throws IllegalArgumentException for a negative expected time: no act is expected to take less than none
     */
    public static Optional<Overrun> of(String act, int expected, int ticks) {
        if (expected < 0) {
            throw new IllegalArgumentException(act + " expected in " + expected + " ticks: an expected time is never negative");
        }
        return expected > 0 && ticks > FACTOR * expected ? Optional.of(new Overrun(act, expected, ticks)) : Optional.empty();
    }

    /** "[Overrun] Alice's place took 6 ticks, over 1.25 x the 4 expected": the tag the landing queue's lines carry too. */
    public String line(String owner) {
        return "[Overrun] " + owner + "'s " + act + " took " + ticks + " ticks, over " + FACTOR + " x the " + expectedTicks + " expected";
    }
}
