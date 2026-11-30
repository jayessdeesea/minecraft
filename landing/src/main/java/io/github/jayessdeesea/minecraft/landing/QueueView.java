package io.github.jayessdeesea.minecraft.landing;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * What {@code landing state --json} writes, the queue as one JSON object ({@link StateView#json}): its form's
 * {@code version}, when it was read, main's tip as read, the halt in force if any, and its entries oldest first. Each
 * field is always on the line, null where there is none, so a reader reads no journal and guesses no field.
 */
public record QueueView(int version, Instant at, Sha main, String halted, List<EntryView> entries) {

    public QueueView {
        Objects.requireNonNull(at, "when the view was read");
        Objects.requireNonNull(main, "main's tip");
        entries = List.copyOf(entries);
    }

    /**
     * One entry: when its submitter made it, its state's word ({@code QUEUED}, {@code VERIFYING}, {@code LANDED},
     * {@code FAILED}, {@code BOUNCED}, {@code WITHDRAWN}) and reason, a failure's detail, a bounce's named files or
     * commits, the charge if it was a batch's culprit, its candidate - main's commit once landed - the main it was built
     * on, and its {@code Backlog-Item} values in order.
     */
    public record EntryView(EntryId id, Instant submitted, String state, String reason, String detail, List<String> named,
                            Charge culprit, Sha candidate, Sha builtOn, List<String> items) {
        public EntryView {
            Objects.requireNonNull(id, "an entry's id");
            Objects.requireNonNull(state, "an entry's state");
            named = List.copyOf(named);
            items = List.copyOf(items);
        }
    }

    /**
     * A culprit's charge: the batch that charged it, its candidate there, the classes its last red probe failed - none
     * when it did not build - and the line that reproduces it, none if no probe of its candidate was red.
     */
    public record Charge(BatchId batch, Sha candidate, List<String> failing, String reproduce) {
        public Charge {
            Objects.requireNonNull(batch, "the charging batch");
            Objects.requireNonNull(candidate, "the culprit's candidate");
            failing = List.copyOf(failing);
        }
    }
}
