package io.github.jayessdeesea.minecraft.landing;

import java.util.List;

/**
 * Where an entry goes as a batch forms ({@link Stacking#place}): stacked on the members ahead, with its candidate's
 * tree; held for the next batch; bounced, as alone on main today; or an integrator fault about it, which ends the
 * forming with no {@code Batch} written.
 */
public sealed interface Placement permits Placement.Stacked, Placement.Held, Bounce, Faulted {

    /** Clean on the stack's tip: its candidate's tree there. */
    record Stacked(Sha tree) implements Placement {
    }

    /**
     * Clean on main, not on the members ahead: the files {@code named} and the members {@code ahead}, in stack order,
     * whose paths meet them - a {@code Held} record's fields.
     */
    record Held(List<String> named, List<EntryId> ahead) implements Placement {
        public Held {
            named = List.copyOf(named);
            ahead = List.copyOf(ahead);
            if (ahead.isEmpty()) {
                throw new IllegalArgumentException("held by no member ahead");
            }
        }
    }
}
