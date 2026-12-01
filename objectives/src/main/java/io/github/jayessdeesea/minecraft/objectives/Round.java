package io.github.jayessdeesea.minecraft.objectives;

import java.time.Instant;
import java.util.List;

/**
 * An item's round, from its revisions on main as {@link ItemReader} reads each, so {@code status:} is rework however
 * YAML writes it - quoted, a comment after it: {@code start}, the newest revision where the item entered or left
 * {@code rework} (a redesign resets the count of failures), and {@code reworkCommit}, while it is rework, the revision
 * where it last became so. A revision that can't be read is passed over; one where the item is absent is not rework.
 * Both none when it was never rework.
 */
public record Round(Instant start, String reworkCommit) {

    public static Round of(List<Revision> newestFirst) {
        boolean rework = false;
        Revision turned = null;
        for (Revision r : newestFirst.reversed()) {
            if (r.view() != null && r.view().status() == null) {
                continue;
            }
            boolean now = r.view() != null && r.view().status() == Status.REWORK;
            if (now != rework) {
                turned = r;
                rework = now;
            }
        }
        return turned == null ? new Round(null, null) : new Round(turned.at(), rework ? turned.commit() : null);
    }
}
