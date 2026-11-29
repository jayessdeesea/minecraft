package io.github.jayessdeesea.minecraft.landing;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static io.github.jayessdeesea.minecraft.landing.Fixtures.RUN;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.T0;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.attempt;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.batchId;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.fault;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.id;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.journal;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.passed;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.probe;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.sha;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.stacked;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The pre-push hook's question, the journal's part of it (backlog/landing-batches.md, "Pure decisions"): a batch lands
 * whole, so a push of main may go when the journal's last n records are the Verifieds of its header's n members in
 * order, member 1 on the base and each on the one before, pushing member n's candidate on the base - whatever stands
 * before them, an earlier land cut short included; never a prefix, a broken chain, or with another record last.
 * An entry alone - a Verified in no batch last - answers as {@code Landing.mayPush} does today: its candidate on its
 * parent. Batch 1 stacks entries 1, 2 and 3 on commit 1, their candidates 101, 102 and 103.
 */
class MayPushTest {

    /** Entry {@code id} verified in batch {@code batch}: candidate {@code candidate} on {@code parent}. */
    private static JournalRecord.Verified in(int id, int batch, int candidate, int parent) {
        return new JournalRecord.Verified(RUN, T0, id(id), sha(candidate), sha(parent), null, batchId(batch));
    }

    /** Entry {@code id} verified alone: candidate {@code candidate} on {@code parent}, exempt or not. */
    private static JournalRecord.Verified alone(int id, int candidate, int parent, String exempt) {
        return new JournalRecord.Verified(RUN, T0, id(id), sha(candidate), sha(parent), exempt);
    }

    private static final List<JournalRecord> STACK = journal(stacked(1, 1, 2, 3), probe(103, Scope.WHOLE), passed());

    static Stream<Arguments> today() {
        return Stream.of(
                // journal, sha pushed, main's sha -> may push; an entry alone, as Landing.mayPush answers today
                Arguments.of(journal(), 101, 1, false),
                Arguments.of(journal(attempt(1), alone(1, 101, 1, null)), 101, 1, true),
                Arguments.of(journal(attempt(1), alone(1, 101, 1, "no verify: docs")), 101, 1, true),
                Arguments.of(journal(attempt(1), alone(1, 101, 1, null)), 102, 1, false),
                Arguments.of(journal(attempt(1), alone(1, 101, 1, null)), 101, 2, false),
                Arguments.of(journal(attempt(1), alone(1, 101, 1, null)), 1, 1, false),
                Arguments.of(journal(attempt(1)), 101, 1, false),
                Arguments.of(journal(attempt(1), alone(1, 101, 1, null), fault(FaultKind.PUSH_REFUSED, 1, 0)), 101, 1, false),
                // only the last counts: an earlier Verified, or a later one's parent, is not pushed
                Arguments.of(journal(alone(1, 101, 1, null), alone(2, 102, 1, null)), 101, 1, false),
                Arguments.of(journal(alone(1, 101, 1, null), alone(2, 102, 101, null)), 102, 101, true),
                Arguments.of(journal(alone(1, 101, 1, null), alone(2, 102, 101, null)), 102, 1, false));
    }

    static Stream<Arguments> batches() {
        return Stream.of(
                // the whole run, member 3 pushed on the base
                Arguments.of(journal(STACK, in(1, 1, 101, 1), in(2, 1, 102, 101), in(3, 1, 103, 102)), 103, 1, true),
                // not on its parent: a batch lands on its base
                Arguments.of(journal(STACK, in(1, 1, 101, 1), in(2, 1, 102, 101), in(3, 1, 103, 102)), 103, 102, false),
                // a prefix of the run is never pushed
                Arguments.of(journal(STACK, in(1, 1, 101, 1), in(2, 1, 102, 101), in(3, 1, 103, 102)), 102, 1, false),
                Arguments.of(journal(STACK, in(1, 1, 101, 1), in(2, 1, 102, 101), in(3, 1, 103, 102)), 101, 1, false),
                // members 1 to k of the batch, k short of all of them: a batch lands whole, or not at all
                Arguments.of(journal(STACK, in(1, 1, 101, 1), in(2, 1, 102, 101)), 102, 1, false),
                // landed again after a crash, nothing written between: the last n records are the whole batch's
                Arguments.of(journal(STACK, in(1, 1, 101, 1), in(2, 1, 102, 101), in(1, 1, 101, 1), in(2, 1, 102, 101),
                        in(3, 1, 103, 102)), 103, 1, true),
                Arguments.of(journal(STACK, in(1, 1, 101, 1), in(2, 1, 102, 101), in(3, 1, 103, 102), in(1, 1, 101, 1),
                        in(2, 1, 102, 101), in(3, 1, 103, 102)), 103, 1, true),
                Arguments.of(journal(stacked(2, 4), in(4, 2, 104, 1), in(4, 2, 104, 1)), 104, 1, true),
                // a re-land cut short is a prefix
                Arguments.of(journal(STACK, in(1, 1, 101, 1), in(2, 1, 102, 101), in(3, 1, 103, 102), in(1, 1, 101, 1)),
                        101, 1, false),
                // a batch of one: its member on the base, as alone
                Arguments.of(journal(stacked(2, 4), in(4, 2, 104, 1)), 104, 1, true),
                // a broken chain
                Arguments.of(journal(STACK, in(1, 1, 101, 1), in(2, 1, 102, 1), in(3, 1, 103, 102)), 103, 1, false),
                // a run not begun at member 1, on the base
                Arguments.of(journal(STACK, in(2, 1, 102, 101), in(3, 1, 103, 102)), 103, 101, false),
                Arguments.of(journal(STACK, in(2, 1, 102, 101), in(3, 1, 103, 102)), 103, 1, false),
                // members out of the header's order
                Arguments.of(journal(STACK, in(2, 1, 101, 1), in(1, 1, 102, 101)), 102, 1, false),
                // another record last
                Arguments.of(journal(STACK, in(1, 1, 101, 1), in(2, 1, 102, 101), in(3, 1, 103, 102),
                        fault(FaultKind.PUSH_REFUSED, 0, 1, 0)), 103, 1, false),
                // the last records are one batch's: an earlier batch's Verifieds are not in them
                Arguments.of(journal(stacked(2, 4), in(4, 2, 104, 1), STACK, in(1, 1, 101, 1), in(2, 1, 102, 101),
                        in(3, 1, 103, 102)), 103, 1, true),
                Arguments.of(journal(stacked(2, 4), in(4, 2, 104, 1), STACK, in(1, 1, 101, 1)), 104, 1, false),
                Arguments.of(journal(stacked(2, 4), in(4, 2, 104, 1), STACK, in(1, 1, 101, 1)), 101, 1, false),
                // a batch the journal never formed
                Arguments.of(journal(in(1, 7, 101, 1)), 101, 1, false));
    }

    @ParameterizedTest
    @MethodSource("today")
    void anEntryAloneAnswersAsToday(List<JournalRecord> journal, int sha, int remote, boolean expected) {
        assertEquals(expected, MayPush.allows(journal, sha(sha), sha(remote)));
        assertEquals(today(journal, sha(sha), sha(remote)), expected, "Landing.mayPush's answer");
    }

    @ParameterizedTest
    @MethodSource("batches")
    void aBatchPushesItsRunOnItsBase(List<JournalRecord> journal, int sha, int remote, boolean expected) {
        assertEquals(expected, MayPush.allows(journal, sha(sha), sha(remote)));
    }

    /** {@code Landing.mayPush}'s journal question as it stands, so every row of today's table is checked against it. */
    private static boolean today(List<JournalRecord> records, Sha sha, Sha remoteSha) {
        return !records.isEmpty() && records.getLast() instanceof JournalRecord.Verified v
                && v.candidate().equals(sha) && v.parent().equals(remoteSha);
    }
}
