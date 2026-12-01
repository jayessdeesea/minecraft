package io.github.jayessdeesea.minecraft.objectives;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The commit that answered a needs-decision item's round (backlog/README.md, "Item format"): the oldest of the unbroken
 * run of revisions, from HEAD back, that hold Questions and none open - an unreadable revision passed over, an absent one
 * ending the run. A later edit that leaves none open is not a second answer; only a round asked open and answered again
 * is. Revisions are given newest first, A1-A9.
 */
class AnswerTest {

    private static final ItemPath A = new ItemPath("a");
    private static final Instant NOW = Instant.parse("2026-11-30T12:00:00Z");

    @Test
    void a1OneRevisionAnswered() {
        assertEquals(new Answer(sha(1), at(1), at(1), null), Answer.of(List.of(rev(1, answered()))));
    }

    /** A History line added after the flip leaves the answer the flip's. */
    @Test
    void a2ALaterEditIsNoSecondAnswer() {
        Answer a = Answer.of(List.of(rev(3, answered()), rev(2, answered()), rev(1, open())));
        assertEquals(new Answer(sha(2), at(2), at(2), null), a);
    }

    @Test
    void a3ThePartlyAnsweredRoundIsAnsweredByItsLastAnswer() {
        Answer a = Answer.of(List.of(rev(3, view(Status.NEEDS_DECISION, true, true)),
                rev(2, view(Status.NEEDS_DECISION, true, false)), rev(1, open())));
        assertEquals(sha(3), a.commit());
    }

    @Test
    void a4ANewRoundAskedOpenAndAnsweredIsANewAnswer() {
        Answer a = Answer.of(List.of(rev(5, answered()), rev(4, open()), rev(3, answered()), rev(2, open())));
        assertEquals(sha(5), a.commit());
    }

    /** Operator's decision 1: an answer amended after the round is answered is not a new event. */
    @Test
    void a5AnAnswerRewordedIsTheSameAnswer() {
        Answer a = Answer.of(List.of(rev(3, view(Status.NEEDS_DECISION, true)), rev(2, answered()), rev(1, open())));
        assertEquals(sha(2), a.commit());
    }

    @Test
    void a6AnUnreadableRevisionNeitherHoldsNorBreaksTheRun() {
        Answer a = Answer.of(List.of(rev(4, answered()), rev(3, ItemView.unreadable(A, "bad YAML")), rev(2, answered()),
                rev(1, open())));
        assertEquals(sha(2), a.commit());
    }

    @Test
    void a7AnAbsentRevisionEndsTheRun() {
        assertEquals(sha(2), Answer.of(List.of(rev(2, answered()), rev(1, null))).commit());
    }

    /** Asked: when the item last became needs-decision, from HEAD back - set back after its answer was taken up. */
    @Test
    void a8AskedIsTheOldestNeedsDecisionFromHeadBack() {
        Answer a = Answer.of(List.of(rev(4, answered()), rev(3, view(Status.IN_PROGRESS, true)), rev(2, answered()),
                rev(1, open())));
        assertEquals(new Answer(sha(2), at(2), at(4), null), a);
    }

    /** ReaskedAt: the newest revision whose round changed shape - count or a returns-to - from the readable one before. */
    @Test
    void a10ARoundReplacedAlreadyAnsweredIsTimed() {
        Answer more = Answer.of(List.of(rev(3, answered(ReturnsTo.DESIGN, ReturnsTo.DESIGN)), rev(2, answered()),
                rev(1, open())));
        assertEquals(new Answer(sha(2), at(2), at(2), at(3)), more);
        Answer other = Answer.of(List.of(rev(3, answered(ReturnsTo.DESIGN)), rev(2, answered()), rev(1, open())));
        assertEquals(at(3), other.reaskedAt());
    }

    /** Decision 1: an answer reworded - same count, same returns-to - is no change of shape. */
    @Test
    void a11AnAnswerRewordedIsNoChange() {
        assertNull(Answer.of(List.of(rev(3, answered()), rev(2, answered()), rev(1, open()))).reaskedAt());
        assertNull(Answer.of(List.of(rev(4, answered()), rev(3, ItemView.unreadable(A, "x")), rev(2, answered()),
                rev(1, open()))).reaskedAt());
    }

    @Test
    void a12ChangedTwiceIsTheNewerChange() {
        assertEquals(at(4), Answer.of(List.of(rev(4, answered(ReturnsTo.TRIAGE)), rev(3, answered(ReturnsTo.DESIGN)),
                rev(2, answered(ReturnsTo.BUILD)), rev(1, open()))).reaskedAt());
    }

    /** Changed and back: the shape at HEAD is the answer's, but it changed after it. */
    @Test
    void a13ChangedAndBackIsAChange() {
        assertEquals(at(4), Answer.of(List.of(rev(4, answered(ReturnsTo.BUILD)), rev(3, answered(ReturnsTo.DESIGN)),
                rev(2, answered(ReturnsTo.BUILD)), rev(1, open()))).reaskedAt());
    }

    @Test
    void a14AChangeAcrossAnUnreadableRevision() {
        assertEquals(at(4), Answer.of(List.of(rev(4, answered(ReturnsTo.DESIGN)), rev(3, ItemView.unreadable(A, "x")),
                rev(2, answered(ReturnsTo.BUILD)), rev(1, open()))).reaskedAt());
    }

    @Test
    void a15AChangeThenARewordingIsTheChange() {
        assertEquals(at(3), Answer.of(List.of(rev(4, answered(ReturnsTo.DESIGN)), rev(3, answered(ReturnsTo.DESIGN)),
                rev(2, answered(ReturnsTo.BUILD)), rev(1, open()))).reaskedAt());
    }

    @Test
    void a9NoRevisionOrTheNewestOpenIsTheShellsFault() {
        assertThrows(IllegalArgumentException.class, () -> Answer.of(List.of()));
        assertThrows(IllegalArgumentException.class, () -> Answer.of(List.of(rev(2, open()), rev(1, answered()))));
        assertThrows(IllegalArgumentException.class, () -> Answer.of(List.of(rev(2, ItemView.unreadable(A, "x")),
                rev(1, open()))));
        assertThrows(IllegalArgumentException.class, () -> Answer.of(List.of(rev(1, null))));
        assertThrows(IllegalArgumentException.class, () -> new Answer("HEAD", at(1), at(1), null));
        assertThrows(IllegalArgumentException.class, () -> new Answer(sha(1), at(2), at(1), null));
        assertThrows(IllegalArgumentException.class, () -> new Answer(sha(1), at(2), at(2), at(1)));
    }

    private static String sha(int n) {
        return String.format("%040x", n);
    }

    /** Revision {@code n}'s time: {@code n} hours after a day ago, so a newer revision is later. */
    private static Instant at(int n) {
        return NOW.minus(Duration.ofDays(1)).plus(Duration.ofHours(n));
    }

    private static Revision rev(int n, ItemView view) {
        return new Revision(sha(n), at(n), view);
    }

    private static ItemView open() {
        return view(Status.NEEDS_DECISION, false);
    }

    private static ItemView answered() {
        return view(Status.NEEDS_DECISION, true);
    }

    private static ItemView answered(ReturnsTo... stages) {
        List<Question> questions = new java.util.ArrayList<>();
        for (int i = 0; i < stages.length; i++) {
            questions.add(new Question(i + 1, stages[i], true));
        }
        return new ItemView(A, Status.NEEDS_DECISION, "claude/a", questions, null);
    }

    private static ItemView view(Status status, boolean... answered) {
        List<Question> questions = new java.util.ArrayList<>();
        for (int i = 0; i < answered.length; i++) {
            questions.add(new Question(i + 1, ReturnsTo.BUILD, answered[i]));
        }
        return new ItemView(A, status, "claude/a", questions, null);
    }
}
