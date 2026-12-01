package io.github.jayessdeesea.minecraft.objectives.shell;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code objective dispatch} and {@code dispatch --shadow} on a scratch repository and a fake landing: the first prints
 * the digest and writes nothing; the second prints nothing and writes the ref for the next start under
 * refs/dispatch-shadow/, its would-be brief, the digest and a line of dispatch.log, and a said line's first appearance
 * to the watch log as {@code [Dispatch]}; an error is a line of dispatch.log and exit 1. Slow: a JVM a pass for the fake
 * landing, about 10 s in all.
 */
@Tag("slow")
class ObjectiveTest {

    private static final Instant NOW = Instant.parse("2026-11-30T12:00:00Z");
    private static final String MAIN = "0".repeat(40);

    @TempDir
    Path dir;

    private record Ran(int exit, String out, String err) {
    }

    private Ran run(Scratch s, Instant at, String... args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int exit = new Objective(s.env, s.repo, InstantSource.fixed(at), new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8), Duration.ofSeconds(1)).run(args);
        return new Ran(exit, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    /** Item a in progress on main, its entry e1 failed: a triage is due. */
    private Scratch failed() {
        Scratch s = new Scratch(dir);
        String main = s.commit(NOW.minus(Duration.ofDays(1)), "backlog/a.md",
                Scratch.item("status: in-progress\nstream: claude/a\n"));
        s.git("branch", "claude/a");
        s.landingSays(Scratch.queueJson(NOW, main, null, Scratch.entryJson("20261130T100000Z-0000abcd",
                NOW.minus(Duration.ofHours(2)), "FAILED", "BUILD_FAILED", "c".repeat(40), "backlog/a.md")), "", 0);
        return s;
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static List<String> lines(Path file) {
        return read(file).lines().toList();
    }

    @Test
    void shadowWritesTheRefTheBriefTheDigestAndALogLineAndPrintsNothing() {
        Scratch s = failed();
        Ran ran = run(s, NOW, "dispatch", "--shadow");
        assertEquals(new Ran(0, "", ""), ran);
        assertFalse(s.git("rev-parse", "--verify", "-q", "refs/dispatch-shadow/landing/20261130T100000Z-0000abcd").isEmpty());
        Path brief = s.state.resolve("shadow/20261130T120000Z-triage-fix-a.md");
        assertTrue(Files.exists(brief), "no brief in " + s.state);
        assertTrue(read(brief).contains("TRIAGE_FIX"), read(brief));
        assertTrue(read(s.state.resolve("digest.md")).contains("next: TRIAGE_FIX backlog/a.md"), read(s.state.resolve("digest.md")));
        List<String> log = lines(s.state.resolve("dispatch.log"));
        assertEquals(1, log.size(), log.toString());
        assertTrue(log.getFirst().startsWith(NOW + " next=TRIAGE_FIX refs/dispatch/landing/20261130T100000Z-0000abcd"), log.getFirst());
        assertTrue(log.getFirst().contains("brief=shadow/20261130T120000Z-triage-fix-a.md"), log.getFirst());
        assertFalse(Files.exists(s.garrison.resolve("watch-log.md")), "nothing said, nothing to the watch log");
    }

    @Test
    void aSecondPassFindsTheStartMadeAndWritesNoSecondBrief() {
        Scratch s = failed();
        run(s, NOW, "dispatch", "--shadow");
        Ran again = run(s, NOW.plus(Duration.ofMinutes(30)), "dispatch", "--shadow");
        assertEquals(0, again.exit(), again.toString());
        try (var briefs = Files.list(s.state.resolve("shadow"))) {
            assertEquals(1, briefs.count());
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        List<String> log = lines(s.state.resolve("dispatch.log"));
        assertEquals(2, log.size(), log.toString());
        assertTrue(log.get(1).startsWith(NOW.plus(Duration.ofMinutes(30)) + " next=none"), log.get(1));
    }

    @Test
    void aSaidLinesFirstAppearanceGoesToTheWatchLogOnce() {
        Scratch s = new Scratch(dir);
        s.commit(NOW.minus(Duration.ofDays(1)), "backlog/a.md", Scratch.item("status: in-progress\nstream: claude/a\n"));
        s.git("branch", "claude/a");
        s.landingSays(Scratch.queueJson(NOW, MAIN, "verify broken"), "", 0);
        run(s, NOW, "dispatch", "--shadow");
        run(s, NOW.plus(Duration.ofMinutes(30)), "dispatch", "--shadow");
        String watch = read(s.garrison.resolve("watch-log.md"));
        assertEquals(1, watch.split("\\[Dispatch]", -1).length - 1, watch);
        assertTrue(watch.contains("HALTED") && watch.contains("verify broken"), watch);
        assertTrue(read(s.state.resolve("said.json")).contains("HALTED"), read(s.state.resolve("said.json")));
        s.landingSays(Scratch.queueJson(NOW, MAIN, null), "", 0);
        run(s, NOW.plus(Duration.ofMinutes(60)), "dispatch", "--shadow");
        assertFalse(read(s.state.resolve("said.json")).contains("HALTED"), read(s.state.resolve("said.json")));
        s.landingSays(Scratch.queueJson(NOW, MAIN, "verify broken"), "", 0);
        run(s, NOW.plus(Duration.ofMinutes(90)), "dispatch", "--shadow");
        assertEquals(2, read(s.garrison.resolve("watch-log.md")).split("\\[Dispatch]", -1).length - 1,
                "said again once it had stopped: " + read(s.garrison.resolve("watch-log.md")));
    }

    @Test
    void anErrorIsALineOfTheLogAndExitOne() {
        Scratch s = failed();
        s.landingSays("", "the journal is torn\n", 6);
        Ran ran = run(s, NOW, "dispatch", "--shadow");
        assertEquals(1, ran.exit(), ran.toString());
        assertEquals("", ran.out());
        assertTrue(ran.err().contains("exit 6"), ran.err());
        List<String> log = lines(s.state.resolve("dispatch.log"));
        assertEquals(1, log.size(), log.toString());
        assertTrue(log.getFirst().startsWith(NOW + " error ") && log.getFirst().contains("the journal is torn"), log.getFirst());
        assertFalse(Files.exists(s.state.resolve("digest.md")));
    }

    @Test
    void dispatchPrintsTheDigestAndWritesNothing() {
        Scratch s = failed();
        Ran ran = run(s, NOW, "dispatch");
        assertEquals(0, ran.exit(), ran.toString());
        assertTrue(ran.out().contains("next: TRIAGE_FIX backlog/a.md"), ran.out());
        assertFalse(Files.exists(s.state), "nothing written: " + s.state);
        assertEquals("", s.git("for-each-ref", "refs/dispatch-shadow/"));
    }

    /** From a subdirectory of a worktree, main is still read whole: its items' paths are the repository's. */
    @Test
    void dispatchFromASubdirectoryReadsMain() {
        Scratch s = failed();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int exit = new Objective(s.env, s.repo.resolve("backlog"), InstantSource.fixed(NOW), new PrintStream(out, true,
                StandardCharsets.UTF_8), new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8)).run("dispatch");
        assertEquals(0, exit);
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("next: TRIAGE_FIX backlog/a.md"), out.toString(StandardCharsets.UTF_8));
    }

    /** The pass's time is read once the lock is held, not while it waited: its log line is the later time. */
    @Test
    void theTimeIsReadOnceTheLockIsHeld() throws InterruptedException {
        Scratch s = failed();
        Instant later = NOW.plus(Duration.ofMinutes(1));
        java.util.concurrent.atomic.AtomicReference<Instant> time = new java.util.concurrent.atomic.AtomicReference<>(NOW);
        DispatchLock.Held held = DispatchLock.acquire(s.state.resolve("dispatch.lock"), Duration.ZERO).orElseThrow();
        Thread release = new Thread(() -> {
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            time.set(later);
            held.close();
        });
        release.start();
        int exit = new Objective(s.env, s.repo, time::get, new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8), Duration.ofSeconds(10))
                .run("dispatch", "--shadow");
        release.join();
        assertEquals(0, exit);
        assertTrue(lines(s.state.resolve("dispatch.log")).getFirst().startsWith(later + " next="),
                read(s.state.resolve("dispatch.log")));
    }

    @Test
    void aDispatchThatFailsIsExitOneAndWritesNothing() {
        Scratch s = failed();
        s.landingSays("not json", "", 0);
        Ran ran = run(s, NOW, "dispatch");
        assertEquals(1, ran.exit(), ran.toString());
        assertEquals("", ran.out());
        assertTrue(ran.err().contains("not JSON"), ran.err());
        assertFalse(Files.exists(s.state));
    }

    @Test
    void aMisuseIsTwo() {
        Scratch s = failed();
        for (String[] args : List.of(new String[] {}, new String[] {"dispatch", "--next"}, new String[] {"check", "m.txt"})) {
            Ran ran = run(s, NOW, args);
            assertEquals(2, ran.exit(), List.of(args).toString());
            assertTrue(ran.err().contains("usage"), ran.err());
        }
    }

    @Test
    void aLockHeldIsAnErrorOfItsOwn() {
        Scratch s = failed();
        try (DispatchLock.Held held = DispatchLock.acquire(s.state.resolve("dispatch.lock"), Duration.ZERO).orElseThrow()) {
            Ran ran = run(s, NOW, "dispatch", "--shadow");
            assertEquals(1, ran.exit(), ran.toString());
            assertTrue(lines(s.state.resolve("dispatch.log")).getFirst().contains("dispatch.lock"), read(s.state.resolve("dispatch.log")));
        }
        assertEquals("", s.git("for-each-ref", "refs/dispatch-shadow/"));
    }
}
