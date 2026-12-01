package io.github.jayessdeesea.minecraft.objectives.shell;

import io.github.jayessdeesea.minecraft.objectives.Answer;
import io.github.jayessdeesea.minecraft.objectives.EntryState;
import io.github.jayessdeesea.minecraft.objectives.ItemFacts;
import io.github.jayessdeesea.minecraft.objectives.ItemPath;
import io.github.jayessdeesea.minecraft.objectives.Queue;
import io.github.jayessdeesea.minecraft.objectives.Status;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the shell gathers for {@code Dispatcher.decide}, from a scratch repository and a fake landing: the queue by
 * {@code landing state --json} (loud on its 6, on JSON that isn't the form, and past its timeout), every item at HEAD
 * with its git dates, the answer of an answered needs-decision item from its revisions, an item never on main read at
 * a failed entry's candidate, and the starts made as refs. Slow: a JVM a row for the fake landing, about 10 s in all.
 */
@Tag("slow")
class GatherTest {

    private static final Instant T0 = Instant.parse("2026-11-20T10:00:00Z");

    @TempDir
    Path dir;

    private static Instant t(int hours) {
        return T0.plus(Duration.ofHours(hours));
    }

    private Gather gather(Scratch s, Duration timeout) {
        Git git = new Git(s.repo, s.env, Duration.ofSeconds(60));
        return new Gather(git, new LandingState(s.env, Path.of(s.env.get("LANDING_ARGS")), s.env.get("LANDING_JAVA"), timeout),
                new Refs(git, Refs.SHADOW), "main");
    }

    private Gathered gather(Scratch s) {
        return gather(s, Duration.ofSeconds(60)).gather();
    }

    private static ItemFacts of(Gathered g, String slug) {
        return g.facts().stream().filter(f -> f.path().equals(new ItemPath(slug))).findFirst()
                .orElseThrow(() -> new AssertionError("no facts for " + slug + " in " + g.facts()));
    }

    private Scratch quietQueue() {
        Scratch s = new Scratch(dir);
        s.landingSays(Scratch.queueJson(t(100), "0".repeat(40), null), "", 0);
        return s;
    }

    @Test
    void everyItemAtHeadIsReadWithWhenItLastChanged() {
        Scratch s = quietQueue();
        s.commit(t(1), Map.of("backlog/a.md", Scratch.item("status: in-progress\nstream: claude/a\n"),
                "backlog/README.md", "# the backlog\n", "docs/x.md", "x\n"));
        s.commit(t(2), "backlog/b.md", Scratch.item("status: ready\n"));
        s.commit(t(3), "backlog/a.md", Scratch.item("status: in-progress\nstream: claude/a\n") + "more\n");
        Gathered g = gather(s);
        assertEquals(List.of(new ItemPath("a"), new ItemPath("b")), g.facts().stream().map(ItemFacts::path).toList());
        ItemFacts a = of(g, "a");
        assertEquals(Status.IN_PROGRESS, a.onMain().status());
        assertEquals("claude/a", a.onMain().stream());
        assertTrue(a.everOnMain());
        assertEquals(t(3), a.itemMovedAt());
        assertFalse(a.streamExists());
        assertNull(a.answer());
        assertEquals(t(2), of(g, "b").itemMovedAt());
        assertEquals(List.of(), g.started());
        assertEquals(t(100), g.queue().at());
    }

    @Test
    void aStreamBranchGivesItsTipsTime() {
        Scratch s = quietQueue();
        s.commit(t(1), "backlog/a.md", Scratch.item("status: in-progress\nstream: claude/a\n"));
        s.git("checkout", "-q", "-b", "claude/a");
        s.commit(t(4), "code.txt", "code\n");
        s.git("checkout", "-q", "main");
        ItemFacts a = of(gather(s), "a");
        assertTrue(a.streamExists());
        assertEquals(t(4), a.streamTipAt());
    }

    @Test
    void aReworkGivesTheCommitThatSetItAsItsRoundStart() {
        Scratch s = quietQueue();
        s.commit(t(1), Map.of("backlog/a.md", Scratch.item("status: in-progress\nstream: claude/a\n"),
                "backlog/b.md", Scratch.item("status: in-progress\nstream: claude/b\n")));
        String rework = s.commit(t(5), Map.of("backlog/a.md", Scratch.item("status: rework\nstream: claude/a\n"),
                "backlog/b.md", Scratch.item("status: in-progress\nstream: claude/b\n") + "touched in the same commit\n"));
        s.commit(t(6), "backlog/a.md", Scratch.item("status: rework\nstream: claude/a\n") + "a note\n");
        Gathered g = gather(s);
        ItemFacts a = of(g, "a");
        assertEquals(rework, a.reworkCommit());
        assertEquals(t(5), a.roundStart());
        assertEquals(t(6), a.itemMovedAt());
        assertNull(of(g, "b").roundStart(), "only the item whose own diff set rework");
    }

    /** Rework however YAML takes it - quoted, a comment after it, the README template's spacing - is rework. */
    @ParameterizedTest
    @ValueSource(strings = {"status: \"rework\"\n", "status: rework # back to design\n",
            "status: rework        # proposed | ready | in-progress\n", "status: 'rework'\n"})
    void reworkWrittenAnyWayYamlTakesIt(String front) {
        Scratch s = quietQueue();
        s.commit(t(1), "backlog/a.md", Scratch.item("status: in-progress\nstream: claude/a\n"));
        String rework = s.commit(t(5), "backlog/a.md", Scratch.item(front + "stream: claude/a\n"));
        ItemFacts a = of(gather(s), "a");
        assertEquals(Status.REWORK, a.onMain().status());
        assertEquals(rework, a.reworkCommit());
        assertEquals(t(5), a.roundStart());
    }

    /** Set back to rework after leaving it: the round starts at the re-entry, and its commit is the rework's. */
    @Test
    void aReEntryToReworkStartsANewRound() {
        Scratch s = quietQueue();
        s.commit(t(1), "backlog/a.md", Scratch.item("status: in-progress\nstream: claude/a\n"));
        s.commit(t(2), "backlog/a.md", Scratch.item("status: rework\nstream: claude/a\n"));
        s.commit(t(3), "backlog/a.md", Scratch.item("status: in-progress\nstream: claude/a\n"));
        s.commit(t(4), "backlog/a.md", Scratch.item("status: in-progress\nstream: claude/a\n") + "built again\n");
        String again = s.commit(t(5), "backlog/a.md", Scratch.item("status: rework # again\nstream: claude/a\n"));
        s.commit(t(6), "backlog/a.md", Scratch.item("status: rework # again\nstream: claude/a\n") + "a note\n");
        ItemFacts a = of(gather(s), "a");
        assertEquals(again, a.reworkCommit());
        assertEquals(t(5), a.roundStart());
    }

    /** An item that left rework, named by an entry: its round starts when it left, whatever the line's form. */
    @Test
    void anItemThatLeftReworkStartsItsRoundThen() {
        Scratch s = new Scratch(dir);
        s.commit(t(1), "backlog/a.md", Scratch.item("status: \"rework\"\nstream: claude/a\n"));
        s.commit(t(3), "backlog/a.md", Scratch.item("status: in-progress  # built again\nstream: claude/a\n"));
        s.commit(t(4), "backlog/a.md", Scratch.item("status: in-progress  # built again\nstream: claude/a\n") + "more\n");
        s.landingSays(Scratch.queueJson(t(100), "0".repeat(40), null, Scratch.entryJson("20261120T100000Z-00000001", t(50),
                "FAILED", "BUILD_FAILED", "c".repeat(40), "backlog/a.md")), "", 0);
        ItemFacts a = of(gather(s), "a");
        assertEquals(t(3), a.roundStart());
        assertNull(a.reworkCommit());
    }

    /**
     * An item whose facts can't be gathered - here an answer committed out of time order, which {@code Answer} refuses -
     * is read as unreadable, why said; the pass and the other items go on.
     */
    @Test
    void anItemWhoseFactsCantBeGatheredIsUnreadableAndThePassGoesOn() {
        Scratch s = quietQueue();
        s.commit(t(1), "backlog/b.md", Scratch.item("status: ready\n"));
        s.commit(t(5), "backlog/a.md", Scratch.asked("needs-decision", ""));
        s.commit(t(6), "backlog/a.md", Scratch.asked("needs-decision", "\"yes\""));
        s.commit(t(2), "backlog/a.md", Scratch.asked("needs-decision", "\"yes\"")
                + "2. And? `returns-to: design`. `answer:` \"no\"\n");
        Gathered g = gather(s);
        ItemFacts a = of(g, "a");
        assertNull(a.onMain().status());
        assertTrue(a.onMain().unreadable().contains("facts"), a.onMain().unreadable());
        assertEquals(Status.READY, of(g, "b").onMain().status());
    }

    /** Main is the ref named, not HEAD: a worktree on a branch reads main's items. */
    @Test
    void mainIsReadNotHead() {
        Scratch s = quietQueue();
        s.commit(t(1), "backlog/a.md", Scratch.item("status: ready\n"));
        s.git("checkout", "-q", "-b", "claude/x");
        s.commit(t(2), Map.of("backlog/a.md", Scratch.item("status: in-progress\nstream: claude/x\n"),
                "backlog/c.md", Scratch.item("status: ready\n")));
        Gathered g = gather(s);
        assertEquals(List.of(new ItemPath("a")), g.facts().stream().map(ItemFacts::path).toList());
        assertEquals(Status.READY, of(g, "a").onMain().status());
        assertEquals(t(1), of(g, "a").itemMovedAt());
    }

    @Test
    void anAnsweredItemsAnswerIsTheCommitThatAnsweredItsRound() {
        Scratch s = quietQueue();
        s.commit(t(1), "backlog/a.md", Scratch.asked("needs-decision", ""));
        String answered = s.commit(t(2), "backlog/a.md", Scratch.asked("needs-decision", "\"yes\" (operator)"));
        s.commit(t(3), "backlog/a.md", Scratch.asked("needs-decision", "\"yes, plainly\" (operator)"));
        ItemFacts a = of(gather(s), "a");
        assertEquals(new Answer(answered, t(2), t(2), null), a.answer());
        assertNull(of(gather(s), "a").fromEntry());
    }

    @Test
    void anOpenQuestionHasNoAnswer() {
        Scratch s = quietQueue();
        s.commit(t(1), "backlog/a.md", Scratch.asked("needs-decision", ""));
        assertNull(of(gather(s), "a").answer());
    }

    @Test
    void anItemDeletedFromMainAndNamedByAnEntryWasOnMain() {
        Scratch s = new Scratch(dir);
        s.commit(t(1), "backlog/a.md", Scratch.item("status: in-progress\nstream: claude/a\n"));
        Map<String, String> gone = new java.util.HashMap<>();
        gone.put("backlog/a.md", null);
        s.commit(t(2), gone);
        s.landingSays(Scratch.queueJson(t(100), "0".repeat(40), null,
                Scratch.entryJson("20261120T100000Z-00000001", t(50), "FAILED", "BUILD_FAILED", "c".repeat(40), "backlog/a.md")), "", 0);
        ItemFacts a = of(gather(s), "a");
        assertTrue(a.everOnMain());
        assertNull(a.onMain());
        assertNull(a.fromEntry());
    }

    @Test
    void anItemNeverOnMainIsReadAtItsFailedEntrysCandidate() {
        Scratch s = new Scratch(dir);
        s.commit(t(1), "x.txt", "x\n");
        s.git("checkout", "-q", "-b", "claude/n");
        String candidate = s.commit(t(2), "backlog/n.md", Scratch.item("status: in-progress\nstream: claude/n\n"));
        s.git("checkout", "-q", "main");
        s.landingSays(Scratch.queueJson(t(100), "0".repeat(40), null,
                Scratch.entryJson("20261120T100000Z-00000001", t(50), "FAILED", "BUILD_FAILED", candidate, "backlog/n.md"),
                Scratch.entryJson("20261120T100000Z-00000002", t(51), "BOUNCED", "CONFLICT", null, "backlog/m.md"),
                Scratch.entryJson("20261120T100000Z-00000003", t(52), "FAILED", "BUILD_FAILED", candidate, "docs/not-an-item.md")), "", 0);
        Gathered g = gather(s);
        ItemFacts n = of(g, "n");
        assertFalse(n.everOnMain());
        assertNull(n.onMain());
        assertEquals(Status.IN_PROGRESS, n.fromEntry().status());
        assertTrue(n.streamExists(), "its stream from the candidate's text");
        ItemFacts m = of(g, "m");
        assertFalse(m.everOnMain());
        assertNull(m.fromEntry());
        assertEquals(List.of(new ItemPath("m"), new ItemPath("n")), g.facts().stream().map(ItemFacts::path).toList());
    }

    @Test
    void theQueueIsLandingsJsonAskedForWithStateJson() {
        Scratch s = new Scratch(dir);
        s.commit(t(1), "x.txt", "x\n");
        s.landingSays(Scratch.queueJson(t(100), "a".repeat(40), "verify broken",
                Scratch.entryJson("20261120T100000Z-00000001", t(50), "QUEUED", null, null)), "", 0);
        Queue q = gather(s).queue();
        assertEquals("verify broken", q.halted());
        assertEquals(EntryState.QUEUED, q.entries().getFirst().state());
        assertEquals("state --json\n", read(s.landing.resolve("calls")));
    }

    @Test
    void landingsSixIsLoudWithWhatItSaid() {
        Scratch s = new Scratch(dir);
        s.commit(t(1), "x.txt", "x\n");
        s.landingSays("", "the journal is torn\n", 6);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> gather(s));
        assertTrue(e.getMessage().contains("exit 6") && e.getMessage().contains("the journal is torn"), e.getMessage());
    }

    @Test
    void jsonThatIsntTheFormIsLoud() {
        Scratch s = new Scratch(dir);
        s.commit(t(1), "x.txt", "x\n");
        s.landingSays("{\"version\":2}\n", "", 0);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> gather(s));
        assertTrue(e.getMessage().contains("version"), e.getMessage());
    }

    @Test
    void aLandingThatDoesntAnswerInTimeIsLoud() {
        Scratch s = quietQueue();
        s.commit(t(1), "x.txt", "x\n");
        Scratch.write(s.landing.resolve("sleep"), "5");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> gather(s, Duration.ofSeconds(1)).gather());
        assertTrue(e.getMessage().contains("no answer in 1 s"), e.getMessage());
    }

    @Test
    void anArgsFileNotThereIsLoud() {
        Scratch s = quietQueue();
        s.commit(t(1), "x.txt", "x\n");
        Git git = new Git(s.repo, s.env, Duration.ofSeconds(60));
        Gather gather = new Gather(git, new LandingState(s.env, dir.resolve("none.args"), s.env.get("LANDING_JAVA"),
                Duration.ofSeconds(60)), new Refs(git, Refs.SHADOW), "main");
        IllegalStateException e = assertThrows(IllegalStateException.class, gather::gather);
        assertTrue(e.getMessage().contains("none.args"), e.getMessage());
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
