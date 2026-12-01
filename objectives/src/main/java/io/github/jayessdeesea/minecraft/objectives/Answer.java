package io.github.jayessdeesea.minecraft.objectives;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * The commit that answered a needs-decision item's round of Questions, the one event its answer starts
 * (backlog/README.md, "Item format"): {@code commit} and {@code at}; {@code asked}, when the item last became
 * needs-decision from HEAD back; and {@code reaskedAt}, the time of the newest revision whose Questions differ from the
 * readable revision before it in their count or in any Question's {@code returns-to} - a new round written already
 * answered, null when none. Either, after a start of this answer was made, is said and never started again.
 */
public record Answer(String commit, Instant at, Instant asked, Instant reaskedAt) {

    public Answer {
        Objects.requireNonNull(commit, "the answering commit");
        Objects.requireNonNull(at, "when it answered");
        Objects.requireNonNull(asked, "when it was last needs-decision");
        if (!commit.matches("[0-9a-f]{40}")) {
            throw new IllegalArgumentException("the answering commit is no sha: " + commit);
        }
        if (asked.isBefore(at)) {
            throw new IllegalArgumentException("asked at " + asked + ", before its answer at " + at);
        }
        if (reaskedAt != null && reaskedAt.isBefore(at)) {
            throw new IllegalArgumentException("reasked at " + reaskedAt + ", before its answer at " + at);
        }
    }

    /**
     * The answer from the item's revisions on main, newest first: the oldest of the unbroken run back from HEAD whose
     * revision holds Questions and none open, so a later edit that leaves none open - a History line, an answer
     * reworded - is not a second answer, and only a round asked open and answered again is. A revision that can't be
     * read neither holds nor breaks the run; one where the item is absent breaks it. {@code asked} is the time of the
     * oldest revision of the run's needs-decision stretch from HEAD back, never before {@code at}; {@code reaskedAt} the
     * newer of the newest pair of consecutive readable revisions in the run whose shapes differ. Throws when there is no
     * revision, or the newest readable one has a Question open or none: the shell asked of an item not answered.
     */
    public static Answer of(List<Revision> newestFirst) {
        Revision oldest = null;
        Revision askedAt = null;
        Revision prev = null;
        Instant reaskedAt = null;
        boolean stretch = true;
        for (Revision r : newestFirst) {
            if (r.view() != null && r.view().status() == null) {
                continue;
            }
            if (r.view() == null || !r.view().answered()) {
                break;
            }
            if (prev != null && reaskedAt == null && !shape(prev).equals(shape(r))) {
                reaskedAt = prev.at();
            }
            oldest = r;
            stretch = stretch && r.view().status() == Status.NEEDS_DECISION;
            askedAt = stretch ? r : askedAt;
            prev = r;
        }
        if (oldest == null) {
            throw new IllegalArgumentException("no answered revision at HEAD among " + newestFirst.size() + " revisions");
        }
        Instant asked = askedAt == null || askedAt.at().isBefore(oldest.at()) ? oldest.at() : askedAt.at();
        return new Answer(oldest.commit(), oldest.at(), asked, reaskedAt);
    }

    /** A revision's round as far as a new round shows: its Questions' count and each one's returns-to, in order. */
    private static List<ReturnsTo> shape(Revision r) {
        return r.view().questions().stream().map(Question::returnsTo).toList();
    }
}
