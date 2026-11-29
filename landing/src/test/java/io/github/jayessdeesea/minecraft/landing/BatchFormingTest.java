package io.github.jayessdeesea.minecraft.landing;

import io.github.jayessdeesea.minecraft.landing.shell.Config;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import static io.github.jayessdeesea.minecraft.landing.Fixtures.T0;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.flake;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.id;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.journal;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.landed;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.number;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.passed;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.probe;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.red;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.sha;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.stacked;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The wiring's half of forming a batch (backlog/landing-batches.md, commit 5): who must go alone - a probe with no
 * verdict in a batch of more than one, two flake batches running, a change to the gate - derived from the journal and
 * the paths each request changes; the step the integrator takes from them; the policy from the config; and the waiter's
 * estimate, which counts batches ahead.
 */
class BatchFormingTest {

    private static final Policy CONFIRMING = new Policy(8, true);

    /** Entry 1's batch 1 red whole, passed on its failing class, and its flake written. */
    private static List<JournalRecord> flaked(int batch) {
        return journal(stacked(batch, 1), probe(101, Scope.WHOLE), red("a.ATest"), probe(101, Scope.TESTS, "a.ATest"),
                passed(), flake(101, "a.ATest"));
    }

    static Stream<Arguments> alone() {
        return Stream.of(
                // journal, the paths entry 1 changes -> who goes alone, and why
                Arguments.of(journal(), Set.of("x"), "{}"),
                Arguments.of(journal(), Set.of("landing/pom.xml", "x"), "{1=changes the gate: landing/pom.xml}"),
                Arguments.of(journal(), Set.of("tools/ops/verify.sh"), "{1=changes the gate: tools/ops/verify.sh}"),
                Arguments.of(journal(), Set.of("app/src/test/resources/junit-platform.properties"),
                        "{1=changes the gate: app/src/test/resources/junit-platform.properties}"),
                Arguments.of(journal(), Set.of("docs/pom.xml.md", "tools/ops/verify.sh.bak"), "{}"),
                // a batch of two whose probe came to no verdict: both go alone next
                Arguments.of(journal(stacked(1, 1, 2), probe(102, Scope.WHOLE)), Set.of("x"),
                        "{1=in a probe with no verdict, 2=in a probe with no verdict}"),
                // once alone, it is no longer: its last batch is its own
                Arguments.of(journal(stacked(1, 1, 2), probe(102, Scope.WHOLE), Fixtures.alone(2, 1, "in a probe with no verdict")),
                        Set.of("x"), "{2=in a probe with no verdict}"),
                // one flake batch is not two; two running are
                Arguments.of(flaked(1), Set.of("x"), "{}"),
                Arguments.of(journal(flaked(1), flaked(2)), Set.of("x"), "{1=in two flake batches running}"),
                Arguments.of(journal(flaked(1), stacked(2, 1), flaked(3)), Set.of("x"), "{}"),
                // a batch of one with no verdict is no reason to go alone: it is its entry alone already
                Arguments.of(journal(stacked(1, 1), probe(101, Scope.WHOLE)), Set.of("x"), "{}"));
    }

    @ParameterizedTest
    @MethodSource("alone")
    void whoGoesAlone(List<JournalRecord> journal, Set<String> paths, String expected) {
        Map<EntryId, String> alone = Forming.alone(Batches.of(journal), landed(), CONFIRMING, Map.of(id(1), paths));
        Map<Integer, String> byNumber = new TreeMap<>();
        alone.forEach((id, why) -> byNumber.put(number(id), why));
        assertEquals(expected, byNumber.toString());
    }

    static Stream<Arguments> steps() {
        return Stream.of(
                // queued with the paths each changes -> the step, at a largest batch of 1
                Arguments.of(Map.of(1, Set.of("x"), 2, Set.of("y")), "Form [1]"),
                Arguments.of(Map.of(1, Set.of("pom.xml"), 2, Set.of("y")), "Form [1] alone: changes the gate: pom.xml"),
                Arguments.of(Map.of(1, Set.of("docs/a.md"), 2, Set.of("y")), "Form [1]"),
                Arguments.of(Map.of(1, Set.of("x"), 2, Set.of("pom.xml")), "Form [1]"));
    }

    @ParameterizedTest
    @MethodSource("steps")
    void theStepFormsABatchOfOne(Map<Integer, Set<String>> queued, String expected) {
        Map<EntryId, Set<String>> changed = new java.util.HashMap<>();
        queued.forEach((n, paths) -> changed.put(id(n), paths));
        Step step = Integrator.next(new Snapshot(List.of(), landed(), changed.keySet(), Set.of(), T0, changed),
                new Policy(1, false));
        Step.Form form = (Step.Form) step;
        assertEquals(expected, "Form " + form.members().stream().map(Fixtures::number).toList()
                + form.alone().map(a -> " alone: " + a).orElse(""));
    }

    /** An entry attempted with no outcome is formed again first, alone if it must be. */
    @Test
    void anEntryAttemptedWithNoOutcomeIsFormedFirst() {
        Map<EntryId, Set<String>> changed = Map.of(id(1), Set.of("x"), id(2), Set.of("pom.xml"));
        Step step = Integrator.next(new Snapshot(journal(stacked(1, 2)), landed(), changed.keySet(), Set.of(), T0, changed),
                new Policy(1, false));
        assertEquals(new Step.Form(List.of(id(2)), Optional.of("changes the gate: pom.xml")), step);
    }

    /** The largest batch is 8 unless the config says 1 to 8; the confirm stays off (decision 1; commit 7's is the flake). */
    @Test
    void thePolicyIsABatchOfUpToEightWithTheConfirmOff() {
        Properties p = new Properties();
        p.setProperty("repo", "C:/r");
        assertEquals(new Policy(8, false), Config.of(p, Path.of("C:/home")).policy());
        for (int max = 1; max <= 8; max++) {
            p.setProperty("batch.max", Integer.toString(max));
            assertEquals(new Policy(max, false), Config.of(p, Path.of("C:/home")).policy());
        }
        for (String refused : List.of("0", "9", "-1")) {
            p.setProperty("batch.max", refused);
            assertThrows(IllegalArgumentException.class, () -> Config.of(p, Path.of("C:/home")), refused);
        }
    }

    /**
     * Queued behind four - 2 to 5 - with 2 and 3 verifying in one batch: at a largest batch of 2, the running one's time
     * left and one verify, 4 and 5's batch, then this one's own; at 1, one for each entry ahead not running, as before.
     */
    @Test
    void theEstimateCountsBatchesAhead() {
        Optional<VerifyEstimate> onPace = Optional.of(new VerifyEstimate(68, Duration.ofMinutes(11), Optional.empty(),
                Duration.ofMinutes(34), 4, 221));
        VerifyProgress running = new VerifyProgress(Optional.of(Fixtures.batchId(1)), List.of(id(2), id(3)), sha(103),
                T0.plus(Duration.ofMinutes(8)), T0.plus(Duration.ofMinutes(30)), T0.plus(Duration.ofMinutes(30)), 4096,
                Duration.ofMinutes(10), Duration.ofMinutes(90), new MavenProgress(Optional.of("bot"), 5, 7, 61, 0), onPace);
        List<EntryId> ahead = List.of(id(2), id(3), id(4), id(5));
        java.time.Instant now = T0.plus(Duration.ofMinutes(31));
        String two = Waiting.line(id(9), new EntryState.Queued(), journal(), Optional.of(running), Optional.empty(), ahead, 2,
                now).text();
        String one = Waiting.line(id(9), new EntryState.Queued(), journal(), Optional.of(running), Optional.empty(), ahead, 1,
                now).text();
        assertEquals(true, two.endsWith(id(2) + ", " + id(3) + " verifying 23m, 68%, about 11m left - bot [5/7]; this one about 79m"),
                two);
        assertEquals(true, one.endsWith("; this one about 113m"), one);
    }
}
