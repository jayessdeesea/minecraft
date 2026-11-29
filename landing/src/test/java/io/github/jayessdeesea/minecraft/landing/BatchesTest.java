package io.github.jayessdeesea.minecraft.landing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static io.github.jayessdeesea.minecraft.landing.Fixtures.RUN;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.T0;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.attempt;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.batchId;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.bounced;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.failed;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.fault;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.id;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.journal;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.seen;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.sha;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.stacked;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.verified;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.withdrawn;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Every batch the journal holds, each with the records that are its own (backlog/landing-batches.md, "The unit and its
 * state"): a Batch header and what names it; the probes and flakes after it, of the batch last formed; and that
 * batch's charge or withdrawal of a member. An Attempt written before batches is a batch of one with the records about
 * its entry up to the next batch. A log reads {@code B<batch> on <base> [<members>]: <records>}, {@code -} for no id.
 */
class BatchesTest {

    static Stream<Arguments> table() {
        return Stream.of(
                // journal -> its batches
                Arguments.of(journal(), List.of()),
                // the journal before batches: each Attempt a batch of one, with what follows about its entry
                Arguments.of(journal(attempt(1), verified(1, 101)), List.of("- on 1 [1]: Attempt 1, Verified 1")),
                Arguments.of(journal(attempt(1), fault(FaultKind.VERIFY_TIMEOUT, 1, 0), attempt(1), failed(1)),
                        List.of("- on 1 [1]: Attempt 1, Fault 1", "- on 1 [1]: Attempt 1, Failed 1")),
                // records about another entry, about none, or about main are no batch's
                Arguments.of(journal(attempt(1), bounced(2, BounceReason.CONFLICT), fault(FaultKind.FETCH_FAILED, 0),
                                seen(3), attempt(2), verified(2, 102)),
                        List.of("- on 1 [1]: Attempt 1", "- on 1 [2]: Attempt 2, Verified 2")),
                // a batch: its header, its Attempts, its probes and its Verifieds
                Arguments.of(journal(stacked(1, 1, 2), probe(102, Scope.WHOLE), red("a.ATest"),
                                probe(102, Scope.TESTS, "a.ATest"), passed(), verifiedIn(1, 1), verifiedIn(2, 1)),
                        List.of("B1 on 1 [1, 2]: Batch, Attempt 1, Attempt 2, Probe, Probed, Probe, Probed, Verified 1,"
                                + " Verified 2")),
                // a batch with no verdict, its members then alone
                Arguments.of(journal(stacked(1, 1, 2), probe(102, Scope.WHOLE), fault(FaultKind.VERIFY_STALLED, 0, 1, 0),
                                stacked(2, 1), stacked(3, 2)),
                        List.of("B1 on 1 [1, 2]: Batch, Attempt 1, Attempt 2, Probe, Fault",
                                "B2 on 1 [1]: Batch, Attempt 1", "B3 on 1 [2]: Batch, Attempt 2")),
                // the charge and a withdrawal are the batch's; a hold is the forming's, before any header
                Arguments.of(journal(held(3, 1), stacked(1, 1, 2), probe(102, Scope.WHOLE), red("a.ATest"), failed(2)),
                        List.of("B1 on 1 [1, 2]: Batch, Attempt 1, Attempt 2, Probe, Probed, Failed 2")),
                Arguments.of(journal(stacked(1, 1, 2), withdrawn(1)),
                        List.of("B1 on 1 [1, 2]: Batch, Attempt 1, Attempt 2, Withdrawn 1")),
                // after a batch, a member's bounce or fault in no batch is the next forming's, and another's charge none
                Arguments.of(journal(stacked(1, 1, 2), bounced(1, BounceReason.CONFLICT), fault(FaultKind.MERGE_TREE, 2, 5),
                                failed(3)),
                        List.of("B1 on 1 [1, 2]: Batch, Attempt 1, Attempt 2")),
                // a record naming a batch is that batch's, wherever it stands; a probe is the batch last formed
                Arguments.of(journal(stacked(1, 1, 2), stacked(2, 3), fault(FaultKind.VERIFY_STALLED, 0, 1, 0),
                                probe(103, Scope.BUILD)),
                        List.of("B1 on 1 [1, 2]: Batch, Attempt 1, Attempt 2, Fault", "B2 on 1 [3]: Batch, Attempt 3, Probe")),
                // a flake is the batch's whose candidate it reran
                Arguments.of(journal(stacked(1, 1, 2), probe(102, Scope.WHOLE), red("a.ATest"),
                                probe(102, Scope.TESTS, "a.ATest"), passed(), flake(102, "a.ATest")),
                        List.of("B1 on 1 [1, 2]: Batch, Attempt 1, Attempt 2, Probe, Probed, Probe, Probed, Flake")),
                // a probe with no batch formed is no batch's, nor is one after an Attempt in no batch
                Arguments.of(journal(probe(101, Scope.WHOLE), attempt(1), probe(101, Scope.WHOLE)),
                        List.of("- on 1 [1]: Attempt 1")),
                // an Attempt naming a batch the journal never formed is no batch's: I9 names it
                Arguments.of(journal(attempt(1, 9)), List.of()),
                // the journal before batches, then batches
                Arguments.of(journal(attempt(1), verified(1, 101), stacked(1, 2, 3)),
                        List.of("- on 1 [1]: Attempt 1, Verified 1", "B1 on 1 [2, 3]: Batch, Attempt 2, Attempt 3")));
    }

    @ParameterizedTest
    @MethodSource("table")
    void theJournalsBatches(List<JournalRecord> journal, List<String> expected) {
        assertEquals(expected, Batches.of(journal).stream().map(BatchesTest::line).toList());
    }

    /** A batch's members as its header stacked them; an Attempt before batches is its entry alone on its parent. */
    @Test
    void theMembers() {
        BatchLog stack = Batches.of(journal(stacked(1, 1, 2))).getFirst();
        assertEquals(Optional.of(batchId(1)), stack.id());
        assertEquals(List.of(new Member(id(1), sha(101), sha(1), null), new Member(id(2), sha(102), sha(101), null)),
                stack.members());
        BatchLog alone = Batches.of(journal(attempt(1))).getFirst();
        assertEquals(Optional.empty(), alone.id());
        assertEquals(sha(1), alone.base());
        assertEquals(List.of(new Member(id(1), sha(101), sha(1), null)), alone.members());
    }

    static JournalRecord.Probe probe(int candidate, Scope scope, String... tests) {
        return new JournalRecord.Probe(RUN, T0, sha(candidate), scope, List.of(tests));
    }

    static JournalRecord.Probed red(String... failing) {
        return new JournalRecord.Probed(RUN, T0, false, List.of(failing), List.of(), List.of("[ERROR] Tests run: 1, Failures: 1"));
    }

    static JournalRecord.Probed passed() {
        return new JournalRecord.Probed(RUN, T0, true, List.of(), List.of(), List.of());
    }

    /** Entry {@code id}'s candidate verified as a member of batch {@code batch}. */
    static JournalRecord.Verified verifiedIn(int id, int batch) {
        return new JournalRecord.Verified(RUN, T0, id(id), sha(100 + id), sha(1), null, batchId(batch));
    }

    static JournalRecord.Held held(int id, int ahead) {
        return new JournalRecord.Held(RUN, T0, id(id), List.of("a.txt"), List.of(id(ahead)));
    }

    static JournalRecord.Flake flake(int candidate, String... tests) {
        return new JournalRecord.Flake(RUN, T0, sha(candidate), List.of(tests));
    }

    static String line(BatchLog log) {
        String id = log.id().map(b -> "B" + number(b.value())).orElse("-");
        String members = log.members().stream().map(m -> String.valueOf(number(m.id().value())))
                .collect(Collectors.joining(", "));
        String records = log.records().stream()
                .map(r -> r.getClass().getSimpleName() + r.entry().map(e -> " " + number(e.value())).orElse(""))
                .collect(Collectors.joining(", "));
        return id + " on " + Integer.parseInt(log.base().value(), 16) + " [" + members + "]: " + records;
    }

    private static int number(String stamped) {
        return Integer.parseInt(stamped.substring(stamped.indexOf('-') + 1), 16);
    }
}
