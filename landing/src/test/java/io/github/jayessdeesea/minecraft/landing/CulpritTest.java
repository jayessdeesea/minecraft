package io.github.jayessdeesea.minecraft.landing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static io.github.jayessdeesea.minecraft.landing.Fixtures.RUN2;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.T0;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.alone;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.attempt;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.failed;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.fault;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.flake;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.journal;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.landed;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.landing;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.number;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.passed;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.probe;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.red;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.sha;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.stacked;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.stackedExempt;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.unbuilt;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.verified;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.withdrawn;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What a batch does next, from its own records, main and the policy (backlog/landing-batches.md, "Pure decisions",
 * {@code Culprit.next}'s table, a row each). Batch 1 stacks entries 1, 2 and 3 on commit 1, their candidates 101, 102
 * and 103; the tip is 103. A whole red names {@code a.ATest}; a bisect probes the middle prefix, so 101 first. Main is
 * commit 1 unless a row moves it to 2; the confirm is on unless a row turns it off. A next step reads {@code probe
 * <candidate> <scope> [tests]}, {@code land <members>}, {@code charge <member>} ({@code + fault} when the exemption is
 * wrong), {@code flake <candidate> <tests>} or {@code over <why>}.
 */
class CulpritTest {

    private static final String A = "a.ATest";
    private static final List<JournalRecord> THREE = stacked(1, 1, 2, 3);
    private static final List<JournalRecord> ONE = stacked(1, 1);
    private static final Policy CONFIRM = new Policy(8, true);
    private static final Policy NO_CONFIRM = new Policy(8, false);
    private static final Landings NONE = landed();

    /** The tip red on {@code a.ATest}, then red again on it alone: a bisect on it follows. */
    private static final List<JournalRecord> CONFIRMED_RED = journal(THREE, probe(103, Scope.WHOLE), red(A),
            probe(103, Scope.TESTS, A), red(A));

    private static Arguments row(List<JournalRecord> journal, String expected) {
        return Arguments.of(journal, NONE, 1, CONFIRM, expected);
    }

    static Stream<Arguments> table() {
        return Stream.of(
                // no probe: the tip, whole
                row(THREE, "probe 103 WHOLE"),
                // every member exempt: land, no probe
                row(stackedExempt(1, Set.of(1, 2, 3), 1, 2, 3), "land 1,2,3"),
                // tip whole passed: land all
                row(journal(THREE, probe(103, Scope.WHOLE), passed()), "land 1,2,3"),
                // tip red, failing {A}: the confirm
                row(journal(THREE, probe(103, Scope.WHOLE), red(A)), "probe 103 TESTS a.ATest"),
                // confirm passed: a flake, over, members rejoin
                row(journal(THREE, probe(103, Scope.WHOLE), red(A), probe(103, Scope.TESTS, A), passed()),
                        "flake 103 a.ATest"),
                row(journal(THREE, probe(103, Scope.WHOLE), red(A), probe(103, Scope.TESTS, A), passed(), flake(103, A)),
                        "over FLAKE"),
                // confirm red: bisect on {A}, the first failing prefix charged
                row(CONFIRMED_RED, "probe 101 TESTS a.ATest"),
                row(journal(CONFIRMED_RED, probe(101, Scope.TESTS, A), passed()), "probe 102 TESTS a.ATest"),
                row(journal(CONFIRMED_RED, probe(101, Scope.TESTS, A), passed(), probe(102, Scope.TESTS, A), red(A)),
                        "charge 2"),
                row(journal(CONFIRMED_RED, probe(101, Scope.TESTS, A), red(A)), "charge 1"),
                row(journal(CONFIRMED_RED, probe(101, Scope.TESTS, A), passed(), probe(102, Scope.TESTS, A), passed()),
                        "charge 3"),
                row(journal(CONFIRMED_RED, probe(101, Scope.TESTS, A), red(A), failed(1)), "over CHARGED"),
                // red with no failing class: the tip on a build, then a bisect on a build
                row(journal(THREE, probe(103, Scope.WHOLE), unbuilt()), "probe 103 BUILD"),
                row(journal(THREE, probe(103, Scope.WHOLE), unbuilt(), probe(103, Scope.BUILD), unbuilt()),
                        "probe 101 BUILD"),
                row(journal(THREE, probe(103, Scope.WHOLE), unbuilt(), probe(103, Scope.BUILD), unbuilt(),
                        probe(101, Scope.BUILD), passed(), probe(102, Scope.BUILD), unbuilt()), "charge 2"),
                // a batch of one whose member must go alone, red: charged at once, as today
                row(journal(alone(1, 1, "two flake batches running"), probe(101, Scope.WHOLE), red(A)), "charge 1"),
                // a lone member not marked alone gets the confirm like any other
                row(journal(ONE, probe(101, Scope.WHOLE), red(A)), "probe 101 TESTS a.ATest"),
                row(journal(ONE, probe(101, Scope.WHOLE), red(A), probe(101, Scope.TESTS, A), red(A)), "charge 1"),
                row(journal(ONE, probe(101, Scope.WHOLE), red(A), probe(101, Scope.TESTS, A), passed()), "flake 101 a.ATest"),
                // a batch of one red with no failing class: nothing to bisect, charged as today
                row(journal(ONE, probe(101, Scope.WHOLE), unbuilt()), "charge 1"),
                // a mid-bisect probe red on other tests than {A}: red is red, the culprit at or below it
                row(journal(CONFIRMED_RED, probe(101, Scope.TESTS, A), red("b.BTest")), "charge 1"),
                // a build probe passes on a tip red with no failing class: no verdict, members alone
                row(journal(THREE, probe(103, Scope.WHOLE), unbuilt(), probe(103, Scope.BUILD), passed()), "over ALONE"),
                // a Probe with nothing after it, in a later run: the crash reading - alone, or a batch of one again
                row(journal(THREE, probe(103, Scope.WHOLE)), "over ALONE"),
                row(journal(CONFIRMED_RED, probe(101, Scope.TESTS, A)), "over ALONE"),
                row(journal(ONE, probe(101, Scope.WHOLE)), "over AGAIN"),
                // the watchdog ended a probe: n > 1 no verdict, members alone; a batch of one keeps today's strikes
                row(journal(THREE, probe(103, Scope.WHOLE), fault(FaultKind.VERIFY_STALLED, 0, 1, 0)), "over ALONE"),
                row(journal(THREE, probe(103, Scope.WHOLE), fault(FaultKind.VERIFY_TIMEOUT, 0, 1, 0)), "over ALONE"),
                row(journal(ONE, probe(101, Scope.WHOLE), fault(FaultKind.VERIFY_TIMEOUT, 1, 1, 0)), "over AGAIN"),
                // an integrator fault on a probe: the same probe (the back-off and the halt are the integrator's)
                row(journal(THREE, probe(103, Scope.WHOLE), fault(FaultKind.VERIFY_NO_RESULT, 0, 1, 0)), "probe 103 WHOLE"),
                row(journal(CONFIRMED_RED, probe(101, Scope.TESTS, A), fault(FaultKind.VERIFY_TAMPERED, 0, 1, 0)),
                        "probe 101 TESTS a.ATest"),
                row(journal(ONE, probe(101, Scope.WHOLE), fault(FaultKind.VERIFY_NO_RESULT, 1, 1, 0)), "probe 101 WHOLE"),
                // main moved, no member on it: over, re-form - before a probe, mid-search, or about to land
                Arguments.of(THREE, NONE, 2, CONFIRM, "over MAIN_MOVED"),
                Arguments.of(CONFIRMED_RED, NONE, 2, CONFIRM, "over MAIN_MOVED"),
                Arguments.of(journal(THREE, probe(103, Scope.WHOLE), passed()), NONE, 2, CONFIRM, "over MAIN_MOVED"),
                Arguments.of(stackedExempt(1, Set.of(1, 2, 3), 1, 2, 3), NONE, 2, CONFIRM, "over MAIN_MOVED"),
                // landed: every member on main
                Arguments.of(journal(THREE, probe(103, Scope.WHOLE), passed()), landed(landing(101, 1), landing(102, 2),
                        landing(103, 3)), 103, CONFIRM, "over LANDED"),
                // a withdrawal of a member mid-search: over, the rest re-form
                row(journal(THREE, withdrawn(2)), "over WITHDRAWN"),
                row(journal(CONFIRMED_RED, probe(101, Scope.TESTS, A), passed(), withdrawn(3)), "over WITHDRAWN"),
                // a withdrawal or a charge after the batch was over is not mid-search: what ended it stands
                row(journal(THREE, probe(103, Scope.WHOLE), red(A), probe(103, Scope.TESTS, A), passed(), flake(103, A),
                        withdrawn(2)), "over FLAKE"),
                row(journal(THREE, probe(103, Scope.WHOLE), fault(FaultKind.VERIFY_STALLED, 0, 1, 0), withdrawn(2)),
                        "over ALONE"),
                row(journal(THREE, probe(103, Scope.WHOLE), fault(FaultKind.VERIFY_STALLED, 0, 1, 0), failed(2)),
                        "over ALONE"),
                row(journal(THREE, probe(103, Scope.WHOLE), unbuilt(), probe(103, Scope.BUILD), passed(), withdrawn(1)),
                        "over ALONE"),
                row(journal(THREE, probe(103, Scope.WHOLE), withdrawn(2)), "over ALONE"),
                Arguments.of(journal(THREE, probe(103, Scope.WHOLE), passed(), withdrawn(2)), landed(landing(101, 1),
                        landing(102, 2), landing(103, 3)), 103, CONFIRM, "over LANDED"),
                // the culprit exempt: charged, and a fault - the exemption's list is wrong
                row(journal(stackedExempt(1, Set.of(2), 1, 2, 3), probe(103, Scope.WHOLE), red(A), probe(103, Scope.TESTS, A),
                        red(A), probe(101, Scope.TESTS, A), passed(), probe(102, Scope.TESTS, A), red(A)), "charge 2 + fault"),
                // the confirm off: a red is bisected at once, and a batch of one charged at once, as today
                Arguments.of(journal(THREE, probe(103, Scope.WHOLE), red(A)), NONE, 1, NO_CONFIRM, "probe 101 TESTS a.ATest"),
                Arguments.of(journal(ONE, probe(101, Scope.WHOLE), red(A)), NONE, 1, NO_CONFIRM, "charge 1"),
                // a land that the push did not make, main unmoved: land again
                row(journal(THREE, probe(103, Scope.WHOLE), passed(), fault(FaultKind.PUSH_REFUSED, 0, 1, 0)), "land 1,2,3"),
                // a batch of one folded from an Attempt written before batches, unnamed: read as any batch of one
                row(journal(attempt(1)), "probe 101 WHOLE"),
                row(journal(attempt(1), verified(1, 101)), "probe 101 WHOLE"),
                row(journal(attempt(1), fault(FaultKind.VERIFY_TIMEOUT, 1, 0)), "probe 101 WHOLE"),
                row(journal(attempt(1), failed(1)), "over CHARGED"),
                row(journal(attempt(1), withdrawn(1)), "over WITHDRAWN"),
                Arguments.of(journal(attempt(1), verified(1, 101)), landed(landing(101, 1)), 101, CONFIRM, "over LANDED"),
                // two members: the bisect's middle is the first
                row(journal(stacked(1, 1, 2), probe(102, Scope.WHOLE), red(A), probe(102, Scope.TESTS, A), red(A)),
                        "probe 101 TESTS a.ATest"));
    }

    @ParameterizedTest
    @MethodSource("table")
    void theNextStep(List<JournalRecord> journal, Landings landings, int mainTip, Policy policy, String expected) {
        BatchLog batch = Batches.of(journal).getLast();
        assertEquals(expected, line(Culprit.next(batch, landings, sha(mainTip), policy)));
    }

    /** The charge says why, from the red that named the culprit, so a later run tells its author from the journal. */
    @Test
    void theChargeSaysWhy() {
        BatchLog batch = Batches.of(journal(CONFIRMED_RED, probe(101, Scope.TESTS, A), red(A))).getLast();
        Culprit.Next.Charge charge = (Culprit.Next.Charge) Culprit.next(batch, NONE, sha(1), CONFIRM);
        assertTrue(charge.detail().contains(sha(101).value()) && charge.detail().contains("a.ATest")
                && charge.detail().contains("[ERROR] Tests run: 1, Failures: 1"), charge.detail());
        assertEquals(Optional.empty(), charge.fault());
    }

    /** Records the search could not have written are the journal's fault, said loud, never read past. */
    @Test
    void aProbeNotDueIsRefused() {
        BatchLog wrong = Batches.of(journal(THREE, probe(102, Scope.WHOLE), passed())).getLast();
        assertThrows(IllegalStateException.class, () -> Culprit.next(wrong, NONE, sha(1), CONFIRM));
        BatchLog part = Batches.of(journal(THREE, probe(103, Scope.WHOLE), passed())).getLast();
        assertThrows(IllegalStateException.class, () -> Culprit.next(part, landed(landing(101, 1)), sha(101), CONFIRM));
    }

    /** A probe answered in a later run than its own is still answered: the run's token is not the test. */
    @Test
    void aProbesAnswerIsTheRecordAfterIt() {
        JournalRecord.Probed later = new JournalRecord.Probed(RUN2, T0, true, List.of(), List.of(), List.of());
        BatchLog batch = Batches.of(journal(THREE, probe(103, Scope.WHOLE), later)).getLast();
        assertEquals("land 1,2,3", line(Culprit.next(batch, NONE, sha(1), CONFIRM)));
    }

    private static String line(Culprit.Next next) {
        return switch (next) {
            case Culprit.Next.Probe p -> ("probe " + Integer.parseInt(p.candidate().value(), 16) + " " + p.scope() + " "
                    + String.join(",", p.tests())).strip();
            case Culprit.Next.Land l -> "land " + l.members().stream().map(m -> String.valueOf(number(m.id())))
                    .collect(Collectors.joining(","));
            case Culprit.Next.Charge c -> "charge " + number(c.culprit().id()) + c.fault().map(f -> " + fault").orElse("");
            case Culprit.Next.Flake f -> "flake " + Integer.parseInt(f.candidate().value(), 16) + " " + String.join(",", f.tests());
            case Culprit.Next.Over o -> "over " + o.ending();
        };
    }

}
