package io.github.jayessdeesea.minecraft.objectives;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The dispatcher's rows, D1-D32 of backlog/objective-lifecycle.md ("The dispatcher's rows", and commit 4's list): what
 * session each item's next stage needs, from main, the queue and the starts already made. The rows of the not-deployed
 * and overdue saying are commit 6's.
 */
class DispatcherTest {

    private static final Instant NOW = Instant.parse("2026-11-30T12:00:00Z");
    private static final String MAIN = "0".repeat(39) + "1";
    private static final String CANDIDATE = "c".repeat(40);
    private static final String REWORK = "abcdef0123456789abcdef0123456789abcdef01";
    /** The commit that answered an item's round, ninety minutes ago, the round asked open before it. */
    private static final String ANSWER = "1234567890abcdef1234567890abcdef12345678";
    private static final Answer ANSWERED = new Answer(ANSWER, NOW.minus(Duration.ofMinutes(90)),
            NOW.minus(Duration.ofMinutes(90)), null);

    // ---- the table ----

    @Test
    void d01InProgressNothingFailed() {
        Dispatch none = decide(queue(), List.of(inProgress("a")));
        assertEquals(new Dispatch(List.of(), null, List.of(), List.of()), none);
        Dispatch queued = decide(queue(entry(1, EntryState.QUEUED, null, 2, "a")), List.of(inProgress("a")));
        assertEquals(new Dispatch(List.of(), null, List.of(), List.of()), queued);
    }

    @Test
    void d02FailedTheFirstTimeStartsATriageThatFixes() {
        Queue.Entry failed = entry(1, EntryState.FAILED, "BUILD_FAILED", 2, "a");
        Dispatch d = decide(queue(failed), List.of(inProgress("a")));
        Start start = new Start("refs/dispatch/landing/" + failed.id(), Kind.TRIAGE_FIX, List.of(path("a")),
                failed.submitted(), failed, null, MAIN);
        assertEquals(List.of(start), d.starts());
        assertEquals(start, d.next());
        assertEquals(List.of(), d.said());
    }

    @Test
    void d03FailedTheSecondTimeStartsATriageThatDiagnoses() {
        Queue.Entry second = entry(2, EntryState.FAILED, "BUILD_FAILED", 2, "a");
        Dispatch d = decide(queue(entry(1, EntryState.FAILED, "TIMED_OUT", 5, "a"), second), List.of(inProgress("a")));
        assertEquals(List.of(landing(second, Kind.TRIAGE_DIAGNOSE, "a")), d.starts());
    }

    @Test
    void d04BouncedStartsARebase() {
        Queue.Entry bounced = bounced(1, 2, List.of("tools/ops/commit.sh"), "a");
        Dispatch d = decide(queue(bounced), List.of(inProgress("a")));
        assertEquals(List.of(landing(bounced, Kind.REBASE, "a")), d.starts());
        assertEquals(List.of(), d.said());
    }

    @Test
    void d04TheThirdBounceRunningIsSaidNotStarted() {
        Dispatch d = decide(queue(bounced(1, 9, List.of("x"), "a"), bounced(2, 6, List.of("y"), "a"),
                bounced(3, 3, List.of("z"), "a")), List.of(inProgress("a")));
        assertEquals(List.of(), d.starts());
        assertEquals(List.of(Saying.THIRD_BOUNCE), whats(d));
    }

    @Test
    void d05TwoBouncesRunningNamingAPathInCommonSayTheFileThenRebase() {
        Queue.Entry second = bounced(2, 2, List.of("tools/ops/commit.sh", "docs/b.md"), "a");
        Dispatch d = decide(queue(bounced(1, 6, List.of("docs/a.md", "tools/ops/commit.sh"), "a"), second),
                List.of(inProgress("a")));
        assertEquals(List.of(Saying.PATH_AT_FAULT), whats(d));
        assertEquals("backlog/a.md", d.said().getFirst().subject());
        assertTrue(d.said().getFirst().line().contains("tools/ops/commit.sh"), d.said().getFirst().line());
        assertEquals(List.of(landing(second, Kind.REBASE, "a")), d.starts());
    }

    @Test
    void d05bTwoBouncesWithNoPathInCommonOnlyRebase() {
        Queue.Entry second = bounced(2, 2, List.of("docs/b.md"), "a");
        Dispatch d = decide(queue(bounced(1, 6, List.of("docs/a.md"), "a"), second), List.of(inProgress("a")));
        assertEquals(List.of(), d.said());
        assertEquals(List.of(landing(second, Kind.REBASE, "a")), d.starts());
    }

    @Test
    void d06ABouncedEntryWithNoItemIsItsStreams() {
        assertEquals(quiet(), decide(queue(bounced(1, 2, List.of("x"))), List.of(inProgress("a"))));
    }

    @Test
    void d07AHaltedQueueStartsNothingAndSaysItOnce() {
        Queue.Entry failed = entry(1, EntryState.FAILED, "BUILD_FAILED", 2, "a");
        Queue halted = new Queue(NOW, MAIN, "verify broken on main", List.of(failed, entry(2, EntryState.FAILED,
                "BUILD_FAILED", 1, "b")));
        Dispatch d = decide(halted, List.of(inProgress("a"), inProgress("b")));
        assertNull(d.next());
        assertEquals(List.of(Saying.HALTED), whats(d));
        assertTrue(d.said().getFirst().line().contains("verify broken on main"));
        assertEquals(2, d.starts().size());
    }

    @Test
    void d08AFailureForALandedItemIsNothingMainWins() {
        assertEquals(quiet(), decide(queue(entry(1, EntryState.FAILED, "BUILD_FAILED", 2, "a")),
                List.of(onMain("a", Status.LANDED, null))));
    }

    @Test
    void d09AFailedEntryWithNoItemIsItsStreams() {
        assertEquals(quiet(), decide(queue(entry(1, EntryState.FAILED, "BUILD_FAILED", 2)), List.of(inProgress("a"))));
    }

    @Test
    void d09bAFailureForAnItemDeletedFromMainIsNothing() {
        ItemFacts gone = new ItemFacts(path("a"), null, true, null, null, null, null, null, false, null);
        assertEquals(quiet(), decide(queue(entry(1, EntryState.FAILED, "BUILD_FAILED", 2, "a")), List.of(gone)));
    }

    @Test
    void d10AnInnocentMemberOfAFailedBatchIsNothing() {
        Queue.Entry culprit = entry(2, EntryState.FAILED, "BUILD_FAILED", 3, "b");
        Dispatch d = decide(queue(entry(1, EntryState.QUEUED, null, 3, "a"), culprit, entry(3, EntryState.QUEUED, null, 3,
                "c")), List.of(inProgress("a"), inProgress("b"), inProgress("c")));
        assertEquals(List.of(landing(culprit, Kind.TRIAGE_FIX, "b")), d.starts());
    }

    @Test
    void d11ALandedItemDeployedIsTheWatchs() {
        assertEquals(quiet(), decide(queue(entry(1, EntryState.LANDED, null, 20, "a")),
                List.of(onMain("a", Status.LANDED, null))));
    }

    @Test
    void d12AReworkStartsADesign() {
        Dispatch d = decide(queue(), List.of(rework("a")));
        Start design = new Start("refs/dispatch/rework/a/" + REWORK.substring(0, 12), Kind.DESIGN, List.of(path("a")),
                NOW.minus(Duration.ofHours(5)), null, null, MAIN);
        assertEquals(List.of(design), d.starts());
        assertEquals(design, d.next());
    }

    @Test
    void d12bAReworkAlreadyStartedIsNothing() {
        Started started = new Started("refs/dispatch/rework/a/" + REWORK.substring(0, 12), NOW.minus(Duration.ofHours(1)),
                Kind.DESIGN, List.of(path("a")));
        assertEquals(quiet(), decide(queue(), List.of(rework("a")), List.of(started)));
    }

    @Test
    void d13AnUnansweredQuestionStartsNothingAndHoldsEveryOtherStart() {
        Queue.Entry failed = entry(1, EntryState.FAILED, "BUILD_FAILED", 2, "b");
        Dispatch d = decide(queue(failed), List.of(needsDecision("a", new Question(1, ReturnsTo.BUILD, false)),
                inProgress("b")));
        assertEquals(List.of(landing(failed, Kind.TRIAGE_FIX, "b")), d.starts());
        assertNull(d.next());
        assertEquals(List.of(path("a")), d.questionsWaiting());
        assertEquals(List.of(), d.said());
    }

    /** Keyed by the commit that answered the round, since when it was answered - not the item's last change. */
    @Test
    void d14AnAnsweredQuestionStartsItsReturnsTo() {
        Question answered = new Question(2, ReturnsTo.BUILD, true);
        Dispatch d = decide(queue(), List.of(needsDecision("a", new Question(1, ReturnsTo.BUILD, true), answered)));
        Start start = new Start("refs/dispatch/answer/a/" + ANSWER.substring(0, 12), Kind.RETURNS_TO_BUILD, List.of(path("a")),
                ANSWERED.at(), null, answered, MAIN);
        assertEquals(List.of(start), d.starts());
        assertEquals(start, d.next());
    }

    @Test
    void d14bAnAnswerWithNoReturnsToIsSaid() {
        Dispatch d = decide(queue(), List.of(needsDecision("a", new Question(1, null, true))));
        assertEquals(List.of(), d.starts());
        assertEquals(List.of(Saying.NO_RETURNS_TO), whats(d));
    }

    @Test
    void d15StartsHeldByAQuestionGoOldestFirstWhenItIsAnswered() {
        Queue.Entry older = entry(1, EntryState.FAILED, "BUILD_FAILED", 4, "b");
        Queue.Entry newer = entry(2, EntryState.FAILED, "BUILD_FAILED", 2, "c");
        Queue q = queue(newer, older);
        Dispatch held = decide(q, List.of(needsDecision("a", new Question(1, ReturnsTo.BUILD, false)), inProgress("b"),
                inProgress("c")));
        assertNull(held.next());
        assertEquals(List.of(landing(older, Kind.TRIAGE_FIX, "b"), landing(newer, Kind.TRIAGE_FIX, "c")), held.starts());
        Dispatch room = decide(q, List.of(inProgress("a"), inProgress("b"), inProgress("c")));
        assertEquals(landing(older, Kind.TRIAGE_FIX, "b"), room.next());
    }

    /** Question 3: answering is the operator responding, so a returns-to starts while another item's question waits. */
    @Test
    void d15bAnAnswerStartsWhileAnotherQuestionWaits() {
        Queue.Entry failed = entry(1, EntryState.FAILED, "BUILD_FAILED", 9, "b");
        Dispatch d = decide(queue(failed), List.of(needsDecision("a", new Question(1, ReturnsTo.BUILD, false)),
                inProgress("b"), needsDecision("c", new Question(1, ReturnsTo.DESIGN, true))));
        assertEquals(Kind.RETURNS_TO_DESIGN, d.next().kind());
        assertEquals(List.of(path("c")), d.next().items());
    }

    @Test
    void d16AStartedKeyWithNothingMovedInThreeHoursIsSaidNeverStartedTwice() {
        Queue.Entry failed = entry(1, EntryState.FAILED, "BUILD_FAILED", 5, "a");
        Started started = new Started("refs/dispatch/landing/" + failed.id(), NOW.minus(Duration.ofHours(3)),
                Kind.TRIAGE_FIX, List.of(path("a")));
        Dispatch d = decide(queue(failed), List.of(inProgress("a", NOW.minus(Duration.ofHours(4)))), List.of(started));
        assertEquals(List.of(), d.starts());
        assertNull(d.next());
        assertEquals(List.of(Saying.NOT_MOVED), whats(d));
        assertEquals(started.ref(), d.said().getFirst().subject());
    }

    @Test
    void d16bTwoHoursFiftyNineIsNotYetSaid() {
        Queue.Entry failed = entry(1, EntryState.FAILED, "BUILD_FAILED", 5, "a");
        Started started = new Started("refs/dispatch/landing/" + failed.id(),
                NOW.minus(Duration.ofHours(3)).plus(Duration.ofMinutes(1)), Kind.TRIAGE_FIX, List.of(path("a")));
        assertEquals(quiet(), decide(queue(failed), List.of(inProgress("a", NOW.minus(Duration.ofHours(4)))),
                List.of(started)));
    }

    @Test
    void d16cTheStreamMovedSinceTheStart() {
        Queue.Entry failed = entry(1, EntryState.FAILED, "BUILD_FAILED", 5, "a");
        Started started = new Started("refs/dispatch/landing/" + failed.id(), NOW.minus(Duration.ofHours(4)),
                Kind.TRIAGE_FIX, List.of(path("a")));
        assertEquals(quiet(), decide(queue(failed), List.of(inProgress("a", NOW.minus(Duration.ofHours(1)))),
                List.of(started)));
    }

    @Test
    void d17FailedAThirdTimeIsOverTheCap() {
        Dispatch d = decide(queue(entry(1, EntryState.FAILED, "BUILD_FAILED", 9, "a"),
                entry(2, EntryState.FAILED, "BUILD_FAILED", 6, "a"), entry(3, EntryState.FAILED, "BUILD_FAILED", 3, "a")),
                List.of(inProgress("a")));
        assertEquals(List.of(), d.starts());
        assertEquals(List.of(Saying.OVER_CAP), whats(d));
    }

    @Test
    void d18WithdrawnIsSaid() {
        Dispatch d = decide(queue(entry(1, EntryState.WITHDRAWN, null, 2, "a")), List.of(inProgress("a")));
        assertEquals(List.of(), d.starts());
        assertEquals(List.of(Saying.WITHDRAWN), whats(d));
    }

    @Test
    void d19AStreamUnmovedFortyEightHoursWithNoEntryIsStale() {
        Dispatch d = decide(queue(), List.of(inProgress("a", NOW.minus(Duration.ofHours(48)))));
        assertEquals(List.of(Saying.STALE), whats(d));
        assertEquals(quiet(), decide(queue(), List.of(inProgress("a", NOW.minus(Duration.ofHours(47))))));
        assertEquals(quiet(), decide(queue(entry(1, EntryState.QUEUED, null, 60, "a")),
                List.of(inProgress("a", NOW.minus(Duration.ofHours(72))))));
        assertEquals(quiet(), decide(queue(entry(1, EntryState.VERIFYING, null, 60, "a")),
                List.of(inProgress("a", NOW.minus(Duration.ofHours(72))))));
    }

    /** "No entry" is none unsettled: a settled entry in the queue's window doesn't hide a stale stream. */
    @Test
    void d19cASettledEntryDoesNotHideAStaleStream() {
        Dispatch d = decide(queue(entry(1, EntryState.LANDED, null, 240, "a")),
                List.of(inProgress("a", NOW.minus(Duration.ofDays(10)))));
        assertEquals(List.of(Saying.STALE), whats(d));
    }

    @Test
    void d19bAStreamWithNoBranchIsSaid() {
        ItemFacts missing = new ItemFacts(path("a"), view("a", Status.IN_PROGRESS, "claude/a"), true, null, null, null,
                NOW.minus(Duration.ofDays(2)), null, false, null);
        Dispatch d = decide(queue(), List.of(missing));
        assertEquals(List.of(Saying.NO_STREAM_BRANCH), whats(d));
    }

    @Test
    void d20TwoItemsEachAtAStartAreTwoStartsTheOlderNext() {
        Queue.Entry older = entry(1, EntryState.FAILED, "BUILD_FAILED", 4, "a");
        Queue.Entry newer = entry(2, EntryState.BOUNCED, "CONFLICT", 2, "b");
        Dispatch d = decide(queue(older, newer), List.of(inProgress("a"), inProgress("b")));
        assertEquals(List.of(landing(older, Kind.TRIAGE_FIX, "a"), landing(newer, Kind.REBASE, "b")), d.starts());
        assertEquals(landing(older, Kind.TRIAGE_FIX, "a"), d.next());
    }

    @Test
    void d20bTheOlderAlreadyStartedTheNewerIsNext() {
        Queue.Entry older = entry(1, EntryState.FAILED, "BUILD_FAILED", 4, "a");
        Queue.Entry newer = entry(2, EntryState.BOUNCED, "CONFLICT", 2, "b");
        Started started = new Started("refs/dispatch/landing/" + older.id(), NOW.minus(Duration.ofHours(1)),
                Kind.TRIAGE_FIX, List.of(path("a")));
        Dispatch d = decide(queue(older, newer), List.of(inProgress("a"), inProgress("b")), List.of(started));
        assertEquals(List.of(landing(newer, Kind.REBASE, "b")), d.starts());
        assertEquals(landing(newer, Kind.REBASE, "b"), d.next());
    }

    // ---- rows the table lacked ----

    /** An item in the older form - no {@code stream:}, no Questions, no entry naming it - starts and holds nothing. */
    @Test
    void d21TheOlderFormStartsNothing() {
        ItemFacts oldRework = new ItemFacts(path("a"), view("a", Status.REWORK, null), true, null,
                NOW.minus(Duration.ofHours(5)), REWORK, NOW.minus(Duration.ofHours(5)), null, false, null);
        ItemFacts oldInProgress = new ItemFacts(path("b"), view("b", Status.IN_PROGRESS, null), true, null, null, null,
                NOW.minus(Duration.ofDays(30)), null, false, null);
        assertEquals(quiet(), decide(queue(), List.of(oldRework, oldInProgress)));
    }

    /** Question 2: a decision written in Notes, with no Questions entry, holds nothing. */
    @Test
    void d21bNeedsDecisionWithNoQuestionsHoldsNothing() {
        Queue.Entry failed = entry(1, EntryState.FAILED, "BUILD_FAILED", 2, "b");
        Dispatch d = decide(queue(failed), List.of(needsDecision("a"), inProgress("b")));
        assertEquals(landing(failed, Kind.TRIAGE_FIX, "b"), d.next());
        assertEquals(List.of(), d.questionsWaiting());
        assertEquals(List.of(), d.said());
    }

    /** Question 2: an open Question on an item not needs-decision is said, and holds nothing. */
    @Test
    void d22AnOpenQuestionOnALandedItemIsSaidAndHoldsNothing() {
        Queue.Entry failed = entry(1, EntryState.FAILED, "BUILD_FAILED", 2, "b");
        ItemFacts landed = new ItemFacts(path("a"), new ItemView(path("a"), Status.LANDED, "claude/a",
                List.of(new Question(1, ReturnsTo.DESIGN, false)), null), true, null, null, null,
                NOW.minus(Duration.ofDays(3)), NOW.minus(Duration.ofDays(3)), true, null);
        Dispatch d = decide(queue(failed), List.of(landed, inProgress("b")));
        assertEquals(List.of(Saying.OPEN_QUESTION), whats(d));
        assertEquals(List.of(), d.questionsWaiting());
        assertEquals(landing(failed, Kind.TRIAGE_FIX, "b"), d.next());
    }

    @Test
    void d23OneEntryTwoItemsAtDifferentCountsIsOneStartOfTheHigherCount() {
        Queue.Entry both = entry(2, EntryState.FAILED, "BUILD_FAILED", 2, "a", "b");
        Dispatch d = decide(queue(entry(1, EntryState.FAILED, "BUILD_FAILED", 6, "b"), both),
                List.of(inProgress("a"), inProgress("b")));
        assertEquals(List.of(landing(both, Kind.TRIAGE_DIAGNOSE, "a", "b")), d.starts());
    }

    @Test
    void d24OneItemOverTheCapIsSaidTheOtherStillStarts() {
        Queue.Entry both = entry(3, EntryState.FAILED, "BUILD_FAILED", 2, "a", "b");
        Dispatch d = decide(queue(entry(1, EntryState.FAILED, "BUILD_FAILED", 9, "a", "b"),
                entry(2, EntryState.FAILED, "BUILD_FAILED", 6, "b"), both), List.of(inProgress("a"), inProgress("b")));
        assertEquals(List.of(landing(both, Kind.TRIAGE_DIAGNOSE, "a")), d.starts());
        assertEquals(List.of(Saying.OVER_CAP), whats(d));
        assertEquals("backlog/b.md", d.said().getFirst().subject());
    }

    /** Review H3: the kind is the highest count among the items that start, not the one over the cap. */
    @Test
    void h3AnItemOverTheCapLeavesItsEntrysOtherItems() {
        Queue.Entry both = entry(3, EntryState.FAILED, "BUILD_FAILED", 3, "a", "b");
        Dispatch d = decide(queue(entry(1, EntryState.FAILED, "BUILD_FAILED", 9, "b"),
                entry(2, EntryState.FAILED, "BUILD_FAILED", 6, "b"), both), List.of(inProgress("a"), inProgress("b")));
        assertEquals(List.of(landing(both, Kind.TRIAGE_FIX, "a")), d.starts());
        assertEquals(List.of(Saying.OVER_CAP), whats(d));
    }

    @Test
    void h3bAnItemAtItsThirdBounceLeavesItsEntrysOtherItems() {
        Queue.Entry both = bounced(3, 3, List.of("z"), "a", "b");
        Dispatch d = decide(queue(bounced(1, 9, List.of("x"), "b"), bounced(2, 6, List.of("y"), "b"), both),
                List.of(inProgress("a"), inProgress("b")));
        assertEquals(List.of(landing(both, Kind.REBASE, "a")), d.starts());
        assertEquals(List.of(Saying.THIRD_BOUNCE), whats(d));
        assertEquals("backlog/b.md", d.said().getFirst().subject());
    }

    /** Review H1: a bounce has no candidate, so an item never on main is said even when read at an earlier failure. */
    @Test
    void h1ABounceForAnItemNeverOnMainIsSaidThoughReadAtAnEarlierFailure() {
        ItemFacts fresh = new ItemFacts(path("a"), null, false, view("a", Status.IN_PROGRESS, "claude/a"), null, null,
                null, NOW.minus(Duration.ofHours(1)), true, null);
        Dispatch d = decide(queue(entry(1, EntryState.FAILED, "BUILD_FAILED", 5, "a"), bounced(2, 2, List.of("x"), "a")),
                List.of(fresh));
        assertEquals(List.of(), d.starts());
        assertEquals(List.of(Saying.NEVER_ON_MAIN), whats(d));
    }

    /** Review H2: a NOTHING_TO_LAND bounce doesn't count toward bounces running. */
    @Test
    void h2NothingToLandIsNoBounceRunning() {
        Queue.Entry last = bounced(3, 3, List.of("y"), "a");
        Dispatch d = decide(queue(entry(1, EntryState.BOUNCED, "NOTHING_TO_LAND", 9, "a"), bounced(2, 6, List.of("x"), "a"),
                last), List.of(inProgress("a")));
        assertEquals(List.of(landing(last, Kind.REBASE, "a")), d.starts());
        assertEquals(List.of(), d.said());
    }

    /** Review H7: a bounce names paths only for a conflict; two naming the same landing id are no file at fault. */
    @Test
    void h7APathAtFaultOnlyBetweenTwoConflicts() {
        List<String> id = List.of("20261101T000000Z-00000009");
        Queue.Entry first = bounced(1, 6, id, "a");
        Queue.Entry second = bounced(2, 3, id, "a");
        Queue.Entry firstId = new Queue.Entry(first.id(), first.submitted(), first.state(), "LANDING_ID", null, id, null,
                null, MAIN, first.items());
        Queue.Entry secondId = new Queue.Entry(second.id(), second.submitted(), second.state(), "LANDING_ID", null, id, null,
                null, MAIN, second.items());
        Dispatch d = decide(queue(firstId, secondId), List.of(inProgress("a")));
        assertEquals(List.of(), d.said());
        assertEquals(List.of(landing(secondId, Kind.REBASE, "a")), d.starts());
    }

    /** Review H5: a later round answered (c5) is a new event, though an earlier round's answer (c3) was started. */
    @Test
    void h5AnAnswerInALaterRoundStartsAgain() {
        String c3 = "3".repeat(40);
        String c5 = "5".repeat(40);
        Started earlierRound = new Started("refs/dispatch/answer/a/" + c3.substring(0, 12), NOW.minus(Duration.ofDays(5)),
                Kind.RETURNS_TO_BUILD, List.of(path("a")));
        Answer later = new Answer(c5, NOW.minus(Duration.ofHours(1)), NOW.minus(Duration.ofHours(1)), null);
        Dispatch d = decide(queue(), List.of(answered("a", later, NOW.minus(Duration.ofHours(1)),
                NOW.minus(Duration.ofDays(6)))), List.of(earlierRound));
        assertEquals(1, d.starts().size());
        assertEquals("refs/dispatch/answer/a/" + c5.substring(0, 12), d.starts().getFirst().ref());
    }

    /** Review round 2: the item touched again while still needs-decision is the same answer - no second start. */
    @Test
    void h5bTheItemTouchedAgainIsTheSameAnswer() {
        Answer once = new Answer(ANSWER, NOW.minus(Duration.ofHours(5)), NOW.minus(Duration.ofHours(5)), null);
        Dispatch d = decide(queue(), List.of(answered("a", once, NOW.minus(Duration.ofMinutes(10)),
                NOW.minus(Duration.ofDays(6)))), List.of(answerStarted(NOW.minus(Duration.ofHours(1)))));
        assertEquals(quiet(), d);
    }

    @Test
    void h5cTouchedSinceItsStartIsNotUnmoved() {
        Answer once = new Answer(ANSWER, NOW.minus(Duration.ofHours(5)), NOW.minus(Duration.ofHours(5)), null);
        Dispatch d = decide(queue(), List.of(answered("a", once, NOW.minus(Duration.ofMinutes(10)),
                NOW.minus(Duration.ofDays(6)))), List.of(answerStarted(NOW.minus(Duration.ofHours(4)))));
        assertEquals(quiet(), d);
    }

    /** Operator's decision 2: set back to needs-decision after its answer was taken up, with no new round asked open. */
    @Test
    void h5dSetBackAfterItsAnswerWasTakenUpIsSaid() {
        Answer back = new Answer(ANSWER, NOW.minus(Duration.ofHours(5)), NOW.minus(Duration.ofMinutes(30)), null);
        Dispatch d = decide(queue(), List.of(answered("a", back, NOW.minus(Duration.ofMinutes(30)),
                NOW.minus(Duration.ofDays(6)))), List.of(answerStarted(NOW.minus(Duration.ofHours(4)))));
        assertEquals(List.of(), d.starts());
        assertEquals(List.of(Saying.ANSWER_TAKEN_UP), whats(d));
    }

    /**
     * Review N3, the operator's decision 2: the round replaced by one written already answered, the status never set
     * back - c1 open, c2 answered (build) and started, c3 two Questions answered (design) - is said, not started.
     */
    @Test
    void n3ANewRoundWrittenAnsweredIsSaidNotStarted() {
        Dispatch d = afterTheStart(List.of(round(3, 2, ReturnsTo.DESIGN, ReturnsTo.DESIGN)), 29);
        assertEquals(List.of(), d.starts());
        assertEquals(List.of(Saying.ANSWER_TAKEN_UP), whats(d));
    }

    /** Decision 1: an answer reworded after its round was taken up changes no count and no returns-to - nothing said. */
    @Test
    void n3bAnAnswerRewordedAfterItsStartIsSilent() {
        assertEquals(quiet(), afterTheStart(List.of(round(3, 2, ReturnsTo.BUILD)), 29));
    }

    /** Review round 2: a round changed before the start was made is what the start read - the start unmoved since. */
    @Test
    void n5ARoundChangedBeforeTheStartIsNotTakenUp() {
        Dispatch d = afterTheStart(List.of(round(3, 10, ReturnsTo.DESIGN)), 5);
        assertEquals(List.of(), d.starts());
        assertEquals(List.of(Saying.NOT_MOVED), whats(d));
    }

    @Test
    void n5bARoundChangedBeforeARecentStartIsQuiet() {
        assertEquals(quiet(), afterTheStart(List.of(round(3, 10, ReturnsTo.DESIGN)), 2));
    }

    /** Changed before the start and again after it: the newest change is after, so it is said. */
    @Test
    void n5cARoundChangedAgainAfterTheStartIsSaid() {
        Dispatch d = afterTheStart(List.of(round(4, 2, ReturnsTo.TRIAGE), round(3, 10, ReturnsTo.DESIGN)), 5);
        assertEquals(List.of(), d.starts());
        assertEquals(List.of(Saying.ANSWER_TAKEN_UP), whats(d));
    }

    /** Set back to needs-decision before the start was made, nothing moved since: not moved, not taken up. */
    @Test
    void h5fSetBackBeforeTheStartIsNotTakenUp() {
        Answer back = new Answer(ANSWER, NOW.minus(Duration.ofHours(20)), NOW.minus(Duration.ofHours(10)), null);
        Dispatch d = decide(queue(), List.of(answered("a", back, NOW.minus(Duration.ofHours(10)),
                NOW.minus(Duration.ofDays(6)))), List.of(answerStarted(NOW.minus(Duration.ofHours(5)))));
        assertEquals(List.of(), d.starts());
        assertEquals(List.of(Saying.NOT_MOVED), whats(d));
    }

    /** Revision {@code n}, {@code hoursAgo}, its round answered with the given returns-to, needs-decision. */
    private static Revision round(int n, int hoursAgo, ReturnsTo... stages) {
        Question[] questions = new Question[stages.length];
        for (int i = 0; i < stages.length; i++) {
            questions[i] = new Question(i + 1, stages[i], true);
        }
        return new Revision(String.valueOf(n).repeat(40), NOW.minus(Duration.ofHours(hoursAgo)),
                view("a", Status.NEEDS_DECISION, "claude/a", questions));
    }

    /**
     * c1 open 40 hours ago, c2 the round answered (build) 30 hours ago, the answer's start keyed on c2 made
     * {@code startHoursAgo}, then {@code newer} (newest first); the item last changed at the newest, its stream 3 days back.
     */
    private static Dispatch afterTheStart(List<Revision> newer, int startHoursAgo) {
        String c2 = "2".repeat(40);
        List<Revision> revisions = new ArrayList<>(newer);
        revisions.add(round(2, 30, ReturnsTo.BUILD));
        revisions.add(new Revision("1".repeat(40), NOW.minus(Duration.ofHours(40)),
                view("a", Status.NEEDS_DECISION, "claude/a", new Question(1, ReturnsTo.BUILD, false))));
        Revision head = revisions.getFirst();
        ItemFacts facts = new ItemFacts(path("a"), head.view(), true, null, null, null, head.at(),
                NOW.minus(Duration.ofDays(3)), true, Answer.of(revisions));
        Started started = new Started("refs/dispatch/answer/a/" + c2.substring(0, 12),
                NOW.minus(Duration.ofHours(startHoursAgo)), Kind.RETURNS_TO_BUILD, List.of(path("a")));
        return decide(queue(), List.of(facts), List.of(started));
    }

    @Test
    void h5eAnAnswersStartWithNothingMovedIsUnmoved() {
        Answer once = new Answer(ANSWER, NOW.minus(Duration.ofHours(5)), NOW.minus(Duration.ofHours(5)), null);
        Dispatch d = decide(queue(), List.of(answered("a", once, NOW.minus(Duration.ofHours(5)),
                NOW.minus(Duration.ofDays(6)))), List.of(answerStarted(NOW.minus(Duration.ofHours(4)))));
        assertEquals(List.of(), d.starts());
        assertEquals(List.of(Saying.NOT_MOVED), whats(d));
    }

    /** The answer is given exactly when the item on main is needs-decision and answered. */
    @Test
    void anAnswerExactlyForAnAnsweredNeedsDecision() {
        ItemView answeredView = view("a", Status.NEEDS_DECISION, "claude/a", new Question(1, ReturnsTo.BUILD, true));
        ItemView openView = view("a", Status.NEEDS_DECISION, "claude/a", new Question(1, ReturnsTo.BUILD, false));
        assertThrows(IllegalArgumentException.class, () -> new ItemFacts(path("a"), answeredView, true, null, null, null,
                NOW, null, false, null));
        assertThrows(IllegalArgumentException.class, () -> new ItemFacts(path("a"), openView, true, null, null, null,
                NOW, null, false, ANSWERED));
        assertThrows(IllegalArgumentException.class, () -> new ItemFacts(path("a"), view("a", Status.IN_PROGRESS,
                "claude/a", new Question(1, ReturnsTo.BUILD, true)), true, null, null, null, NOW, null, false, ANSWERED));
    }

    /** An item the failing change first added is read at the entry's candidate. */
    @Test
    void d25FailedForAnItemNeverOnMain() {
        Queue.Entry failed = entry(1, EntryState.FAILED, "BUILD_FAILED", 2, "a");
        ItemFacts fresh = new ItemFacts(path("a"), null, false, view("a", Status.IN_PROGRESS, "claude/a"), null, null,
                null, NOW.minus(Duration.ofHours(3)), true, null);
        Dispatch d = decide(queue(failed), List.of(fresh));
        assertEquals(List.of(landing(failed, Kind.TRIAGE_FIX, "a")), d.starts());
    }

    /** Question 14: a bounce has no candidate to read the item at, so it is said, not started. */
    @Test
    void d26BouncedForAnItemNeverOnMainIsSaid() {
        ItemFacts fresh = new ItemFacts(path("a"), null, false, null, null, null, null, NOW.minus(Duration.ofHours(3)),
                true, null);
        Dispatch d = decide(queue(bounced(1, 2, List.of("x"), "a")), List.of(fresh));
        assertEquals(List.of(), d.starts());
        assertEquals(List.of(Saying.NEVER_ON_MAIN), whats(d));
    }

    @Test
    void d27NothingToLandIsSaidNotRebased() {
        Queue.Entry nothing = entry(1, EntryState.BOUNCED, "NOTHING_TO_LAND", 2, "a");
        Dispatch d = decide(queue(nothing), List.of(inProgress("a")));
        assertEquals(List.of(), d.starts());
        assertEquals(List.of(Saying.NOTHING_TO_LAND), whats(d));
    }

    @Test
    void d28AFailureFollowedByAResubmissionIsNothing() {
        Queue.Entry failed = entry(1, EntryState.FAILED, "BUILD_FAILED", 5, "a");
        assertEquals(quiet(), decide(queue(failed, entry(2, EntryState.QUEUED, null, 1, "a")), List.of(inProgress("a"))));
        assertEquals(quiet(), decide(queue(failed, entry(2, EntryState.LANDED, null, 1, "a")), List.of(inProgress("a"))));
    }

    @Test
    void d29VerifyingAfterAFaultIsNothing() {
        assertEquals(quiet(), decide(queue(entry(1, EntryState.VERIFYING, null, 5, "a")), List.of(inProgress("a"))));
    }

    @Test
    void d30FailuresBeforeTheRoundStartDontCount() {
        Queue.Entry after = entry(3, EntryState.FAILED, "BUILD_FAILED", 1, "a");
        ItemFacts redesigned = new ItemFacts(path("a"), view("a", Status.IN_PROGRESS, "claude/a"), true, null,
                NOW.minus(Duration.ofHours(4)), REWORK, NOW.minus(Duration.ofHours(4)), NOW.minus(Duration.ofHours(1)), true, null);
        Dispatch d = decide(queue(entry(1, EntryState.FAILED, "BUILD_FAILED", 9, "a"),
                entry(2, EntryState.FAILED, "BUILD_FAILED", 6, "a"), after), List.of(redesigned));
        assertEquals(List.of(landing(after, Kind.TRIAGE_FIX, "a")), d.starts());
    }

    @Test
    void d31OneUnreadableItemLeavesTheOthers() {
        ItemFacts unreadable = new ItemFacts(path("a"), new ItemView(path("a"), null, null, List.of(),
                "no front matter"), true, null, null, null, NOW.minus(Duration.ofDays(1)), null, false, null);
        Queue.Entry b = entry(2, EntryState.FAILED, "BUILD_FAILED", 1, "b");
        Dispatch d = decide(queue(entry(1, EntryState.FAILED, "BUILD_FAILED", 2, "a"), b),
                List.of(unreadable, inProgress("b")));
        assertEquals(List.of(landing(b, Kind.TRIAGE_FIX, "b")), d.starts());
        assertEquals(List.of(Saying.ITEM_UNREADABLE), whats(d));
        assertEquals("backlog/a.md", d.said().getFirst().subject());
    }

    @Test
    void d32ASecondFailureUnderANewId() {
        Queue.Entry first = entry(1, EntryState.FAILED, "BUILD_FAILED", 9, "a");
        Queue.Entry second = entry(2, EntryState.FAILED, "BUILD_FAILED", 1, "a");
        Started triaged = new Started("refs/dispatch/landing/" + first.id(), NOW.minus(Duration.ofHours(8)),
                Kind.TRIAGE_FIX, List.of(path("a")));
        Dispatch d = decide(queue(first, second), List.of(inProgress("a", NOW.minus(Duration.ofHours(2)))),
                List.of(triaged));
        assertEquals(List.of(landing(second, Kind.TRIAGE_DIAGNOSE, "a")), d.starts());
        assertEquals(landing(second, Kind.TRIAGE_DIAGNOSE, "a"), d.next());
    }

    // ---- what the shell must hand it ----

    @Test
    void anItemAnEntryNamesWithNoFactsIsTheShellsFault() {
        assertThrows(IllegalArgumentException.class, () -> decide(queue(entry(1, EntryState.FAILED, "BUILD_FAILED", 2,
                "a")), List.of()));
    }

    @Test
    void anEntryNamingNoItemsPathIsSaidUnreadable() {
        Queue.Entry odd = new Queue.Entry(id(1), NOW.minus(Duration.ofHours(1)), EntryState.FAILED, "BUILD_FAILED", null,
                List.of(), null, CANDIDATE, MAIN, List.of("docs/a.md"));
        Dispatch d = decide(queue(odd), List.of());
        assertEquals(List.of(Saying.ITEM_UNREADABLE), whats(d));
        assertEquals(List.of(), d.starts());
    }

    @Test
    void theKeysAreNonePrefixOfAnother() {
        Queue.Entry failed = entry(1, EntryState.FAILED, "BUILD_FAILED", 2, "a");
        Dispatch d = decide(queue(failed), List.of(inProgress("a"), rework("b"),
                needsDecision("c", new Question(1, ReturnsTo.BUILD, true))));
        List<String> refs = d.starts().stream().map(Start::ref).toList();
        assertEquals(3, refs.size());
        for (String r : refs) {
            for (String s : refs) {
                assertTrue(r.equals(s) || !s.startsWith(r + "/") && !s.equals(r), r + " under " + s);
            }
        }
    }

    // ---- fixtures ----

    private static Dispatch decide(Queue q, List<ItemFacts> facts) {
        return Dispatcher.decide(q, facts, List.of(), NOW);
    }

    private static Dispatch decide(Queue q, List<ItemFacts> facts, List<Started> started) {
        return Dispatcher.decide(q, facts, started, NOW);
    }

    private static Dispatch quiet() {
        return new Dispatch(List.of(), null, List.of(), List.of());
    }

    private static List<Saying> whats(Dispatch d) {
        return d.said().stream().map(Said::what).toList();
    }

    private static ItemPath path(String slug) {
        return new ItemPath(slug);
    }

    private static ItemView view(String slug, Status status, String stream, Question... questions) {
        return new ItemView(path(slug), status, stream, List.of(questions), null);
    }

    /** An in-progress item in the lifecycle form, its stream an hour old. */
    private static ItemFacts inProgress(String slug) {
        return inProgress(slug, NOW.minus(Duration.ofHours(1)));
    }

    private static ItemFacts inProgress(String slug, Instant streamTip) {
        return new ItemFacts(path(slug), view(slug, Status.IN_PROGRESS, "claude/" + slug), true, null, null, null,
                NOW.minus(Duration.ofDays(2)), streamTip, true, null);
    }

    private static ItemFacts onMain(String slug, Status status, String stream) {
        return new ItemFacts(path(slug), view(slug, status, stream), true, null, null, null, NOW.minus(Duration.ofDays(2)),
                null, false, null);
    }

    /** Set to rework five hours ago, by commit {@link #REWORK}. */
    private static ItemFacts rework(String slug) {
        Instant at = NOW.minus(Duration.ofHours(5));
        return new ItemFacts(path(slug), view(slug, Status.REWORK, "claude/" + slug), true, null, at, REWORK, at,
                NOW.minus(Duration.ofHours(6)), true, null);
    }

    /** Needs a decision, its last change - the question or its answer - two hours ago. */
    /** Needs a decision, its one Question answered by {@code answer}; last changed and its stream as given. */
    private static ItemFacts answered(String slug, Answer answer, Instant moved, Instant streamTip) {
        return new ItemFacts(path(slug), view(slug, Status.NEEDS_DECISION, "claude/" + slug,
                new Question(1, ReturnsTo.BUILD, true)), true, null, null, null, moved, streamTip, true, answer);
    }

    private static Started answerStarted(Instant at) {
        return new Started("refs/dispatch/answer/a/" + ANSWER.substring(0, 12), at, Kind.RETURNS_TO_BUILD,
                List.of(path("a")));
    }

    private static ItemFacts needsDecision(String slug, Question... questions) {
        return new ItemFacts(path(slug), view(slug, Status.NEEDS_DECISION, "claude/" + slug, questions), true, null,
                null, null, NOW.minus(Duration.ofHours(2)), NOW.minus(Duration.ofHours(3)), true,
                questions.length > 0 && view(slug, Status.NEEDS_DECISION, null, questions).answered() ? ANSWERED : null);
    }

    private static String id(int n) {
        return String.format("20261130T%02d0000Z-%08d", n % 24, n);
    }

    /** Entry {@code n}, submitted {@code hoursAgo}, naming {@code slugs}' items in order. */
    private static Queue.Entry entry(int n, EntryState state, String reason, int hoursAgo, String... slugs) {
        List<String> items = Arrays.stream(slugs).map(s -> "backlog/" + s + ".md").toList();
        String candidate = state == EntryState.BOUNCED || state == EntryState.QUEUED ? null : CANDIDATE;
        String builtOn = state == EntryState.QUEUED ? null : MAIN;
        return new Queue.Entry(id(n), NOW.minus(Duration.ofHours(hoursAgo)), state, reason, null, List.of(), null,
                candidate, builtOn, items);
    }

    private static Queue.Entry bounced(int n, int hoursAgo, List<String> named, String... slugs) {
        Queue.Entry e = entry(n, EntryState.BOUNCED, "CONFLICT", hoursAgo, slugs);
        return new Queue.Entry(e.id(), e.submitted(), e.state(), e.reason(), null, named, null, null, MAIN, e.items());
    }

    private static Queue queue(Queue.Entry... entries) {
        List<Queue.Entry> in = new ArrayList<>(List.of(entries));
        return new Queue(NOW, MAIN, null, in);
    }

    private static Start landing(Queue.Entry e, Kind kind, String... slugs) {
        return new Start("refs/dispatch/landing/" + e.id(), kind, Arrays.stream(slugs).map(DispatcherTest::path).toList(),
                e.submitted(), e, null, MAIN);
    }
}
