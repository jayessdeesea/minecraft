package io.github.jayessdeesea.minecraft.landing;

import java.util.List;
import java.util.Optional;

/**
 * What became of one probe, read from the record after its {@code Probe}: passed; red, with the classes that failed,
 * the modules the reactor skipped and the error lines - a red naming no failing class failed to build; ended by a
 * fault of its kind; or no outcome - nothing after it, or a record that is not its answer, which is a run that died
 * mid-probe, since a run asks nothing while its own probe is running.
 */
public sealed interface ProbeOutcome {

    record Passed() implements ProbeOutcome {
    }

    record Red(List<String> failing, List<String> skipped, List<String> errors) implements ProbeOutcome {
        public Red {
            failing = List.copyOf(failing);
            skipped = List.copyOf(skipped);
            errors = List.copyOf(errors);
        }
    }

    record Ended(FaultKind kind) implements ProbeOutcome {
        public Ended {
            if (kind == null) {
                throw new IllegalArgumentException("a probe ended by a fault of no kind");
            }
        }
    }

    record NoOutcome() implements ProbeOutcome {
    }

    /** The outcome {@code next}, the record after a probe's, gives it. */
    static ProbeOutcome of(Optional<JournalRecord> next) {
        return switch (next.orElse(null)) {
            case JournalRecord.Probed p when p.passed() -> new Passed();
            case JournalRecord.Probed p -> new Red(p.failing(), p.skipped(), p.errors());
            case JournalRecord.Fault f -> new Ended(f.kind());
            case null, default -> new NoOutcome();
        };
    }

    /** Whether it is the probe's answer, a record of its own; no outcome is the absence of one. */
    default boolean answered() {
        return !(this instanceof NoOutcome);
    }
}
