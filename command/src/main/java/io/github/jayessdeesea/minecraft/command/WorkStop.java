package io.github.jayessdeesea.minecraft.command;

import java.util.Optional;

/**
 * A squad's work stopped where its drills can't go on - its stairs at cut {@code step} over a hollow they can't floor -
 * on the objective it was met on ({@code on}), and {@code why}, as the squad's CANTCO says it. Held till the stairs pass
 * that step or another objective is given: said once up the chain, and the squad's report while it stands.
 */
public record WorkStop(Objective on, int step, String why) {

    /** What the squad's work said this cycle: stopped at a step, cut to a step, or nothing to go by. */
    public sealed interface Word {
        /** Stopped at cut {@code step}, and {@code why} as the squad says it. */
        record Stopped(int step, String why) implements Word {
        }

        /** Its furthest cutter at cut {@code step}: {@link Integer#MAX_VALUE} for stairs cut to the bottom. */
        record CutTo(int step) implements Word {
        }

        /** Nobody on the stairs, or a stop the shaft's own path says. */
        record None() implements Word {
        }
    }

    /**
     * The stop held after {@code word}, said on {@code on} while the squad's objective is {@code current}: a word on
     * another objective than the current one is a stale cycle's and adds nothing; a stop held on another objective is
     * gone. Stopped at the held step holds it as it was, whatever its words now say; at another step it is a new stop.
     * Cut past the held step clears it; cut to it or short of it - a cutter waiting behind - or nothing said, holds it.
     */
    public static Optional<WorkStop> next(Optional<WorkStop> held, Objective current, Objective on, Word word) {
        Optional<WorkStop> standing = held.filter(h -> h.on().equals(current));
        if (!on.equals(current)) {
            return standing;
        }
        return switch (word) {
            case Word.Stopped(int step, String why) -> standing.filter(h -> h.step() == step).or(() -> Optional.of(new WorkStop(on, step, why)));
            case Word.CutTo(int step) -> standing.filter(h -> step <= h.step());
            case Word.None() -> standing;
        };
    }

    /** Whether the stop {@code next} is to be said up the chain: one there that isn't the one held. */
    public static boolean said(Optional<WorkStop> held, Optional<WorkStop> next) {
        return next.isPresent() && !next.equals(held);
    }
}
