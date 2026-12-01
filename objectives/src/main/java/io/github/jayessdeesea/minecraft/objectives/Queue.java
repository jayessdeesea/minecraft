package io.github.jayessdeesea.minecraft.objectives;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * The landing queue as {@code landing state --json} gives it, version 1 (landing's {@code QueueView}): when it was read,
 * main's tip, the halt in force if any, and its entries. Read by {@link QueueCodec}; the dispatcher reads no journal.
 */
public record Queue(Instant at, String main, String halted, List<Entry> entries) {

    public Queue {
        Objects.requireNonNull(at, "when the queue was read");
        Objects.requireNonNull(main, "main's tip");
        entries = List.copyOf(entries);
    }

    /**
     * One entry: its id, when it was submitted, its state and reason ({@code FailReason}'s or {@code BounceReason}'s
     * word), a failure's detail, a bounce's named files, the charge if it was a batch's culprit, its candidate - main's
     * commit once landed - the main it was built on, and its {@code Backlog-Item} values in order.
     */
    public record Entry(String id, Instant submitted, EntryState state, String reason, String detail, List<String> named,
                        Charge culprit, String candidate, String builtOn, List<String> items) {

        public Entry {
            Objects.requireNonNull(id, "an entry's id");
            Objects.requireNonNull(submitted, "when it was submitted");
            Objects.requireNonNull(state, "its state");
            named = List.copyOf(named);
            items = List.copyOf(items);
        }
    }

    /** A culprit's charge: the batch, its candidate there, the classes that failed, and the line that reproduces it. */
    public record Charge(String batch, String candidate, List<String> failing, String reproduce) {

        public Charge {
            Objects.requireNonNull(batch, "the charging batch");
            Objects.requireNonNull(candidate, "the culprit's candidate");
            failing = List.copyOf(failing);
        }
    }
}
