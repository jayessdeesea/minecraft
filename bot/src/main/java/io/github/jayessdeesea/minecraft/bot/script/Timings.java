package io.github.jayessdeesea.minecraft.bot.script;

import io.github.jayessdeesea.minecraft.bot.Hands;

import java.util.ArrayList;
import java.util.List;

/**
 * A routine's timed acts - each act with an expected time, and its answer - recorded by its scripts on the soldier's
 * tick, for the tick to take ({@link #takeTimings}) and the shell to log and stamp. Tick thread only.
 */
public interface Timings {

    /** The acts timed since the last take, oldest first; none taken twice. */
    List<Timed> takeTimings();

    /**
     * The timed acts of the routine holding the hands as {@code routine}, kept till taken: one a routine, shared with
     * what it works through, as its {@code Acts.Kept} is.
     */
    final class Kept implements Timings {

        private final String routine;
        private final List<Timed> timed = new ArrayList<>();

        public Kept(Hands.Routine routine) {
            this(routine.name());
        }

        /** The timed acts of {@code routine}, named for one no {@code Hands.Routine} holds the hands for: a route's own. */
        public Kept(String routine) {
            this.routine = routine;
        }

        /** {@code step}'s {@code act}, expected in {@code expectedTicks}, answered {@code outcome} after {@code ticks}. */
        public void timed(String step, String act, int expectedTicks, int ticks, Timed.Outcome outcome) {
            timed.add(new Timed(routine, step, act, expectedTicks, ticks, outcome));
        }

        @Override
        public List<Timed> takeTimings() {
            List<Timed> taken = List.copyOf(timed);
            timed.clear();
            return taken;
        }
    }
}
