package io.github.jayessdeesea.minecraft.launcher;

/**
 * Whether a brief offers the garrison's one restart (docs/watches/garrison.md, step 7): once a finding of the garrison
 * down, by the brief that first digs it, and only when the build running started {@link Watch#RESTART_SPACING} or more
 * before.
 */
public enum Restart {
    /** The garrison isn't down in what the brief is given. */
    NONE,
    OFFER,
    /** Down, and the build running too young: a restart that won't stay up isn't repeated inside the spacing. */
    TOO_SOON,
    /** Down, and dug before: its restart was offered then. */
    GIVEN
}
