package io.github.jayessdeesea.minecraft.objectives;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** A start already made, as its {@code refs/dispatch/*} ref records it: the key, when, its kind and its items. */
public record Started(String ref, Instant at, Kind kind, List<ItemPath> items) {

    public Started {
        Objects.requireNonNull(ref, "the start's ref");
        Objects.requireNonNull(at, "when it was made");
        Objects.requireNonNull(kind, "its kind");
        items = List.copyOf(items);
    }
}
