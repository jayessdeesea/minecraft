package io.github.jayessdeesea.minecraft.landing;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** The integrator's next step, as {@link Integrator#next} chooses it; the shell carries it out, then asks again. */
public sealed interface Step {

    /** Attempt nothing; {@code record} whether {@code Halted} is yet to be written (the first time). */
    record Halt(String reason, boolean record) implements Step {
    }

    /**
     * Settle entry {@code id} as {@code outcome}: write its record if {@code record} (never for Landed - that is main's),
     * then delete its request and withdrawal refs.
     */
    record Settle(EntryId id, EntryState outcome, boolean record) implements Step {
        public Settle {
            if (!outcome.settled()) {
                throw new IllegalArgumentException("settling " + id + " as " + outcome);
            }
        }
    }

    /**
     * Form a batch of {@code members}, oldest first, and take it to its end: each candidate built on the one before,
     * the {@code Batch} header and the members' {@code Attempt}s, then its probes, its landing or its charge. With
     * {@code alone}, one entry gone alone, and why.
     */
    record Form(List<EntryId> members, Optional<String> alone) implements Step {
        public Form {
            members = List.copyOf(members);
            if (members.isEmpty() || (alone.isPresent() && members.size() > 1)) {
                throw new IllegalArgumentException("forming " + members + (alone.isPresent() ? " alone" : ""));
            }
        }
    }

    /**
     * Take batch {@code batch}, left open by an earlier pass - a crash, a fault, a back-off - on from where its records
     * leave it, as {@link Culprit#next} reads them: its probes, its flake, its landing or its charge; or, a probe with
     * no answer, say it came to no verdict. A batch of one is taken up only in its confirm ({@link Integrator#next}).
     */
    record Resume(BatchId batch) implements Step {
    }

    /** Nothing to do now: the queue is empty, or an integrator fault is being waited out {@code until}. */
    record Idle(Optional<Instant> until) implements Step {
    }
}
