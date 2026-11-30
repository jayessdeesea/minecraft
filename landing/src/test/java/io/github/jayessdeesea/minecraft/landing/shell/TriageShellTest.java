package io.github.jayessdeesea.minecraft.landing.shell;

import io.github.jayessdeesea.minecraft.landing.EntryId;
import io.github.jayessdeesea.minecraft.landing.FailReason;
import io.github.jayessdeesea.minecraft.landing.JournalCodec;
import io.github.jayessdeesea.minecraft.landing.JournalRecord;
import io.github.jayessdeesea.minecraft.landing.RunToken;
import io.github.jayessdeesea.minecraft.landing.Sha;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What a failure hands over (backlog/landing-batches.md, commit 8): {@code landing state <id>} for an entry in a batch
 * prints the batch's members and what became of each, its probes in order with their kept logs, and the culprit's
 * reproduce line; the culprit's candidate is kept as {@code refs/landing/failed/<id>} while an item its
 * {@code Backlog-Item} trailer names is on main, else 14 days from its {@code Failed}; each probe's log is kept under
 * {@code probes/<batch>/}, the last ten batches; and {@code landing audit} notes each flake, batch with no verdict and
 * culprit whose waiter is gone of the last 24 hours, none counted against its exit.
 */
@Tag("slow")
class TriageShellTest {

    @TempDir
    Path dir;

    /** The scoped verify, but a whole run of a tree holding {@code flaky-once} fails {@code a.ATest} the first time only. */
    static final String FLAKY = """
            log="$VERIFY_LOG"; : > "$log"
            if [ "${VERIFY_SCOPE:-whole}" = whole ] && [ -e flaky-once ] && [ ! -e "$log.flaked" ]; then
              : > "$log.flaked"
              echo "[ERROR] Tests run: 1, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 0.1 s <<< FAILURE! -- in a.ATest" >> "$log"
              echo '[INFO] BUILD FAILURE' >> "$log"; exit 1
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

    /** {@code path} written in {@code tree} and queued with no waiter, a second after the last. */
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

    /** What {@code landing state <id>} printed, alone. */
    private static String state(ScratchRepo s, String id, int exit) {
        int before = s.printed().length();
        assertEquals(exit, s.run(s.a, Poke.NONE, "state", id), s.printed());
        return s.printed().substring(before);
    }

    /** What {@code landing audit} printed, alone; its exit 0, whatever it notes. */
    private static String audit(ScratchRepo s) {
        int before = s.printed().length();
        assertEquals(0, s.audit(), s.printed());
        return s.printed().substring(before);
    }

    private static Optional<Sha> failedRef(ScratchRepo s, String id) {
        return s.git(s.a).resolve("refs/landing/failed/" + id);
    }

    private static Path probes(ScratchRepo s) {
        return s.state.resolve("probes");
    }

    private static List<String> listed(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(f -> f.getFileName().toString()).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Steps crashAt(int at) {
        AtomicInteger seen = new AtomicInteger();
        return new Steps() {
            @Override
            public void reached(int step) {
                if (step == at && seen.incrementAndGet() == 1) {
                    throw new CrashTest.Crashed(step);
                }
            }
        };
    }

    /** A green batch: each member landed, its one whole probe passed, its log kept where the line says. */
    @Test
    void aGreenBatchShowsItsMembersLandedAndItsProbe() throws IOException {
        ScratchRepo s = world(dir, 801, 8);
        String a = queue(s, s.a, "z1", "A adds z1");
        String b = queue(s, s.b, "z2", "B adds z2");
        assertEquals(0, s.integrate(), s.printed());
        String batch = all(s, JournalRecord.Batch.class).getFirst().batch().value();
        String said = state(s, a, 0);
        assertTrue(said.contains("batch " + batch + " on " + s.init + ", 2 members:"), said);
        assertTrue(said.contains("  " + a + " as "), said);
        assertTrue(said.contains("  " + b + " as "), said);
        assertEquals(2, said.split(": landed as ", -1).length - 1, said);
        Path log = probes(s).resolve(batch).resolve("1-whole.log");
        assertTrue(said.contains("  probe 1 whole: passed - log " + log), said);
        assertTrue(Files.readString(log).contains("BUILD SUCCESS"), log::toString);
        assertTrue(Files.exists(s.state.resolve("verify.log")), "the verify's own log stays");
        assertFalse(said.contains("reproduce"), said);
    }

    /**
     * A culprit charged in a batch of three: its fate, the probes of the confirm and the bisect, the line that
     * reproduces it, and its candidate kept as refs/landing/failed/<id>; an innocent's batch says it queued again.
     */
    @Test
    void aChargedCulpritShowsTheLineThatReproducesIt() {
        ScratchRepo s = world(dir, 802, 8);
        Path c = tree(s, "c");
        String a = queue(s, s.a, "z1", "A adds z1");
        String b = queue(s, s.b, "fail-a.ATest", "B breaks a.ATest");
        String cc = queue(s, c, "z3", "C adds z3");
        assertEquals(0, s.integrate(), s.printed());
        JournalRecord.Batch first = all(s, JournalRecord.Batch.class).getFirst();
        Sha culprit = first.members().get(1).candidate();
        assertEquals(Optional.of(culprit), failedRef(s, b));
        String said = state(s, b, 1);
        assertTrue(said.contains("  " + b + " as " + culprit + ": charged"), said);
        assertTrue(said.contains("  probe 1 whole: red, failing [a.ATest]"), said);
        assertTrue(said.contains("  probe 2 tests [a.ATest]: red, failing [a.ATest]"), said);
        assertTrue(said.contains("  reproduce " + b + ": git checkout " + culprit
                + " && VERIFY_SCOPE=tests VERIFY_TESTS=a.ATest "), said);
        String innocent = state(s, a, 0);
        assertTrue(innocent.contains("  " + a + " as " + first.members().getFirst().candidate() + ": queued again"),
                innocent);
        assertEquals(Optional.empty(), failedRef(s, a));
        assertEquals(Optional.empty(), failedRef(s, cc));
    }

    /** A batch of one that failed to build: charged at once, its ref set, its line the build alone. */
    @Test
    void aBatchOfOneThatDidNotBuildReproducesOnTheBuild() {
        ScratchRepo s = world(dir, 803, 1);
        String a = queue(s, s.a, "nobuild", "A breaks the build");
        assertEquals(0, s.integrate(), s.printed());
        Sha candidate = all(s, JournalRecord.Attempt.class).getFirst().candidate();
        assertEquals(Optional.of(candidate), failedRef(s, a));
        String said = state(s, a, 1);
        assertTrue(said.contains("  probe 1 whole: red, did not build"), said);
        assertTrue(said.contains("  reproduce " + a + ": git checkout " + candidate + " && VERIFY_SCOPE=build "), said);
    }

    /** A flake: the batch says so and its member queued again, and the audit notes it until 24 hours have passed. */
    @Test
    void aFlakeIsShownAndNotedForADay() {
        ScratchRepo s = world(dir, 804, 1);
        String a = queue(s, s.a, "flaky-once", "A meets a flake");
        assertEquals(0, s.integrate(), s.printed());
        JournalRecord.Flake flake = all(s, JournalRecord.Flake.class).getFirst();
        String said = state(s, a, 0);
        assertTrue(said.contains("  a flake at " + flake.candidate() + ": passed on [a.ATest]"), said);
        assertTrue(said.contains(": queued again: a flake"), said);
        assertTrue(said.contains("  probe 2 tests [a.ATest]: passed"), said);
        String noted = audit(s);
        assertTrue(noted.contains("note: [Triage] " + flake.at() + " flake: "), noted);
        s.clock.advance(Duration.ofHours(24).plusSeconds(1));
        String later = audit(s);
        assertFalse(later.contains("[Triage]"), later);
    }

    /** A batch of two with no verdict: its members queued again alone, and the audit notes the batch. */
    @Test
    void aBatchWithNoVerdictIsShownAndNoted() {
        ScratchRepo s = world(dir, 805, 8);
        String a = queue(s, s.a, "z1", "A adds z1");
        String b = queue(s, s.b, "wholered", "B reds the whole run");
        assertEquals(0, s.integrate(), s.printed());
        String batch = all(s, JournalRecord.Batch.class).getFirst().batch().value();
        String said = state(s, a, 0);
        assertTrue(said.contains("batch " + batch + " on "), said);
        assertTrue(said.contains(": queued again alone: no verdict"), said);
        String noted = audit(s);
        assertTrue(noted.contains(" no verdict: batch " + batch + " of 2"), noted);
        assertFalse(noted.contains("waiter gone: " + a), noted);
        // b is charged in a batch of its own, alone, and queued with no waiter
        assertTrue(noted.contains(" waiter gone: " + b + " charged in batch "), noted);
    }

    /** A culprit whose waiter heard its charge is not noted; one queued with no waiter is. */
    @Test
    void aCulpritIsNotedOnlyWhenItsWaiterIsGone() {
        ScratchRepo s = world(dir, 806, 1);
        s.write(s.a.resolve("nobuild"), "\n");
        s.git(s.a).ok("add", "-A");
        assertEquals(1, s.land(s.a, "A breaks the build, waited on", s.inline()), s.printed());
        String heard = all(s, JournalRecord.Failed.class).getFirst().id().value();
        String b = queue(s, s.b, "nobuild", "B breaks the build, no waiter");
        assertEquals(0, s.integrate(), s.printed());
        String noted = audit(s);
        assertFalse(noted.contains("waiter gone: " + heard), noted);
        assertTrue(noted.contains("waiter gone: " + b), noted);
        assertEquals(1, noted.lines().filter(l -> l.contains("waiter gone")).count(), noted);
    }

    /** A culprit queued by a detached land, its mark left unlocked, is noted: its waiter is gone. */
    @Test
    void aDetachedCulpritIsNotedWaiterGone() {
        ScratchRepo s = world(dir, 812, 1);
        s.write(s.a.resolve("nobuild"), "\n");
        s.git(s.a).ok("add", "-A");
        assertEquals(0, s.land(s.a, "A breaks the build, detached", Poke.NONE, "--detach"), s.printed());
        String a = s.lastQueued();
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(a, all(s, JournalRecord.Failed.class).getFirst().id().value());
        String noted = audit(s);
        assertTrue(noted.contains(" waiter gone: " + a + " charged in batch "), noted);
    }

    /** The failed ref is kept to 14 days from its Failed and pruned by the first integrator run past them. */
    @Test
    void aFailedRefIsPrunedPastFourteenDays() {
        ScratchRepo s = world(dir, 807, 1);
        String a = queue(s, s.a, "nobuild", "A breaks the build");
        assertEquals(0, s.integrate(), s.printed());
        assertTrue(failedRef(s, a).isPresent(), s.printed());
        s.clock.advance(Duration.ofDays(14).minusMinutes(1));
        assertEquals(0, s.integrate(), s.printed());
        assertTrue(failedRef(s, a).isPresent(), "kept short of 14 days");
        s.clock.advance(Duration.ofMinutes(2));
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(Optional.empty(), failedRef(s, a), s.printed());
    }

    /**
     * Kept past 14 days while main holds the backlog item its Backlog-Item trailer names, pruned once main does not; a
     * trailer git does not parse - above a later paragraph - names no item, so its ref goes at 14 days.
     */
    @Test
    void aFailedRefIsKeptWhileItsItemIsOnMain() {
        ScratchRepo s = world(dir, 808, 1);
        Path c = tree(s, "c");
        s.write(s.a.resolve("backlog/foo.md"), "# foo\n");
        s.git(s.a).ok("add", "-A");
        assertEquals(0, s.land(s.a, "foo's item", s.inline()), s.printed());
        s.git(s.b).ok("pull", "-q", "--ff-only", "origin", "main");
        s.git(c).ok("pull", "-q", "--ff-only", "origin", "main");
        s.write(s.b.resolve("nobuild"), "\n");
        s.git(s.b).ok("add", "-A");
        s.clock.advance(Duration.ofSeconds(1));
        assertEquals(5, s.land(s.b, "B breaks the build\n\nBacklog-Item: backlog/foo.md", Poke.NONE, "--timeout", "0"));
        String named = s.lastQueued();
        s.write(c.resolve("nobuild"), "\n");
        s.git(c).ok("add", "-A");
        s.clock.advance(Duration.ofSeconds(1));
        assertEquals(5, s.land(c, "C breaks the build\n\nBacklog-Item: backlog/foo.md\n\nA later paragraph.", Poke.NONE,
                "--timeout", "0"));
        String unparsed = s.lastQueued();
        assertEquals(0, s.integrate(), s.printed());
        assertTrue(failedRef(s, named).isPresent() && failedRef(s, unparsed).isPresent(), s.printed());
        s.clock.advance(Duration.ofDays(15));
        assertEquals(0, s.integrate(), s.printed());
        assertTrue(failedRef(s, named).isPresent(), "its item is on main");
        assertEquals(Optional.empty(), failedRef(s, unparsed), "a trailer git does not parse names no item");
        s.git(s.a).ok("rm", "-q", "backlog/foo.md");
        assertEquals(0, s.land(s.a, "foo's item done", s.inline()), s.printed());
        assertEquals(Optional.empty(), failedRef(s, named), "its item gone from main, past 14 days");
    }

    /** Each probe's log kept; at the eleventh batch the first batch's directory goes, ten kept. */
    @Test
    void probeLogsAreKeptForTheLastTenBatches() {
        ScratchRepo s = world(dir, 809, 1);
        for (int i = 1; i <= 11; i++) {
            s.write(s.a.resolve("z" + i), i + "\n");
            s.git(s.a).ok("add", "-A");
            s.clock.advance(Duration.ofSeconds(1));
            assertEquals(0, s.land(s.a, "adds z" + i, s.inline()), s.printed());
            if (i == 10) {
                assertEquals(10, listed(probes(s)).size(), listed(probes(s)).toString());
            }
        }
        List<String> batches = all(s, JournalRecord.Batch.class).stream().map(b -> b.batch().value()).toList();
        assertEquals(batches.subList(1, 11).stream().sorted().toList(), listed(probes(s)));
        assertEquals(List.of("1-whole.log"), listed(probes(s).resolve(batches.getLast())));
    }

    /** Killed once the culprit's ref is set, before its Failed: the next run charges it, the ref at its candidate. */
    @Test
    void aCrashAfterTheFailedRefIsSetIsChargedNext() {
        ScratchRepo s = world(dir, 810, 1);
        String a = queue(s, s.a, "nobuild", "A breaks the build");
        s.steps = crashAt(14);
        assertThrows(CrashTest.Crashed.class, s::integrate);
        assertTrue(failedRef(s, a).isPresent(), s.printed());
        assertEquals(List.of(), all(s, JournalRecord.Failed.class));
        s.steps = new Steps() {
        };
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(1, all(s, JournalRecord.Failed.class).size(), s.printed());
        assertEquals(Optional.of(all(s, JournalRecord.Attempt.class).getLast().candidate()), failedRef(s, a));
        assertEquals(1, state(s, a, 1).lines().filter(l -> l.contains("reproduce")).count());
        assertEquals(0, s.audit(), s.printed());
    }

    /** Killed mid-copy of a probe's log: the next run lands the entry, the partial copy gone, that probe's log not kept. */
    @Test
    void aCrashMidCopyOfAProbeLogLeavesNoHalfLog() {
        ScratchRepo s = world(dir, 811, 1);
        String a = queue(s, s.a, "z1", "A adds z1");
        s.steps = crashAt(15);
        assertThrows(CrashTest.Crashed.class, s::integrate);
        String first = all(s, JournalRecord.Batch.class).getFirst().batch().value();
        s.steps = new Steps() {
        };
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(List.of(), listed(probes(s).resolve(first)).stream().filter(f -> f.endsWith(".part")).toList());
        String said = state(s, a, 0);
        assertTrue(said.contains("batch " + first + " on "), said);
        assertTrue(said.contains("  probe 1 whole: passed - no log kept"), said);
        assertTrue(said.contains("  probe 1 whole: passed - log "), said);
        assertEquals(0, s.audit(), s.printed());
    }

    /** An entry from before batches prints as it did: no batch view under its state. */
    @Test
    void anEntryFromBeforeBatchesPrintsAsToday() {
        ScratchRepo s = world(dir, 812, 1);
        EntryId id = EntryId.next(s.clock, s.random);
        Journal journal = new Journal(s.state.resolve("journal.jsonl"), new JournalCodec());
        RunToken run = RunToken.next(s.random);
        journal.append(new JournalRecord.Attempt(run, s.clock.instant(), id, s.init, s.init));
        journal.append(new JournalRecord.Failed(run, s.clock.instant(), id, FailReason.BUILD_FAILED, "red"));
        String said = state(s, id.value(), 1);
        assertFalse(said.contains("batch "), said);
        assertFalse(said.contains("probe "), said);
        assertFalse(said.contains("reproduce"), said);
    }

    /** A stale lock on a failed ref: git refuses the prune's delete, said, and the run's exit and journal are as without. */
    @Test
    void aPruneGitRefusesChangesNothingOfTheRun() throws IOException {
        ScratchRepo s = world(dir, 813, 1);
        String a = queue(s, s.a, "nobuild", "A breaks the build");
        assertEquals(0, s.integrate(), s.printed());
        Files.writeString(s.a.resolve(".git/refs/landing/failed/" + a + ".lock"), "");
        s.clock.advance(Duration.ofDays(15));
        int records = s.journal().size();
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(List.of(), s.journal().subList(records, s.journal().size()).stream()
                .filter(r -> r instanceof JournalRecord.Fault || r instanceof JournalRecord.Halted).toList());
        assertTrue(failedRef(s, a).isPresent(), "git refused its delete");
        assertTrue(s.printed().contains("[Fault] housekeeping"), s.printed());
    }

    /** A batch's probe logs Windows will not delete - a file there held open: said as housekeeping, and the run as without. */
    @Test
    void aProbeLogsPruneRefusedIsSaidAsHousekeeping() throws IOException {
        org.junit.jupiter.api.Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"),
                "an open file blocks its delete on Windows only");
        ScratchRepo s = world(dir, 815, 1);
        queue(s, s.a, "nobuild", "A breaks the build");
        Path old = probes(s).resolve("20260101T000000Z-0000000b");
        Files.createDirectories(old);
        Files.writeString(old.resolve("1.log"), "a log");
        try (java.io.FileInputStream open = new java.io.FileInputStream(old.resolve("1.log").toFile())) {
            assertEquals(0, s.integrate(), s.printed());
        }
        assertTrue(s.printed().contains("[Fault] housekeeping: the probe logs' prune not done ("), s.printed());
        assertFalse(s.printed().contains("not said"), s.printed());
    }

    /** A failed ref git will not write: said, and the charge stands - its Failed written, its waiter's 1. */
    @Test
    void aFailedRefNotWrittenStillCharges() throws IOException {
        ScratchRepo s = world(dir, 814, 1);
        String a = queue(s, s.a, "nobuild", "A breaks the build");
        Files.createDirectories(s.a.resolve(".git/refs/landing/failed"));
        Files.writeString(s.a.resolve(".git/refs/landing/failed/" + a + ".lock"), "");
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(1, all(s, JournalRecord.Failed.class).size(), s.printed());
        assertEquals(List.of(), all(s, JournalRecord.Fault.class), s.printed());
        assertEquals(Optional.empty(), failedRef(s, a));
        state(s, a, 1);
        assertTrue(s.printed().contains("[Fault] refs/landing/failed/" + a + " not set"), s.printed());
    }

    /** A waiter that heard its entry land, more in its worktree since, exits 5 and leaves no mark. */
    @Test
    void aWaiterThatHeardALandingLeavesNoMark() {
        ScratchRepo s = world(dir, 815, 1);
        s.steps = new Steps() {
            @Override
            public void reached(int step) {
                if (step == 13) {
                    s.write(s.a.resolve("x"), "more\n");
                }
            }
        };
        s.write(s.a.resolve("z1"), "z1\n");
        s.git(s.a).ok("add", "-A");
        assertEquals(5, s.land(s.a, "A adds z1", s.inline()), s.printed());
        assertEquals(List.of(), listed(s.state.resolve("waiters")), s.printed());
    }

    /**
     * A ref whose entry has no Failed - the journal compacted, or the run dead before the charge - is aged by its
     * candidate's committer date: kept 14 days from it.
     */
    @Test
    void aFailedRefWithNoFailedIsAgedByItsCommit() {
        ScratchRepo s = world(dir, 816, 1);
        EntryId id = EntryId.next(s.clock, s.random);
        Git dated = s.git(s.a).with(java.util.Map.of("GIT_COMMITTER_DATE", s.clock.instant().toString()));
        Sha commit = Sha.parse(dated.ok("commit-tree", s.git(s.a).tree(s.init).value(), "-p", s.init.value(), "-m",
                "a culprit").strip());
        s.git(s.a).ok("update-ref", "refs/landing/failed/" + id, commit.value());
        assertEquals(0, s.integrate(), s.printed());
        assertTrue(failedRef(s, id.value()).isPresent(), "kept from its commit's date");
        s.clock.advance(Duration.ofDays(14).plusMinutes(1));
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(Optional.empty(), failedRef(s, id.value()), s.printed());
    }
}
