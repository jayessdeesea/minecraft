package io.github.jayessdeesea.minecraft.landing.shell;

import io.github.jayessdeesea.minecraft.landing.FailReason;
import io.github.jayessdeesea.minecraft.landing.JournalRecord;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The flake confirm through the wired shell (backlog/landing-batches.md, commit 7, decision 3): a whole red naming
 * failing classes is rerun on them, the same tip; a pass is a flake - its {@code Flake} written, no one charged, the
 * members formed again with whoever queued meanwhile - and a red stands, bisected above one member and charged at one.
 * A red naming no class has nothing to rerun. A member in two flake batches running goes alone, where red is final. The
 * confirm has its own Probe and Probed, and a crash at either is taken up from the journal; a batch formed under one
 * setting of the confirm is taken up under the other.
 */
@Tag("slow")
class ConfirmShellTest {

    @TempDir
    Path dir;

    /**
     * The scoped verify, but a whole run of a tree holding {@code flaky-once} fails {@code a.ATest} the first time only,
     * and one holding {@code flaky-whole} every time, while a tests run passes: a test that fails with the whole suite
     * around it and alone does not.
     */
    static final String FLAKY = """
            log="$VERIFY_LOG"; : > "$log"
            red() { echo "[ERROR] Tests run: 1, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 0.1 s <<< FAILURE! -- in a.ATest" >> "$log"; echo '[INFO] BUILD FAILURE' >> "$log"; exit 1; }
            if [ "${VERIFY_SCOPE:-whole}" = whole ]; then
              if [ -e flaky-once ] && [ ! -e "$log.flaked" ]; then : > "$log.flaked"; red; fi
              if [ -e flaky-whole ]; then red; fi
            fi
            """ + ScratchRepo.SCOPED;

    private static ScratchRepo world(Path dir, long seed, int max) {
        ScratchRepo s = new ScratchRepo(dir, seed);
        s.batchMax = max;
        s.verify = FLAKY;
        return s;
    }

    private static Path tree(ScratchRepo s, String name) {
        Path tree = s.root.resolve(name);
        s.git(s.a).ok("worktree", "add", "-q", "-b", "feat-" + name, tree.toString(), "origin/main");
        return tree;
    }

    private static String queue(ScratchRepo s, Path tree, String path, String message) {
        s.write(tree.resolve(path), path + "\n");
        s.git(tree).ok("add", "-A");
        s.clock.advance(Duration.ofSeconds(1));
        assertEquals(5, s.queue(tree, message), s.printed());
        return s.lastQueued();
    }

    private static <T extends JournalRecord> List<T> all(ScratchRepo s, Class<T> type) {
        return s.journal().stream().filter(type::isInstance).map(type::cast).toList();
    }

    private static List<String> probes(ScratchRepo s) {
        return all(s, JournalRecord.Probe.class).stream().map(p -> p.scope() + (p.tests().isEmpty() ? "" : " " + p.tests()))
                .toList();
    }

    private static int state(ScratchRepo s, String id) {
        return s.run(s.a, Poke.NONE, "state", id);
    }

    /** Steps that throw at the {@code nth} time step {@code at} is reached. */
    private static Steps crashAt(int at, int nth) {
        AtomicInteger seen = new AtomicInteger();
        return new Steps() {
            @Override
            public void reached(int step) {
                if (step == at && seen.incrementAndGet() == nth) {
                    throw new CrashTest.Crashed(step);
                }
            }
        };
    }

    /**
     * A flake on a batch of one charges no one. The queue charged commit 6's first submission (2026-11-29) for
     * {@code ShellPartsTest.aVerifyWritingForeverIsCapped}, which failed in the whole suite and was not the change's:
     * the confirm reruns the class on the same tip, it passes, and the entry is formed again and lands.
     */
    @Test
    void aFlakeOnABatchOfOneChargesNoOne() {
        ScratchRepo s = world(dir, 701, 1);
        s.write(s.a.resolve("flaky-once"), "\n");
        s.git(s.a).ok("add", "-A");
        assertEquals(0, s.land(s.a, "A meets a flake", s.inline()), s.printed());
        assertEquals(List.of("WHOLE", "TESTS [a.ATest]", "WHOLE"), probes(s), s.printed());
        List<JournalRecord.Flake> flakes = all(s, JournalRecord.Flake.class);
        assertEquals(1, flakes.size(), s.printed());
        assertEquals(all(s, JournalRecord.Attempt.class).getFirst().candidate(), flakes.getFirst().candidate());
        assertEquals(List.of("a.ATest"), flakes.getFirst().tests());
        assertEquals(List.of(), all(s, JournalRecord.Failed.class));
        assertEquals(List.of("A meets a flake", "init"), s.subjects());
        assertEquals(0, s.audit(), s.printed());
    }

    /** A red tip confirmed red is bisected on its failing class: the culprit charged, the rest landing next. */
    @Test
    void aConfirmedRedIsBisected() {
        ScratchRepo s = world(dir, 702, 8);
        Path c = tree(s, "c");
        String a = queue(s, s.a, "z1", "A adds z1");
        String b = queue(s, s.b, "fail-a.ATest", "B breaks a.ATest");
        String cc = queue(s, c, "z3", "C adds z3");
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(List.of("WHOLE", "TESTS [a.ATest]", "TESTS [a.ATest]", "TESTS [a.ATest]", "WHOLE"), probes(s),
                s.printed());
        assertEquals(List.of(), all(s, JournalRecord.Flake.class));
        assertEquals(b, all(s, JournalRecord.Failed.class).getFirst().id().value());
        assertEquals(List.of(0, 1, 0), List.of(state(s, a), state(s, b), state(s, cc)));
        assertEquals(0, s.audit(), s.printed());
    }

    /** A flake in a batch of three: no one charged, and the next batch holds the three and the one queued meanwhile. */
    @Test
    void aFlakeBatchReformsWithWhatQueuedMeanwhile() {
        ScratchRepo s = world(dir, 703, 8);
        Path c = tree(s, "c");
        Path d = tree(s, "d");
        String a = queue(s, s.a, "z1", "A adds z1");
        String b = queue(s, s.b, "flaky-once", "B meets a flake");
        String cc = queue(s, c, "z3", "C adds z3");
        String[] dd = new String[1];
        AtomicInteger probes = new AtomicInteger();
        s.steps = new Steps() {
            @Override
            public void reached(int step) {
                if (step == 12 && probes.incrementAndGet() == 2) {
                    dd[0] = queue(s, d, "z4", "D adds z4");
                }
            }
        };
        assertEquals(0, s.integrate(), s.printed());
        List<JournalRecord.Batch> batches = all(s, JournalRecord.Batch.class);
        assertEquals(2, batches.size(), s.printed());
        assertEquals(List.of(a, b, cc, dd[0]), batches.get(1).members().stream().map(m -> m.id().value()).toList());
        assertEquals(List.of("WHOLE", "TESTS [a.ATest]", "WHOLE"), probes(s), s.printed());
        assertEquals(1, all(s, JournalRecord.Flake.class).size());
        assertEquals(List.of(), all(s, JournalRecord.Failed.class));
        assertEquals(List.of(0, 0, 0, 0), List.of(state(s, a), state(s, b), state(s, cc), state(s, dd[0])));
        assertEquals(0, s.audit(), s.printed());
    }

    /** Two flake batches running: the third goes alone, where its red is charged at once with no confirm. */
    @Test
    void twoFlakesRunningGoAloneWhereRedIsFinal() {
        ScratchRepo s = world(dir, 704, 8);
        s.write(s.a.resolve("flaky-whole"), "\n");
        s.git(s.a).ok("add", "-A");
        assertEquals(1, s.land(s.a, "A flakes every time", s.inline()), s.printed());
        assertEquals(List.of("WHOLE", "TESTS [a.ATest]", "WHOLE", "TESTS [a.ATest]", "WHOLE"), probes(s), s.printed());
        assertEquals(2, all(s, JournalRecord.Flake.class).size());
        assertEquals("in two flake batches running", all(s, JournalRecord.Batch.class).getLast().alone());
        assertEquals(FailReason.BUILD_FAILED, all(s, JournalRecord.Failed.class).getFirst().reason());
        assertEquals(List.of("init"), s.subjects());
        assertEquals(0, s.audit(), s.printed());
    }

    /** A red naming no failing class failed to build: nothing to rerun, so a batch of one is charged at once. */
    @Test
    void aRedThatDidNotBuildGetsNoConfirm() {
        ScratchRepo s = world(dir, 705, 1);
        s.write(s.a.resolve("nobuild"), "\n");
        s.git(s.a).ok("add", "-A");
        assertEquals(1, s.land(s.a, "A breaks the build", s.inline()), s.printed());
        assertEquals(List.of("WHOLE"), probes(s), s.printed());
        assertEquals(1, all(s, JournalRecord.Failed.class).size());
        assertEquals(0, s.audit(), s.printed());
    }

    /**
     * A red batch of one killed at the {@code nth} time step {@code at} is reached, from its whole red on: taken up
     * where it was once a probe is answered - the confirm asked of the red, the charge of the confirm's red - and
     * formed again, as an attempt with no outcome always was, when the run died mid-confirm.
     */
    @ParameterizedTest
    @ValueSource(strings = {"13:1", "12:2", "6:2", "13:2"})
    void aRedBatchOfOneKilledThroughItsConfirmIsCharged(String point) {
        int at = Integer.parseInt(point.split(":")[0]);
        int nth = Integer.parseInt(point.split(":")[1]);
        ScratchRepo s = world(dir, 900 + at * 10 + nth, 1);
        String a = queue(s, s.a, "fail-a.ATest", "A breaks a.ATest");
        s.steps = crashAt(at, nth);
        assertThrows(CrashTest.Crashed.class, s::integrate);
        s.steps = new Steps() {
        };
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(1, state(s, a), s.printed());
        boolean midConfirm = at == 12 || at == 6;
        assertEquals(midConfirm ? List.of("WHOLE", "TESTS [a.ATest]", "WHOLE", "TESTS [a.ATest]")
                : List.of("WHOLE", "TESTS [a.ATest]"), probes(s), s.printed());
        assertEquals(1, all(s, JournalRecord.Failed.class).size(), s.printed());
        assertEquals(List.of(), s.requestRefs());
        assertEquals(0, s.audit(), s.printed());
    }

    /** Killed once its confirm passed, before the flake is written: the next run writes it, and the entry lands. */
    @Test
    void aFlakeKilledBeforeItsRecordIsWrittenNext() {
        ScratchRepo s = world(dir, 706, 1);
        String a = queue(s, s.a, "flaky-once", "A meets a flake");
        s.steps = crashAt(13, 2);
        assertThrows(CrashTest.Crashed.class, s::integrate);
        s.steps = new Steps() {
        };
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(List.of("WHOLE", "TESTS [a.ATest]", "WHOLE"), probes(s), s.printed());
        assertEquals(1, all(s, JournalRecord.Flake.class).size());
        assertEquals(0, state(s, a), s.printed());
        assertEquals(0, s.audit(), s.printed());
    }

    /**
     * A red batch of two left open after its second probe's answer, then taken up with the confirm switched: off to on,
     * its bisect goes on; on to off, its confirm's red is bisected. The culprit is charged either way.
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aBatchOpenWhenTheConfirmIsSwitchedIsTakenUp(boolean formedWith) {
        ScratchRepo s = world(dir, formedWith ? 707 : 708, 8);
        s.confirm = formedWith;
        String a = queue(s, s.a, "z1", "A adds z1");
        String b = queue(s, s.b, "fail-a.ATest", "B breaks a.ATest");
        s.steps = crashAt(13, 2);
        assertThrows(CrashTest.Crashed.class, s::integrate);
        s.steps = new Steps() {
        };
        s.confirm = !formedWith;
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(List.of(0, 1), List.of(state(s, a), state(s, b)), s.printed());
        assertEquals(formedWith ? List.of("WHOLE", "TESTS [a.ATest]", "TESTS [a.ATest]", "WHOLE")
                : List.of("WHOLE", "TESTS [a.ATest]", "WHOLE"), probes(s), s.printed());
        assertTrue(all(s, JournalRecord.Flake.class).isEmpty());
        assertEquals(0, s.audit(), s.printed());
    }
}
