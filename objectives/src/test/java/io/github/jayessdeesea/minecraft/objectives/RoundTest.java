package io.github.jayessdeesea.minecraft.objectives;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** An item's round from its revisions: entering or leaving rework starts it; while rework, the commit that set it. */
class RoundTest {

    private static final ItemPath A = new ItemPath("a");

    private static Revision at(int hour, Status status) {
        String sha = String.format("%040d", hour);
        Instant t = Instant.parse("2026-11-30T00:00:00Z").plusSeconds(3600L * hour);
        return new Revision(sha, t, status == null ? null : new ItemView(A, status, null, List.of(), null));
    }

    private static Revision unreadable(int hour) {
        return new Revision(String.format("%040d", hour), Instant.parse("2026-11-30T00:00:00Z").plusSeconds(3600L * hour),
                ItemView.unreadable(A, "not YAML"));
    }

    @Test
    void neverReworkHasNoRound() {
        assertEquals(new Round(null, null), Round.of(List.of(at(2, Status.IN_PROGRESS), at(1, Status.READY))));
        assertEquals(new Round(null, null), Round.of(List.of()));
    }

    @Test
    void reworkNowIsTheCommitThatSetIt() {
        Revision set = at(2, Status.REWORK);
        assertEquals(new Round(set.at(), set.commit()), Round.of(List.of(at(3, Status.REWORK), set, at(1, Status.IN_PROGRESS))));
    }

    @Test
    void aReEntryIsTheNewRound() {
        Revision again = at(4, Status.REWORK);
        assertEquals(new Round(again.at(), again.commit()), Round.of(List.of(again, at(3, Status.IN_PROGRESS),
                at(2, Status.REWORK), at(1, Status.IN_PROGRESS))));
    }

    @Test
    void leavingReworkStartsTheRoundWithNoReworkCommit() {
        Revision left = at(3, Status.IN_PROGRESS);
        assertEquals(new Round(left.at(), null), Round.of(List.of(at(4, Status.IN_PROGRESS), left, at(2, Status.REWORK))));
    }

    @Test
    void anUnreadableRevisionIsPassedOverAndAnAbsentOneIsNotRework() {
        Revision set = at(2, Status.REWORK);
        assertEquals(new Round(set.at(), set.commit()), Round.of(List.of(unreadable(3), set, at(1, Status.IN_PROGRESS))));
        Revision back = at(3, Status.REWORK);
        assertEquals(new Round(back.at(), back.commit()), Round.of(List.of(back, at(2, null), at(1, Status.REWORK))));
    }
}
