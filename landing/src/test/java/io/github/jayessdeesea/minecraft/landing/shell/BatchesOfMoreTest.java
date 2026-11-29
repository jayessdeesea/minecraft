package io.github.jayessdeesea.minecraft.landing.shell;

import io.github.jayessdeesea.minecraft.landing.BatchId;
import io.github.jayessdeesea.minecraft.landing.BounceReason;
import io.github.jayessdeesea.minecraft.landing.FailReason;
import io.github.jayessdeesea.minecraft.landing.FaultKind;
import io.github.jayessdeesea.minecraft.landing.JournalRecord;
import io.github.jayessdeesea.minecraft.landing.Scope;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Batches of more than one through the wired shell (backlog/landing-batches.md, commit 6), the confirm off: a green
 * stack lands on one verify; a red one is bisected on its failing classes, or on a build when it names none, and the
 * first red prefix's last member is charged while the rest join the next batch uncharged; a member that conflicts only
 * with one ahead is held; a leading run of exempt entries lands with no verify; no verdict sends the members alone, a
 * fault naming the batch; main moving under the push charges no one, three running halt; a withdrawal ends the search;
 * and a crash at any step of a batch resumes from the journal to the same answer.
 */
@Tag("slow")
class BatchesOfMoreTest {

    @TempDir
    Path dir;

    private static ScratchRepo world(Path dir, long seed) {
        ScratchRepo s = new ScratchRepo(dir, seed);
        s.batchMax = 8;
        // the bisect as these rows test it: a red goes straight to it (the confirm's rows are ConfirmShellTest's)
        s.confirm = false;
        s.verify = ScratchRepo.SCOPED;
        return s;
    }

    /** A worktree of its own on main, for a third writer: one landing in flight a worktree. */
    private static Path tree(ScratchRepo s, String name) {
        Path tree = s.root.resolve(name);
        s.git(s.a).ok("worktree", "add", "-q", "-b", "feat-" + name, tree.toString(), "origin/main");
        return tree;
    }

    /** {@code path} written with {@code text} in {@code tree} and queued, a second after the last: ids sort by it. */
    private static String queue(ScratchRepo s, Path tree, String path, String text, String message) {
        s.write(tree.resolve(path), text);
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

    /** The faults that say a batch came to no verdict. */
    private static long noVerdicts(ScratchRepo s) {
        return all(s, JournalRecord.Fault.class).stream().filter(f -> f.kind().name().equals("NO_VERDICT")).count();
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

    @Test
    void threeGreenEntriesLandOnOneVerify() {
        ScratchRepo s = world(dir, 601);
        Path c = tree(s, "c");
        String a = queue(s, s.a, "x", "1\nA\n3\n", "A edits x");
        String b = queue(s, s.b, "y", "yb\n", "B edits y");
        String cc = queue(s, c, "z", "z\n", "C adds z");
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(1, all(s, JournalRecord.Batch.class).size(), s.printed());
        assertEquals(3, all(s, JournalRecord.Batch.class).getFirst().members().size());
        assertEquals(List.of("WHOLE"), probes(s));
        assertEquals(List.of("C adds z", "B edits y", "A edits x", "init"), s.subjects());
        assertEquals(List.of(0, 0, 0), List.of(state(s, a), state(s, b), state(s, cc)));
        assertEquals(0, s.audit(), s.printed());
    }

    /** Red at the tip on {A}: bisected on {A} with no confirm, the culprit charged, the rest in the next batch whole. */
    @Test
    void aRedTipIsBisectedOnItsFailingClassAndOnlyTheCulpritCharged() {
        ScratchRepo s = world(dir, 602);
        Path c = tree(s, "c");
        String a = queue(s, s.a, "x", "1\nA\n3\n", "A edits x");
        String b = queue(s, s.b, "fail-a.ATest", "\n", "B breaks a.ATest");
        String cc = queue(s, c, "z", "z\n", "C adds z");
        assertEquals(0, s.integrate(), s.printed());
        List<JournalRecord.Batch> batches = all(s, JournalRecord.Batch.class);
        assertEquals(2, batches.size(), s.printed());
        assertEquals(List.of("WHOLE", "TESTS [a.ATest]", "TESTS [a.ATest]", "WHOLE"), probes(s));
        JournalRecord.Failed failed = all(s, JournalRecord.Failed.class).getFirst();
        assertEquals(b, failed.id().value());
        assertEquals(FailReason.BUILD_FAILED, failed.reason());
        assertTrue(failed.detail().contains("a.ATest"), failed.detail());
        assertEquals(List.of(a, cc), batches.get(1).members().stream().map(m -> m.id().value()).toList());
        assertEquals(List.of(0, 1, 0), List.of(state(s, a), state(s, b), state(s, cc)));
        assertEquals(List.of("C adds z", "A edits x", "init"), s.subjects());
        assertEquals(0, s.audit(), s.printed());
    }

    /** A red naming no failing class is bisected on a build, once the tip is shown not to build. */
    @Test
    void aRedNamingNoClassIsBisectedOnABuild() {
        ScratchRepo s = world(dir, 603);
        Path c = tree(s, "c");
        String a = queue(s, s.a, "x", "1\nA\n3\n", "A edits x");
        String b = queue(s, s.b, "nobuild", "\n", "B breaks the build");
        String cc = queue(s, c, "z", "z\n", "C adds z");
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(List.of("WHOLE", "BUILD", "BUILD", "BUILD", "WHOLE"), probes(s));
        assertEquals(List.of(0, 1, 0), List.of(state(s, a), state(s, b), state(s, cc)));
        assertEquals(0, s.audit(), s.printed());
    }

    /**
     * A tip red whole with no class that builds is no verdict: a fault names the batch and no entry, no one is charged,
     * and each member goes next alone - where red is final.
     */
    @Test
    void aBuildThatPassesOnARedTipIsNoVerdictAndTheMembersGoAlone() {
        ScratchRepo s = world(dir, 604);
        String a = queue(s, s.a, "x", "1\nA\n3\n", "A edits x");
        String b = queue(s, s.b, "wholered", "\n", "B reds the whole run");
        assertEquals(0, s.integrate(), s.printed());
        List<JournalRecord.Batch> batches = all(s, JournalRecord.Batch.class);
        assertEquals(3, batches.size(), s.printed());
        BatchId first = batches.getFirst().batch();
        JournalRecord.Fault fault = all(s, JournalRecord.Fault.class).getFirst();
        assertEquals(first, fault.batch(), s.printed());
        assertEquals(Optional.empty(), fault.entry());
        assertEquals("in a probe with no verdict", batches.get(1).alone());
        assertEquals("in a probe with no verdict", batches.get(2).alone());
        assertEquals(List.of(0, 1), List.of(state(s, a), state(s, b)));
        // the member's own state names the batch's fault
        assertTrue(s.printed().contains(fault.kind() + " " + fault.detail()), s.printed());
        assertEquals(0, s.audit(), s.printed());
    }

    /** A leading run of exempt entries is a batch of its own, landed with no verify; the verified one is next. */
    @Test
    void aLeadingExemptRunLandsAsItsOwnBatchWithNoVerify() {
        ScratchRepo s = world(dir, 605);
        Path c = tree(s, "c");
        String a = queue(s, s.a, "docs/a.md", "a\n", "A writes docs");
        String b = queue(s, s.b, "docs/b.md", "b\n", "B writes docs");
        String cc = queue(s, c, "x", "1\nC\n3\n", "C edits x");
        assertEquals(0, s.integrate(), s.printed());
        List<JournalRecord.Batch> batches = all(s, JournalRecord.Batch.class);
        assertEquals(List.of(List.of(a, b), List.of(cc)), batches.stream().map(h -> h.members().stream()
                .map(m -> m.id().value()).toList()).toList(), s.printed());
        assertEquals(List.of("WHOLE"), probes(s));
        assertEquals(List.of(0, 0, 0), List.of(state(s, a), state(s, b), state(s, cc)));
        assertEquals(0, s.audit(), s.printed());
    }

    /** An entry that changes the gate goes alone, and ends the walk: none behind it overtakes it. */
    @Test
    void anEntryChangingTheGateGoesAlone() {
        ScratchRepo s = world(dir, 606);
        Path c = tree(s, "c");
        String a = queue(s, s.a, "x", "1\nA\n3\n", "A edits x");
        String b = queue(s, s.b, "pom.xml", "changed\n", "B changes a pom");
        String cc = queue(s, c, "z", "z\n", "C adds z");
        assertEquals(0, s.integrate(), s.printed());
        List<JournalRecord.Batch> batches = all(s, JournalRecord.Batch.class);
        assertEquals(List.of(List.of(a), List.of(b), List.of(cc)), batches.stream().map(h -> h.members().stream()
                .map(m -> m.id().value()).toList()).toList(), s.printed());
        assertEquals("changes the gate: pom.xml", batches.get(1).alone());
        assertEquals(0, s.audit(), s.printed());
    }

    /** Clean on main, in conflict with a member ahead: held, naming the file and that member, then its own turn. */
    @Test
    void aMemberConflictingOnlyWithOneAheadIsHeld() {
        ScratchRepo s = world(dir, 607);
        Path c = tree(s, "c");
        String a = queue(s, s.a, "x", "1\nA\n3\n", "A edits x");
        String b = queue(s, s.b, "x", "1\nB\n3\n", "B edits x");
        String cc = queue(s, c, "z", "z\n", "C adds z");
        assertEquals(0, s.integrate(), s.printed());
        JournalRecord.Held held = all(s, JournalRecord.Held.class).getFirst();
        assertEquals(b, held.id().value());
        assertEquals(List.of("x"), held.named());
        assertEquals(List.of(a), held.ahead().stream().map(e -> e.value()).toList());
        assertEquals(List.of(a, cc), all(s, JournalRecord.Batch.class).getFirst().members().stream()
                .map(m -> m.id().value()).toList());
        // its turn on the main the batch made: its own conflict now, bounced as alone
        assertEquals(List.of(0, 3, 0), List.of(state(s, a), state(s, b), state(s, cc)));
        assertEquals(0, s.audit(), s.printed());
    }

    /**
     * A rename with an edit ahead, and an edit of the old name's same line: held - the move's paths are both its names,
     * so the member ahead is found - not an integrator's MERGE_TREE fault.
     */
    @Test
    void aRenameModifyConflictAgainstTheStackIsHeld() {
        ScratchRepo s = world(dir, 608);
        s.git(s.a).ok("mv", "x", "w");
        String a = queue(s, s.a, "w", "1\nA\n3\n", "A moves x to w and edits it");
        String b = queue(s, s.b, "x", "1\nB\n3\n", "B edits x");
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(0, s.faults(FaultKind.MERGE_TREE), s.printed());
        JournalRecord.Held held = all(s, JournalRecord.Held.class).getFirst();
        assertEquals(b, held.id().value());
        assertEquals(List.of(a), held.ahead().stream().map(e -> e.value()).toList());
        assertEquals(List.of(0, 3), List.of(state(s, a), state(s, b)));
        assertEquals(0, s.audit(), s.printed());
    }

    /** Main moved under a batch's push: no member charged, the fault the batch's, re-formed on the new main. */
    @Test
    void mainMovedUnderABatchsPushChargesNoMember() {
        ScratchRepo s = world(dir, 609);
        String a = queue(s, s.a, "x", "1\nA\n3\n", "A edits x");
        String b = queue(s, s.b, "y", "yb\n", "B edits y");
        AtomicInteger pushes = new AtomicInteger();
        s.steps = new Steps() {
            @Override
            public void reached(int step) {
                if (step == 7 && pushes.incrementAndGet() == 1) {
                    s.outsidePush("q");
                }
            }
        };
        assertEquals(0, s.integrate(), s.printed());
        JournalRecord.Fault moved = all(s, JournalRecord.Fault.class).stream()
                .filter(f -> f.kind() == FaultKind.OUTSIDE_PUSH).findFirst().orElseThrow();
        assertEquals(Optional.empty(), moved.entry());
        assertEquals(all(s, JournalRecord.Batch.class).getFirst().batch(), moved.batch());
        assertEquals(2, all(s, JournalRecord.Batch.class).size(), s.printed());
        assertEquals(2, all(s, JournalRecord.Batch.class).get(1).members().size(), s.printed());
        assertEquals(List.of(0, 0), List.of(state(s, a), state(s, b)));
    }

    /** Three batches running with main moved under each push halt the queue, charging no member. */
    @Test
    void threeMainMovesRunningHaltTheQueue() {
        ScratchRepo s = world(dir, 610);
        String a = queue(s, s.a, "x", "1\nA\n3\n", "A edits x");
        String b = queue(s, s.b, "y", "yb\n", "B edits y");
        AtomicInteger pushes = new AtomicInteger();
        s.steps = new Steps() {
            @Override
            public void reached(int step) {
                if (step == 7) {
                    s.outsidePush("q" + pushes.incrementAndGet());
                }
            }
        };
        assertEquals(4, s.integrate(), s.printed());
        assertEquals(3, s.faults(FaultKind.OUTSIDE_PUSH), s.printed());
        assertEquals(1, all(s, JournalRecord.Halted.class).size(), s.printed());
        assertEquals(List.of(), all(s, JournalRecord.Failed.class));
        assertEquals(List.of(4, 4), List.of(state(s, a), state(s, b)));
    }

    /** A member withdrawn mid-search ends the batch: it is settled, the rest re-formed. */
    @Test
    void aWithdrawalMidSearchEndsTheBatch() {
        ScratchRepo s = world(dir, 611);
        Path c = tree(s, "c");
        String a = queue(s, s.a, "x", "1\nA\n3\n", "A edits x");
        String b = queue(s, s.b, "fail-a.ATest", "\n", "B breaks a.ATest");
        String cc = queue(s, c, "z", "z\n", "C adds z");
        AtomicInteger answers = new AtomicInteger();
        s.steps = new Steps() {
            @Override
            public void reached(int step) {
                if (step == 13 && answers.incrementAndGet() == 1) {
                    s.run(s.a, Poke.NONE, "withdraw", cc);
                }
            }
        };
        assertEquals(0, s.integrate(), s.printed());
        List<JournalRecord.Batch> batches = all(s, JournalRecord.Batch.class);
        assertEquals(3, batches.size(), s.printed());
        assertEquals(List.of(a, b), batches.get(1).members().stream().map(m -> m.id().value()).toList());
        // the first batch probed once, its whole tip: the search ended at the withdrawal
        assertEquals(List.of("WHOLE", "WHOLE", "TESTS [a.ATest]", "WHOLE"), probes(s));
        assertEquals(List.of(0, 1, 3), List.of(state(s, a), state(s, b), state(s, cc)));
        assertEquals(0, s.audit(), s.printed());
    }

    /** An exempt culprit is charged all the same, and a [Fault] says the exemption's list is wrong. */
    @Test
    void anExemptCulpritIsChargedWithAFault() {
        ScratchRepo s = world(dir, 612);
        String a = queue(s, s.a, "x", "1\nA\n3\n", "A edits x");
        String b = queue(s, s.b, "docs/fail-a.ATest", "\n", "B writes docs that break a.ATest");
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(List.of(0, 1), List.of(state(s, a), state(s, b)));
        assertTrue(s.printed().contains("the exemption's list is wrong"), s.printed());
    }

    /**
     * The watchdog ending a batch's probe is no verdict: the stall names the batch and no entry, no strike; each member
     * then goes alone, where the one that stalls has today's two strikes.
     */
    @Test
    void aStalledProbeOfABatchChargesNoOneAndTheMembersGoAlone() {
        ScratchRepo s = world(dir, 615);
        s.verify = "if [ -e hang ]; then echo '[INFO] Building app 0.1.0-SNAPSHOT [7/7]' > \"$VERIFY_LOG\"; "
                + "\"${SystemRoot:-$SYSTEMROOT}/System32/PING.EXE\" -n 60 127.0.0.1 > /dev/null; fi\n" + ScratchRepo.SCOPED;
        s.verifyLimits = new io.github.jayessdeesea.minecraft.landing.VerifyWatch.Limits(Duration.ofSeconds(2),
                Duration.ofSeconds(20), Duration.ofMillis(100));
        s.clock.tick();
        String a = queue(s, s.a, "x", "1\nA\n3\n", "A edits x");
        String b = queue(s, s.b, "hang", "\n", "B hangs the verify");
        assertEquals(0, s.integrate(), s.printed());
        List<JournalRecord.Fault> stalls = all(s, JournalRecord.Fault.class).stream()
                .filter(f -> f.kind() == FaultKind.VERIFY_STALLED).toList();
        assertEquals(3, stalls.size(), s.printed());
        assertEquals(Optional.empty(), stalls.getFirst().entry());
        assertEquals(all(s, JournalRecord.Batch.class).getFirst().batch(), stalls.getFirst().batch());
        assertEquals(0, noVerdicts(s), s.printed());
        assertEquals(List.of(0, 1), List.of(state(s, a), state(s, b)));
        assertEquals(FailReason.STALLED, all(s, JournalRecord.Failed.class).getFirst().reason());
    }

    /** At a largest batch of 1, two queued go as two batches of one, as commit 5 had them. */
    @Test
    void atALargestBatchOfOneEachEntryIsABatchOfOne() {
        ScratchRepo s = world(dir, 613);
        s.batchMax = 1;
        String a = queue(s, s.a, "x", "1\nA\n3\n", "A edits x");
        String b = queue(s, s.b, "y", "yb\n", "B edits y");
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(List.of(1, 1), all(s, JournalRecord.Batch.class).stream().map(h -> h.members().size()).toList());
        assertEquals(List.of(0, 0), List.of(state(s, a), state(s, b)));
        assertEquals(0, s.audit(), s.printed());
    }

    /**
     * A green batch of two killed after each step lands both: before its first probe it is formed again, from one on
     * it resumes - but killed mid-probe, which is no verdict, a fault naming the batch, and each goes alone.
     */
    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 11, 5, 12, 6, 13, 7, 8, 9, 10})
    void aGreenBatchKilledAfterEachStepLandsBoth(int at) {
        ScratchRepo s = world(dir, 700 + at);
        String a = queue(s, s.a, "x", "1\nA\n3\n", "A edits x");
        String b = queue(s, s.b, "y", "yb\n", "B edits y");
        s.steps = crashAt(at, 1);
        assertThrows(CrashTest.Crashed.class, s::integrate);
        s.steps = new Steps() {
        };
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(List.of(0, 0), List.of(state(s, a), state(s, b)));
        assertEquals(List.of("B edits y", "A edits x", "init"), s.subjects());
        assertEquals(List.of(), s.requestRefs());
        assertEquals(0, s.audit(), s.printed());
        boolean midProbe = at == 12 || at == 6;
        assertEquals(midProbe ? 1 : 0, noVerdicts(s), s.printed());
        // resumed, not formed again, once a probe was written and answered; left with none, each member goes alone
        List<JournalRecord.Batch> batches = all(s, JournalRecord.Batch.class);
        assertEquals(midProbe || at == 11 || at == 5 ? 3 : 1, batches.size(), s.printed());
        if (at == 11 || at == 5) {
            assertEquals("in a batch left with no probe", batches.get(1).alone(), s.printed());
        }
    }

    /** B's branch built on A's, both queued: B is not stale - A is not landed - and stacks on A; both land. */
    @Test
    void anEntryBuiltOnAnotherQueuedStacksOnIt() {
        ScratchRepo s = world(dir, 616);
        String a = queue(s, s.a, "x", "1\nA\n3\n", "A edits x");
        s.git(s.b).ok("reset", "-q", "--hard", s.git(s.a).resolve("HEAD").orElseThrow().value());
        String b = queue(s, s.b, "y", "yb\n", "B edits y, on A");
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(1, all(s, JournalRecord.Batch.class).size(), s.printed());
        assertEquals(List.of(0, 0), List.of(state(s, a), state(s, b)));
        assertEquals(List.of("B edits y, on A", "A edits x", "init"), s.subjects());
        assertEquals(0, s.audit(), s.printed());
    }

    /** B built on A, which B's own change does not need: A charged, B lands on main without it. */
    @Test
    void anEntryBuiltOnACulpritLandsWithoutIt() {
        ScratchRepo s = world(dir, 617);
        String a = queue(s, s.a, "fail-a.ATest", "\n", "A breaks a.ATest");
        s.git(s.b).ok("reset", "-q", "--hard", s.git(s.a).resolve("HEAD").orElseThrow().value());
        s.git(s.b).ok("rm", "-q", "fail-a.ATest");
        String b = queue(s, s.b, "y", "yb\n", "B edits y, on A, without its break");
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(List.of(1, 0), List.of(state(s, a), state(s, b)), s.printed());
        assertEquals(List.of("B edits y, on A, without its break", "init"), s.subjects());
        assertEquals(Optional.empty(), s.onMain("fail-a.ATest"));
        assertEquals(0, s.audit(), s.printed());
    }

    /** A culprit withdrawn while a prefix below it verifies is withdrawn, not charged; the rest land. */
    @Test
    void aCulpritWithdrawnMidSearchIsWithdrawnNotCharged() {
        ScratchRepo s = world(dir, 618);
        String a = queue(s, s.a, "x", "1\nA\n3\n", "A edits x");
        String b = queue(s, s.b, "fail-a.ATest", "\n", "B breaks a.ATest");
        AtomicInteger probes = new AtomicInteger();
        s.steps = new Steps() {
            @Override
            public void reached(int step) {
                if (step == 12 && probes.incrementAndGet() == 2) {
                    s.run(s.a, Poke.NONE, "withdraw", b);
                }
            }
        };
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(List.of(0, 3), List.of(state(s, a), state(s, b)), s.printed());
        assertEquals(List.of(), all(s, JournalRecord.Failed.class), s.printed());
        assertEquals(0, s.audit(), s.printed());
    }

    /** A member withdrawn while a green batch verifies is not pushed: the rest re-form and land. */
    @Test
    void aMemberWithdrawnBeforeTheLandingIsNotPushed() {
        ScratchRepo s = world(dir, 619);
        String a = queue(s, s.a, "x", "1\nA\n3\n", "A edits x");
        String b = queue(s, s.b, "y", "yb\n", "B edits y");
        AtomicInteger probes = new AtomicInteger();
        s.steps = new Steps() {
            @Override
            public void reached(int step) {
                if (step == 12 && probes.incrementAndGet() == 1) {
                    s.run(s.a, Poke.NONE, "withdraw", b);
                }
            }
        };
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(List.of(0, 3), List.of(state(s, a), state(s, b)), s.printed());
        assertEquals(List.of("A edits x", "init"), s.subjects());
        assertEquals(0, s.audit(), s.printed());
    }

    /**
     * A red batch of two - {@code b} the culprit - killed at the {@code nth} time step {@code at} is reached, through
     * the bisect: {@code a} lands, {@code b} is charged, whether resumed or, mid-probe, alone.
     */
    @ParameterizedTest
    @ValueSource(strings = {"11:1", "5:1", "12:1", "6:1", "13:1", "12:2", "6:2", "13:2"})
    void aRedBatchKilledThroughItsSearchChargesOnlyItsCulprit(String point) {
        int at = Integer.parseInt(point.split(":")[0]);
        int nth = Integer.parseInt(point.split(":")[1]);
        ScratchRepo s = world(dir, 800 + at * 10 + nth);
        String a = queue(s, s.a, "x", "1\nA\n3\n", "A edits x");
        String b = queue(s, s.b, "fail-a.ATest", "\n", "B breaks a.ATest");
        s.steps = crashAt(at, nth);
        assertThrows(CrashTest.Crashed.class, s::integrate);
        s.steps = new Steps() {
        };
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(List.of(0, 1), List.of(state(s, a), state(s, b)), s.printed());
        assertEquals(List.of("A edits x", "init"), s.subjects());
        assertEquals(List.of(), s.requestRefs());
        assertEquals(1, all(s, JournalRecord.Failed.class).size(), s.printed());
        assertEquals(0, s.audit(), s.printed());
        boolean midProbe = at == 12 || at == 6;
        assertEquals(midProbe ? 1 : 0, noVerdicts(s), s.printed());
        if (at == 13) {
            // resumed from its answer: the first batch's probes go on where they were, none asked twice
            assertEquals(List.of("WHOLE", "TESTS [a.ATest]", "WHOLE"), probes(s), s.printed());
        }
        assertFalse(s.journal().stream().anyMatch(r -> r instanceof JournalRecord.Bounced), s.printed());
    }

    /** A bounce in a batch of more than one is the member's own on main, as alone. */
    @Test
    void aMembersOwnConflictWithMainBouncesIt() {
        ScratchRepo s = world(dir, 614);
        s.write(s.a.resolve("x"), "1\nA\n3\n");
        assertEquals(0, s.land(s.a, "A edits x", s.inline()), s.printed());
        String b = queue(s, s.b, "x", "1\nB\n3\n", "B edits x");
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(BounceReason.CONFLICT, all(s, JournalRecord.Bounced.class).getFirst().reason());
        assertEquals(3, state(s, b));
    }
}
