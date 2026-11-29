package io.github.jayessdeesea.minecraft.landing;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static io.github.jayessdeesea.minecraft.landing.Fixtures.RUN;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.T0;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.batchId;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.cutover;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.id;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.landing;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.main;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.passed;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.probe;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.red;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.seen;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.sha;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.stacked;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.stackedExempt;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * I2 as rewritten and the new I9 (backlog/landing-batches.md, "Journal and audit"), everything else clean: cut over at
 * commit 1, batch 1 formed of entry 1 on it, its candidate commit 101 probed whole and passed, verified and landed, main
 * seen at 1 then 101, no integrator mid-step. A batch's run on main ends at a whole-suite pass, or is exempt throughout;
 * its records are its own, in its header's order, and never come after a later batch's header; and
 * {@code refs/landing/batch/*} is at most the last batch's. A Verified in no batch - every one written before batches -
 * is held to I2's first clause alone.
 */
class BatchAuditTest {

    private static final Main LANDED = main(landing(101, 1));
    private static final Set<Audit.Edge> FORWARD = Set.of(new Audit.Edge(sha(1), sha(101)));
    private static final Audit.Install INSTALLED = new Audit.Install(Optional.of("h1"), "h1", Optional.of(sha(2)),
            Optional.of(sha(2)));
    private static final List<String> NO_REFS = List.of();

    private static JournalRecord.Verified verified(int id, int batch) {
        return new JournalRecord.Verified(RUN, T0, id(id), sha(100 + id), sha(1), null, batchId(batch));
    }

    private static JournalRecord.Verified exempt(int id, int batch) {
        return new JournalRecord.Verified(RUN, T0, id(id), sha(100 + id), sha(1), "no verify: docs", batchId(batch));
    }

    /** The journal: the cutover and main seen at 1, then {@code parts}, then main seen at 101. */
    private static List<JournalRecord> journal(Object... parts) {
        List<JournalRecord> records = new ArrayList<>(List.of(cutover(1), seen(1)));
        records.addAll(Fixtures.journal(parts));
        records.add(seen(101));
        return records;
    }

    /** Batch 2 of entries 3 and 4 on main at 1 - candidates 103 on 1 and 104 on 103 - formed after the clean landing. */
    private static List<JournalRecord> second() {
        List<Member> members = List.of(new Member(id(3), sha(103), sha(1), null), new Member(id(4), sha(104), sha(103), null));
        return List.of(new JournalRecord.Batch(RUN, T0, batchId(2), sha(1), members),
                new JournalRecord.Attempt(RUN, T0, id(3), sha(103), sha(1), batchId(2)),
                new JournalRecord.Attempt(RUN, T0, id(4), sha(104), sha(103), batchId(2)));
    }

    private static final List<JournalRecord> CLEAN = journal(stacked(1, 1), probe(101, Scope.WHOLE), passed(),
            verified(1, 1));

    static Stream<Arguments> table() {
        return Stream.of(
                // journal, queued, batch refs, an integrator mid-step -> broken
                Arguments.of(CLEAN, ids(), NO_REFS, false, "[]"),
                // I2: the last commit of a batch's run on main has a whole-suite pass
                Arguments.of(journal(stacked(1, 1), verified(1, 1)), ids(), NO_REFS, false, "[I2]"),
                Arguments.of(journal(stacked(1, 1), probe(101, Scope.WHOLE), red("a.ATest"), verified(1, 1)), ids(), NO_REFS,
                        false, "[I2]"),
                Arguments.of(journal(stacked(1, 1), probe(101, Scope.BUILD), passed(), verified(1, 1)), ids(), NO_REFS,
                        false, "[I2]"),
                Arguments.of(journal(stacked(1, 1), probe(101, Scope.TESTS, "a.ATest"), passed(), verified(1, 1)), ids(),
                        NO_REFS, false, "[I2]"),
                // a flake's confirm and its record, then the entry landed on a whole pass of a batch of its own: clean;
                // a confirm that passed is no whole-suite pass to land on
                Arguments.of(journal(stacked(1, 1), probe(101, Scope.WHOLE), red("a.ATest"), probe(101, Scope.TESTS,
                        "a.ATest"), passed(), Fixtures.flake(101, "a.ATest"), stacked(2, 1), probe(101, Scope.WHOLE),
                        passed(), verified(1, 2)), ids(), NO_REFS, false, "[]"),
                Arguments.of(journal(stacked(1, 1), probe(101, Scope.WHOLE), red("a.ATest"), probe(101, Scope.TESTS,
                        "a.ATest"), passed(), verified(1, 1)), ids(), NO_REFS, false, "[I2]"),
                // or every landed member of that batch is exempt
                Arguments.of(journal(stackedExempt(1, Set.of(1), 1), exempt(1, 1)), ids(), NO_REFS, false, "[]"),
                // a pass before batches is the first clause's alone
                Arguments.of(journal(Fixtures.attempt(1), Fixtures.verified(1, 101)), ids(), NO_REFS, false, "[]"),
                // I9: an Attempt naming a batch the journal never formed, or of an entry its header does not list
                // (and with no batch formed, no pass of one: I2 as well)
                Arguments.of(journal(Fixtures.attempt(1, 1), probe(101, Scope.WHOLE), passed(), verified(1, 1)), ids(),
                        NO_REFS, false, "[I2, I9]"),
                Arguments.of(with(new JournalRecord.Attempt(RUN, T0, id(3), sha(103), sha(1), batchId(1))), ids(3), NO_REFS,
                        false, "[I9]"),
                // its members' Attempts in the header's order, each on the one before
                Arguments.of(with(second()), ids(3, 4), NO_REFS, false, "[]"),
                Arguments.of(with(second().get(0), second().get(2), second().get(1)), ids(3, 4), NO_REFS, false, "[I9]"),
                Arguments.of(with(second().get(0), second().get(1), new JournalRecord.Attempt(RUN, T0, id(4), sha(104),
                        sha(1), batchId(2))), ids(3, 4), NO_REFS, false, "[I9]"),
                // every Probe names one of the last batch's candidates
                Arguments.of(with(second(), probe(104, Scope.WHOLE)), ids(3, 4), NO_REFS, false, "[]"),
                Arguments.of(with(second(), probe(101, Scope.WHOLE)), ids(3, 4), NO_REFS, false, "[I9]"),
                Arguments.of(journal(probe(101, Scope.WHOLE), stacked(1, 1), probe(101, Scope.WHOLE), passed(),
                        verified(1, 1)), ids(), NO_REFS, false, "[I9]"),
                // no record names a batch after a later batch's header
                Arguments.of(with(second(), new JournalRecord.Fault(RUN, T0, FaultKind.VERIFY_NO_RESULT, id(1), "late",
                        batchId(1))), ids(3, 4), NO_REFS, false, "[I9]"),
                // refs/landing/batch/* is at most the last batch's, read between steps
                Arguments.of(CLEAN, ids(), List.of(batchId(1).value()), false, "[]"),
                Arguments.of(with(second()), ids(3, 4), List.of(batchId(1).value()), false, "[I9]"),
                Arguments.of(with(second()), ids(3, 4), List.of(batchId(1).value(), batchId(2).value()), false, "[I9]"),
                Arguments.of(CLEAN, ids(), List.of("not-a-batch"), false, "[I9]"),
                Arguments.of(with(second()), ids(3, 4), List.of(batchId(1).value()), true, "[]"));
    }

    @ParameterizedTest
    @MethodSource("table")
    void theBatchInvariants(List<JournalRecord> journal, Set<EntryId> queued, List<String> batchRefs, boolean midStep,
                            String expected) {
        Audit.Input input = new Audit.Input(journal, LANDED, Landings.of(LANDED.commits()), queued, FORWARD, !midStep, T0,
                INSTALLED, List.of(), batchRefs);
        assertEquals(expected, Audit.check(input).violations().stream().map(Audit.Violation::invariant).distinct().toList()
                .toString());
    }

    /** The clean journal, then {@code more}, then main seen at 101 again. */
    private static List<JournalRecord> with(Object... more) {
        List<JournalRecord> records = new ArrayList<>(CLEAN);
        records.addAll(Fixtures.journal(more));
        return records;
    }

    private static Set<EntryId> ids(int... ns) {
        return IntStream.of(ns).mapToObj(Fixtures::id).collect(Collectors.toSet());
    }
}
