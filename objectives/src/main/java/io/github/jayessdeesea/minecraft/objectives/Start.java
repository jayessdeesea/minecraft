package io.github.jayessdeesea.minecraft.objectives;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * A session to start: its key ({@code refs/dispatch/...}, created once), its kind, its items, when its event happened
 * - the oldest goes first - the queue's entry it answers if any, the Question if any, and main's commit it was decided
 * at, which its ref is made on.
 */
public record Start(String ref, Kind kind, List<ItemPath> items, Instant since, Queue.Entry entry, Question question,
                    String base) {

    public Start {
        Objects.requireNonNull(ref, "the start's ref");
        Objects.requireNonNull(kind, "its kind");
        Objects.requireNonNull(since, "when its event happened");
        Objects.requireNonNull(base, "main's commit");
        items = List.copyOf(items);
        if (items.isEmpty()) {
            throw new IllegalArgumentException(ref + ": a start with no item");
        }
    }
}
