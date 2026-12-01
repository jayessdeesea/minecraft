package io.github.jayessdeesea.minecraft.objectives;

/** What a dispatched session is started to do: its brief's kind. */
public enum Kind {
    /** An entry's first failure in the round: fix it and submit again. */
    TRIAGE_FIX,
    /** Its second: the cause only, then {@code rework} or {@code needs-decision}. */
    TRIAGE_DIAGNOSE,
    /** A bounce: rebase onto main and submit again. */
    REBASE,
    /** An item set to {@code rework}: designed again. */
    DESIGN,
    RETURNS_TO_TRIAGE,
    RETURNS_TO_DESIGN,
    RETURNS_TO_BUILD;

    /** The kind an answered Question's {@code returns-to:} starts. */
    public static Kind returningTo(ReturnsTo stage) {
        return switch (stage) {
            case TRIAGE -> RETURNS_TO_TRIAGE;
            case DESIGN -> RETURNS_TO_DESIGN;
            case BUILD -> RETURNS_TO_BUILD;
        };
    }

    /** Whether it takes up the operator's answer - the one kind a waiting question does not hold (Question 3). */
    public boolean returnsTo() {
        return this == RETURNS_TO_TRIAGE || this == RETURNS_TO_DESIGN || this == RETURNS_TO_BUILD;
    }
}
