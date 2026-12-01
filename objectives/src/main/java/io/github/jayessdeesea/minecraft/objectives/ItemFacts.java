package io.github.jayessdeesea.minecraft.objectives;

import java.time.Instant;
import java.util.Objects;

/**
 * What git says of one item, gathered by the shell: the item on main ({@code onMain}, none when it isn't there),
 * whether it ever was ({@code git log HEAD -- <path>} non-empty), and - never on main - the item at a failed entry's
 * candidate ({@code fromEntry}); the time of the newest main commit whose diff touches {@code ^status: rework$}
 * ({@code roundStart}: a redesign resets the count of failures) and, while the item is {@code rework}, that commit
 * ({@code reworkCommit}); when the item last changed on main; its {@code stream:} branch's tip time, if the branch
 * exists; and, exactly while it is needs-decision with its round answered, the commit that answered it
 * ({@code answer}, from {@link Answer#of}: an answer's key).
 */
public record ItemFacts(ItemPath path, ItemView onMain, boolean everOnMain, ItemView fromEntry, Instant roundStart,
                        String reworkCommit, Instant itemMovedAt, Instant streamTipAt, boolean streamExists,
                        Answer answer) {

    public ItemFacts {
        Objects.requireNonNull(path, "the item's path");
        if (onMain != null && !everOnMain) {
            throw new IllegalArgumentException(path + ": on main but never on main");
        }
        if (onMain != null && fromEntry != null) {
            throw new IllegalArgumentException(path + ": read at an entry's candidate though it is on main");
        }
        for (ItemView view : new ItemView[] {onMain, fromEntry}) {
            if (view != null && !view.path().equals(path)) {
                throw new IllegalArgumentException(path + ": facts read from " + view.path());
            }
        }
        if (onMain != null && itemMovedAt == null) {
            throw new IllegalArgumentException(path + ": on main with no time it last changed");
        }
        boolean answered = onMain != null && onMain.status() == Status.NEEDS_DECISION && onMain.answered();
        if (answered != (answer != null)) {
            throw new IllegalArgumentException(path + (answered ? ": needs-decision and answered, with no answering commit"
                    : ": an answering commit, though not a needs-decision item answered"));
        }
        if (streamExists != (streamTipAt != null)) {
            throw new IllegalArgumentException(path + ": a stream branch's tip time exactly when it exists");
        }
        if (onMain != null && onMain.status() == Status.REWORK && (reworkCommit == null || roundStart == null)) {
            throw new IllegalArgumentException(path + ": rework with no commit that set it");
        }
        if (reworkCommit != null && !reworkCommit.matches("[0-9a-f]{40}")) {
            throw new IllegalArgumentException(path + ": the rework's commit is no sha: " + reworkCommit);
        }
    }

    /** The item as the dispatcher acts on it: main's, else - never on main - the candidate's; none when gone. */
    public ItemView current() {
        return onMain != null ? onMain : everOnMain ? null : fromEntry;
    }
}
