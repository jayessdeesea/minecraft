package io.github.jayessdeesea.minecraft.objectives;

/** An entry's state as {@code landing state --json} words it. */
public enum EntryState {
    QUEUED,
    VERIFYING,
    LANDED,
    FAILED,
    BOUNCED,
    WITHDRAWN
}
