package io.github.jayessdeesea.minecraft.bot.script;

import io.github.jayessdeesea.minecraft.command.telemetry.Act;

import java.util.Map;
import java.util.Optional;

/**
 * An act with an expected time and the server's answer to it, as a {@link Script} saw it: what was expected, how many
 * ticks the answer took from the act, and what the answer was.
 *
 * @param routine       the routine whose script it was - a {@code Hands.Routine}'s name
 * @param step          the step that acted
 * @param act           what was done, for the count by kind of act: "place", "slot"
 * @param expectedTicks the ticks the answer was expected in, more than 0
 * @param ticks         the ticks from the act to the answer, or to the deadline that came instead
 * @param outcome       the answer
 */
public record Timed(String routine, String step, String act, int expectedTicks, int ticks, Outcome outcome) {

    /**
     * What answered the act, by the word the store keeps: a confirmed answer's is {@link Act#CONFIRMED}, the one word
     * {@link Act.Note#overrun()} reads, so the two can't drift apart.
     */
    public enum Outcome {
        /** What the step waited for came. */
        CONFIRMED(Act.CONFIRMED),
        /** What came instead ruled the step out. */
        REFUSED("refused"),
        /** Nothing came by the step's deadline. */
        UNANSWERED("unanswered");

        private final String stored;

        Outcome(String stored) {
            this.stored = stored;
        }

        /** The word the act's {@code answer} column keeps. */
        public String stored() {
            return stored;
        }
    }

    /** As an {@link Act.Kind#STEP} act: the act as its item, the step in its detail, its answer and both times in their own columns. */
    public Act.Note note() {
        return new Act.Note(Act.Kind.STEP, act, "", "", 1, Optional.empty(), routine, Map.of("step", step),
                expectedTicks, ticks, outcome.stored());
    }
}
