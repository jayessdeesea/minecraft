package io.github.jayessdeesea.minecraft.objectives;

import java.time.Instant;
import java.util.Objects;

/** An item at one commit on main that changed it: the commit, its time, and the item read there - none if absent. */
public record Revision(String commit, Instant at, ItemView view) {

    public Revision {
        Objects.requireNonNull(commit, "the revision's commit");
        Objects.requireNonNull(at, "its time");
    }
}
