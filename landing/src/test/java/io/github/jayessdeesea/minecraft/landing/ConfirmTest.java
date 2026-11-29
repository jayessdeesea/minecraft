package io.github.jayessdeesea.minecraft.landing;

import io.github.jayessdeesea.minecraft.landing.shell.Config;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Stream;

import static io.github.jayessdeesea.minecraft.landing.Fixtures.T0;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.batchId;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.fault;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.flake;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.id;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.journal;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.landed;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.passed;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.probe;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.red;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.sha;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.stacked;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The flake confirm wired (backlog/landing-batches.md, commit 7, decision 3): a whole red naming failing classes is
 * rerun on them first, so a flake charges no one. The confirm is on unless the config turns it off; a batch formed under
 * one setting reads under the other; a batch of one open once its whole red is in is taken up where it was, into its
 * confirm; a flake is no try, and its members re-form with the rest of the queue; and a waiter says its confirm.
 */
class ConfirmTest {

    private static final String A = "a.ATest";
    private static final Policy CONFIRM = new Policy(8, true);
    private static final Policy OFF = new Policy(8, false);
    private static final List<JournalRecord> THREE = stacked(1, 1, 2, 3);
    private static final List<JournalRecord> ONE = stacked(1, 1);

    /** Entry 1 alone in batch {@code batch}: red whole on {@code a.ATest}, passed on it, its flake written. */
    private static List<JournalRecord> flaked(int batch) {
        return journal(stacked(batch, 1), probe(101, Scope.WHOLE), red(A), probe(101, Scope.TESTS, A), passed(),
                flake(101, A));
    }

    static Stream<Arguments> switched() {
        return Stream.of(
                // formed with the confirm off, read with it on: the bisect it began goes on
                Arguments.of(journal(THREE, probe(103, Scope.WHOLE), red(A), probe(101, Scope.TESTS, A), passed()), CONFIRM,
                        "probe 102 TESTS a.ATest"),
                Arguments.of(journal(THREE, probe(103, Scope.WHOLE), red(A), probe(101, Scope.TESTS, A), red(A)), CONFIRM,
                        "charge 1"),
                // formed with it on, read with it off: the confirm it asked is read as one
                Arguments.of(journal(THREE, probe(103, Scope.WHOLE), red(A), probe(103, Scope.TESTS, A), red(A)), OFF,
                        "probe 101 TESTS a.ATest"),
                Arguments.of(journal(THREE, probe(103, Scope.WHOLE), red(A), probe(103, Scope.TESTS, A), passed()), OFF,
                        "flake 103"),
                Arguments.of(journal(ONE, probe(101, Scope.WHOLE), red(A), probe(101, Scope.TESTS, A), passed()), OFF,
                        "flake 101"),
                Arguments.of(journal(ONE, probe(101, Scope.WHOLE), red(A), probe(101, Scope.TESTS, A), red(A)), OFF,
                        "charge 1"),
                // with nothing asked yet past the red, the step is the setting's now
                Arguments.of(journal(THREE, probe(103, Scope.WHOLE), red(A)), OFF, "probe 101 TESTS a.ATest"),
                Arguments.of(journal(ONE, probe(101, Scope.WHOLE), red(A)), CONFIRM, "probe 101 TESTS a.ATest"));
    }

    /** Turning the confirm on or off never makes a batch formed under the other unreadable. */
    @ParameterizedTest
    @MethodSource("switched")
    void aBatchReadsUnderTheOtherSetting(List<JournalRecord> journal, Policy policy, String expected) {
        BatchLog batch = Batches.of(journal).getLast();
        String line = switch (Culprit.next(batch, landed(), sha(1), policy)) {
            case Culprit.Next.Probe p -> "probe " + Integer.parseInt(p.candidate().value(), 16) + " " + p.scope() + " "
                    + String.join(",", p.tests());
            case Culprit.Next.Charge c -> "charge " + Fixtures.number(c.culprit().id());
            case Culprit.Next.Flake f -> "flake " + Integer.parseInt(f.candidate().value(), 16);
            case Culprit.Next.Over o -> "over " + o.ending();
            case Culprit.Next.Land l -> "land";
        };
        assertEquals(expected, line);
        // and who goes alone is read of the same batch, under either
        Forming.alone(Batches.of(journal), landed(), policy, Map.of());
    }

    /** A probe neither setting would have asked is still refused. */
    @Test
    void aProbeNeitherSettingAsksIsRefused() {
        BatchLog batch = Batches.of(journal(THREE, probe(103, Scope.WHOLE), red(A), probe(102, Scope.TESTS, A))).getLast();
        assertThrows(IllegalStateException.class, () -> Culprit.next(batch, landed(), sha(1), CONFIRM));
        assertThrows(IllegalStateException.class, () -> Culprit.next(batch, landed(), sha(1), OFF));
    }

    private static Step on(List<JournalRecord> journal, Set<EntryId> queued, Policy policy, int main) {
        return Integrator.next(new Snapshot(journal, landed(), queued, Set.of(), T0.plus(Duration.ofHours(1)), Map.of(),
                Optional.of(sha(main))), policy);
    }

    static Stream<Arguments> batchesOfOne() {
        List<JournalRecord> redWhole = journal(ONE, probe(101, Scope.WHOLE), red(A));
        return Stream.of(
                // red whole, the confirm due: taken up where it was, at any largest batch
                Arguments.of(redWhole, CONFIRM, 1, "Resume"),
                Arguments.of(redWhole, new Policy(1, true), 1, "Resume"),
                // the confirm answered, its flake or charge not yet written: taken up to write it
                Arguments.of(journal(redWhole, probe(101, Scope.TESTS, A), passed()), CONFIRM, 1, "Resume"),
                Arguments.of(journal(redWhole, probe(101, Scope.TESTS, A), red(A)), CONFIRM, 1, "Resume"),
                // an integrator's fault on the confirm: the same confirm after the back-off
                Arguments.of(journal(redWhole, probe(101, Scope.TESTS, A), fault(FaultKind.VERIFY_NO_RESULT, 1, 1, 0)),
                        CONFIRM, 1, "Resume"),
                // a run that died mid-confirm: no verdict, formed again as an attempt with no outcome always was
                Arguments.of(journal(redWhole, probe(101, Scope.TESTS, A)), CONFIRM, 1, "Form [1]"),
                // main moved under it: formed again on the new main
                Arguments.of(redWhole, CONFIRM, 9, "Form [1]"),
                // the confirm off: red whole is a charge, which a crash before it leaves to a new attempt, as today
                Arguments.of(redWhole, OFF, 1, "Form [1]"),
                Arguments.of(journal(ONE, probe(101, Scope.WHOLE)), CONFIRM, 1, "Form [1]"),
                // a flake: over, and entry 1 joins the next batch with whoever queued meanwhile
                Arguments.of(flaked(1), CONFIRM, 1, "Form [1, 2]"),
                // two flake batches running: alone, where red is final
                Arguments.of(journal(flaked(1), flaked(2)), CONFIRM, 1, "Form [1] alone: in two flake batches running"));
    }

    @ParameterizedTest
    @MethodSource("batchesOfOne")
    void aBatchOfOnesNextStep(List<JournalRecord> journal, Policy policy, int main, String expected) {
        Step step = on(journal, Set.of(id(1), id(2)), policy, main);
        String line = switch (step) {
            case Step.Resume r -> r.batch().equals(batchId(Batches.of(journal).size())) ? "Resume" : "Resume " + r.batch();
            case Step.Form f -> "Form " + f.members().stream().map(Fixtures::number).toList()
                    + f.alone().map(a -> " alone: " + a).orElse("");
            default -> step.toString();
        };
        assertEquals(expected, line);
    }

    static Stream<Arguments> tries() {
        return Stream.of(
                // a flake is no try: the entry is charged only for what is its own
                Arguments.of(flaked(1), 0),
                Arguments.of(journal(flaked(1), stacked(2, 1)), 1),
                Arguments.of(journal(flaked(1), flaked(2), flaked(3)), 0),
                // a confirm the integrator's fault ended took the try back once; its flake takes nothing more
                Arguments.of(journal(ONE, probe(101, Scope.WHOLE), red(A), probe(101, Scope.TESTS, A),
                        fault(FaultKind.VERIFY_NO_RESULT, 1, 1, 0), probe(101, Scope.TESTS, A), passed(), flake(101, A)), 0),
                // a flake in a batch of more than one: no try there to take back
                Arguments.of(journal(stacked(1, 1, 2), probe(102, Scope.WHOLE), red(A), probe(102, Scope.TESTS, A), passed(),
                        flake(102, A), stacked(2, 1)), 1));
    }

    @ParameterizedTest
    @MethodSource("tries")
    void theTriesAtEntryOne(List<JournalRecord> journal, int expected) {
        assertEquals(expected, Entries.tries(id(1), journal));
    }

    private static VerifyProgress running(List<EntryId> members, int candidate, Instant started) {
        return new VerifyProgress(Optional.of(batchId(1)), members, sha(candidate), started, started, started, 10,
                Duration.ofMinutes(10), Duration.ofMinutes(90), new MavenProgress(Optional.of("bot"), 5, 7, 61, 0),
                Optional.empty());
    }

    /** A member's waiter says its confirm, and how many classes it reruns; a bisect's probe is not one. */
    @Test
    void aWaiterSaysItsConfirm() {
        Instant started = T0.plus(Duration.ofMinutes(40));
        String one = Waiting.line(id(1), new EntryState.Verifying(1),
                journal(ONE, probe(101, Scope.WHOLE), red(A), probe(101, Scope.TESTS, A)),
                Optional.of(running(List.of(id(1)), 101, started)), Optional.empty(), List.of(), 8, started.plusSeconds(5))
                .text();
        assertTrue(one.contains("verifying, attempt 1, confirming a red on 1 class, "), one);
        Waiting.Said three = Waiting.line(id(2), new EntryState.Verifying(1),
                journal(THREE, probe(103, Scope.WHOLE), red(A, "b.BTest"), probe(103, Scope.TESTS, A, "b.BTest")),
                Optional.of(running(List.of(id(1), id(2), id(3)), 103, started)), Optional.empty(), List.of(), 8,
                started.plusSeconds(5));
        assertTrue(three.text().contains("2 of 3, confirming a red on 2 classes, "), three.text());
        assertTrue(three.key().contains("confirming"), three.key());
        String bisect = Waiting.line(id(2), new EntryState.Verifying(1),
                journal(THREE, probe(103, Scope.WHOLE), red(A), probe(103, Scope.TESTS, A), red(A),
                        probe(101, Scope.TESTS, A)),
                Optional.of(running(List.of(id(1), id(2), id(3)), 101, started)), Optional.empty(), List.of(), 8,
                started.plusSeconds(5)).text();
        assertFalse(bisect.contains("confirming"), bisect);
    }

    /** A flake leaves the waiter waiting: no fault, no strike, its entry to be attempted again. */
    @Test
    void aFlakeLeavesTheWaiterWaiting() {
        List<JournalRecord> journal = flaked(1);
        String text = Waiting.line(id(1), Entries.state(id(1), journal, landed()), journal, Optional.empty(),
                Optional.empty(), List.of(), 8, T0.plus(Duration.ofMinutes(50))).text();
        assertTrue(text.contains("attempt 1 since") && text.contains("no verify running yet"), text);
        assertFalse(text.contains("[Fault]") || text.contains(" of 2"), text);
    }

    /** The confirm is on unless {@code batch.confirm} says false; anything else is refused. */
    @Test
    void theConfirmIsOnUnlessTheConfigTurnsItOff() {
        Properties p = new Properties();
        p.setProperty("repo", "C:/r");
        assertEquals(new Policy(8, true), Config.of(p, Path.of("C:/home")).policy());
        p.setProperty("batch.confirm", "false");
        assertEquals(new Policy(8, false), Config.of(p, Path.of("C:/home")).policy());
        p.setProperty("batch.confirm", "true");
        p.setProperty("batch.max", "1");
        assertEquals(new Policy(1, true), Config.of(p, Path.of("C:/home")).policy());
        for (String refused : List.of("no", "off", "")) {
            p.setProperty("batch.confirm", refused);
            assertThrows(IllegalArgumentException.class, () -> Config.of(p, Path.of("C:/home")), refused);
        }
    }
}
