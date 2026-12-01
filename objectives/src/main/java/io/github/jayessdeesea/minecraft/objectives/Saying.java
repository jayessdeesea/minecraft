package io.github.jayessdeesea.minecraft.objectives;

/** What the dispatcher says and starts nothing for: each a line of the digest. */
public enum Saying {
    /** The queue is halted: nothing starts. */
    HALTED,
    /** An item that can't be read, or an entry's item value that names no item. */
    ITEM_UNREADABLE,
    /** A third failure in a round: over the cap, the operator's. */
    OVER_CAP,
    /** A third bounce running: not rebased again. */
    THIRD_BOUNCE,
    /** Two bounces running named a path in common: that file is the fault, not the entry. */
    PATH_AT_FAULT,
    /** A bounce for a change already on main. */
    NOTHING_TO_LAND,
    /** A bounce naming an item never on main: there is no candidate to read it at (Question 14). */
    NEVER_ON_MAIN,
    /** An item's last entry was withdrawn. */
    WITHDRAWN,
    /**
     * An answer's start made, and after it the item set back to needs-decision, or its round changed shape - its
     * Questions differing from the readable revision before in count or in a returns-to: a new round written already
     * answered. No second start for the same answer, a round being asked open.
     */
    ANSWER_TAKEN_UP,
    /** A start made, and nothing moved in its item or its stream since. */
    NOT_MOVED,
    /** An in-progress item's stream unmoved, with no entry. */
    STALE,
    /** An in-progress item's {@code stream:} names no branch. */
    NO_STREAM_BRANCH,
    /** A needs-decision item answered, with no {@code returns-to:} to take up. */
    NO_RETURNS_TO,
    /** An open Question on an item that isn't needs-decision: it holds nothing (Question 2). */
    OPEN_QUESTION
}
