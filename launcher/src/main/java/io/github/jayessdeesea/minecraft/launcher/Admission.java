package io.github.jayessdeesea.minecraft.launcher;

import java.util.List;

/**
 * The one cap's answer to a session asked for: allowed, or held and why. {@code stale} are the open sessions past
 * {@link SessionCap#STALE}, which hold nothing: the caller closes each.
 */
public record Admission(Ruling ruling, List<SessionRecord.Started> stale) {

    public enum Ruling {
        ALLOW,
        /** One at a time: a session is open - any, for a DIG; a PAGE session, for a PAGE. */
        HELD,
        /** A DIG within {@link SessionCap#SPACING} of the last session started. */
        SPACING,
        /** A DIG into the sessions kept for a PAGE. */
        RESERVE,
        /** {@link SessionCap#MOST} started in the rolling day. */
        CAP
    }

    public Admission {
        stale = List.copyOf(stale);
    }

    public boolean allowed() {
        return ruling == Ruling.ALLOW;
    }
}
