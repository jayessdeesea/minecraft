package io.github.jayessdeesea.minecraft.landing.shell;

import io.github.jayessdeesea.minecraft.landing.shell.RecordRepo.Ran;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static io.github.jayessdeesea.minecraft.landing.shell.RecordRepo.ITEM;
import static io.github.jayessdeesea.minecraft.landing.shell.RecordRepo.id;
import static io.github.jayessdeesea.minecraft.landing.shell.RecordRepo.read;
import static io.github.jayessdeesea.minecraft.landing.shell.RecordRepo.write;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * tools/ops/record.sh lands an item alone by named edits to main's copy as it is when run (backlog/objective-lifecycle.md,
 * commit 5b; DEVELOPMENT.md, record.sh): from a temporary worktree at the fetched main, through commit.sh --detach,
 * writing nothing in the caller's worktree or branch; 5 while a request naming the item is queued, 8 when Questions
 * changed on main since the copy read. The edits themselves are {@link RecordEditTest}'s.
 */
class RecordShTest {

    /** The edits of R1: a question asked, the status that says so, a History line. */
    private static final String ASKED = ITEM.replace("status: in-progress", "status: needs-decision")
            .replace("1. Which? `answer:`\n", "1. Which? `answer:`\n2. And? `answer:`\n") + "- asked\n";

    @TempDir
    Path dir;

    @TempDir
    Path outside;

    private RecordRepo r;

    @BeforeEach
    void repo() throws IOException {
        r = new RecordRepo(dir, outside);
    }

    private String h() throws IOException {
        return r.file("h.txt", "- asked\n");
    }

    private String q() throws IOException {
        return r.file("q.txt", "1. Which? `answer:`\n2. And? `answer:`\n");
    }

    private Ran r1(Path a, String read) throws IOException, InterruptedException {
        return r.edit(a, "--read", read, "--status", "needs-decision", "--history", h(), "--questions", q());
    }

    @Test
    void r01TheEditsAreQueuedOnMainsCopyAndNothingIsWrittenHere() throws IOException, InterruptedException {
        Path a = r.stream();
        String head = r.git(a, "rev-parse", "HEAD");
        Ran ran = r1(a, r.shown(a));
        assertEquals(0, ran.exit(), ran.out());
        assertEquals(ASKED, r.landed(1));
        assertEquals("land " + r.message("backlog/a.md") + " --detach", r.calls().getFirst());
        assertTrue(r.calls().get(1).startsWith("in record/a-"), r.calls().toString());
        assertEquals(List.of("status M  backlog/a.md"), r.calls().subList(2, r.calls().size()));
        assertEquals(ITEM, read(a), "the caller's item as it was");
        assertEquals("two\n", Files.readString(a.resolve("code.txt")));
        assertEquals(head, r.git(a, "rev-parse", "HEAD"), "no commit on the caller's branch");
        assertEquals("M code.txt", r.git(a, "status", "--porcelain"));
        assertTrue(ran.out().contains("queued " + id(1)) && ran.out().contains("+2. And? `answer:`"), ran.out());
        r.nothingLeft(a);
    }

    @Test
    void r02WhatMainGainedSinceTheReadIsKeptAndTheEntryFollowsIt() throws IOException, InterruptedException {
        Path a = r.stream();
        String read = r.shown(a);
        String moved = ITEM.replace("status: in-progress", "status: blocked") + "- theirs\n";
        r.mainMoves(moved);
        Ran ran = r.edit(a, "--read", read, "--history", h(), "--questions", q());
        assertEquals(0, ran.exit(), ran.out());
        assertEquals(moved.replace("1. Which? `answer:`\n", "1. Which? `answer:`\n2. And? `answer:`\n") + "- asked\n",
                r.landed(1));
    }

    @Test
    void r03ARecordBouncedIsMadeAgainWhole() throws IOException, InterruptedException {
        Path a = r.stream();
        String read = r.shown(a);
        assertEquals(0, r1(a, read).exit());
        Ran ran = r1(a, read);
        assertEquals(0, ran.exit(), ran.out());
        assertEquals(ASKED, r.landed(2));
    }

    @Test
    void r04ARecordLandedIsNotMadeAgain() throws IOException, InterruptedException {
        Path a = r.stream();
        String read = r.shown(a);
        assertEquals(0, r1(a, read).exit());
        r.lands(1);
        Ran ran = r1(a, read);
        assertEquals(0, ran.exit(), ran.out());
        assertTrue(ran.out().contains("nothing to record"), ran.out());
        assertEquals(1, r.lands());
        r.nothingLeft(a);
    }

    @Test
    void r04bARecordLandedThenASecondEntryQueuesOnlyTheNewOne() throws IOException, InterruptedException {
        Path a = r.stream();
        String read = r.shown(a);
        assertEquals(0, r1(a, read).exit());
        r.lands(1);
        Ran ran = r.edit(a, "--history", r.file("h2.txt", "- asked\n- again\n"));
        assertEquals(0, ran.exit(), ran.out());
        assertEquals(ASKED + "- again\n", r.landed(2));
    }

    @Test
    void r05ARequestQueuedNamingTheItemIsFive() throws IOException, InterruptedException {
        Path a = r.stream();
        r.queued(a, id(7), "backlog/a.md");
        Ran ran = r.edit(a, "--history", h());
        assertEquals(5, ran.exit(), ran.out());
        assertTrue(ran.out().contains(id(7)), ran.out());
        assertEquals(0, r.lands());
        r.nothingLeft(a);
    }

    @Test
    void r05bARequestQueuedNamingAnotherItemIsNoBar() throws IOException, InterruptedException {
        Path a = r.stream();
        r.queued(a, id(7), "backlog/b.md");
        Ran ran = r.edit(a, "--history", h());
        assertEquals(0, ran.exit(), ran.out());
        assertEquals(ITEM + "- asked\n", r.landed(1));
    }

    @Test
    void r06QuestionsAnsweredOnMainSinceTheReadAreEight() throws IOException, InterruptedException {
        Path a = r.stream();
        String read = r.shown(a);
        String head = r.git(a, "rev-parse", "HEAD");
        r.mainMoves(ITEM.replace("`answer:`", "`answer:` yes"));
        Ran ran = r.edit(a, "--read", read, "--questions", q());
        assertEquals(8, ran.exit(), ran.out());
        assertTrue(ran.out().contains("+1. Which? `answer:` yes"), ran.out());
        assertEquals(0, r.lands());
        assertEquals(ITEM, read(a));
        assertEquals(head, r.git(a, "rev-parse", "HEAD"));
        r.nothingLeft(a);
    }

    @Test
    void r07AReadThatIsNoMainIsRefused() throws IOException, InterruptedException {
        Path a = r.stream();
        r.git(a, "commit", "-q", "-am", "code");
        Ran ran = r.edit(a, "--read", r.git(a, "rev-parse", "HEAD"), "--questions", q());
        assertEquals(2, ran.exit(), ran.out());
        assertTrue(ran.out().contains("not a main you read"), ran.out());
    }

    @Test
    void r08QuestionsWithNoReadAreRefused() throws IOException, InterruptedException {
        Path a = r.stream();
        assertEquals(2, r.edit(a, "--questions", q()).exit());
        assertEquals(0, r.lands());
    }

    @Test
    void r09NoEditIsRefused() throws IOException, InterruptedException {
        Path a = r.stream();
        Ran ran = r.edit(a);
        assertEquals(2, ran.exit(), ran.out());
        assertTrue(ran.out().contains("no edit"), ran.out());
    }

    @Test
    void r10AMessageThatDoesNotNameTheItemAloneIsRefused() throws IOException, InterruptedException {
        Path a = r.stream();
        assertEquals(2, r.record(a, "backlog/a.md", r.message(), "--history", h()).exit());
        assertEquals(2, r.record(a, "backlog/a.md", r.message("backlog/a.md", "backlog/b.md"), "--history", h()).exit());
        assertEquals(0, r.lands());
    }

    @Test
    void r11AnItemNeverOnMainTakesOnlyWhole() throws IOException, InterruptedException {
        Path a = r.stream("claude/a", null);
        Ran ran = r.edit(a, "--status", "ready");
        assertEquals(2, ran.exit(), ran.out());
        assertTrue(ran.out().contains("lands with its code, or --whole"), ran.out());
    }

    @Test
    void r12AnItemNeverOnMainIsQueuedWhole() throws IOException, InterruptedException {
        Path a = r.stream("claude/a", null);
        Ran ran = r.edit(a, "--whole", r.file("whole.md", ITEM));
        assertEquals(0, ran.exit(), ran.out());
        assertEquals(ITEM, r.landed(1));
        r.nothingLeft(a);
    }

    @Test
    void r13AnItemDeletedFromMainIsNotPutBackWhole() throws IOException, InterruptedException {
        Path a = r.stream();
        r.mainMoves("backlog/a.md", null, null);
        assertEquals(2, r.edit(a, "--whole", r.file("whole.md", ITEM)).exit());
        assertEquals(0, r.lands());
    }

    @Test
    void r14AnItemOnMainIsNotReplacedWhole() throws IOException, InterruptedException {
        Path a = r.stream();
        assertEquals(2, r.edit(a, "--whole", r.file("whole.md", ITEM)).exit());
        assertEquals(0, r.lands());
    }

    @Test
    void r15AnItemUnfitToHandOverIsCommitShsSeven() throws IOException, InterruptedException {
        Path a = r.stream("claude/a", ITEM.replace("status: in-progress\nstream: claude/a\n", "status: ready\n"));
        Ran ran = r.edit(a, "--status", "in-progress");
        assertEquals(7, ran.exit(), ran.out());
        assertEquals(0, r.lands());
        r.nothingLeft(a);
    }

    @Test
    void r16ALandThatFailsIsItsExitAndLeavesNothing() throws IOException, InterruptedException {
        Path a = r.stream();
        r.env.put("LAND_EXIT", "6");
        assertEquals(6, r.edit(a, "--history", h()).exit());
        r.nothingLeft(a);
    }

    @Test
    void r17AFetchThatFailsIsSixAndMakesNothing() throws IOException, InterruptedException {
        Path a = r.stream();
        r.git(a, "remote", "set-url", "origin", ScratchRepo.slash(dir.resolve("nowhere.git")));
        assertEquals(6, r.edit(a, "--history", h()).exit());
        assertEquals(0, r.lands());
        r.nothingLeft(a);
    }

    @Test
    void r18ADetachedHeadRecords() throws IOException, InterruptedException {
        Path a = r.stream();
        r.git(a, "checkout", "-q", "--detach");
        Ran ran = r.edit(a, "--history", h());
        assertEquals(0, ran.exit(), ran.out());
        assertEquals(ITEM + "- asked\n", r.landed(1));
    }

    @Test
    void r19ARelativeMessagePathIsTheCallers() throws IOException, InterruptedException {
        Path a = r.stream();
        Files.writeString(dir.resolve("rel.txt"), "Relative\n\nBacklog-Item: backlog/a.md\n");
        Ran ran = r.record(a, "backlog/a.md", "../rel.txt", "--history", h());
        assertEquals(0, ran.exit(), ran.out());
        assertTrue(r.calls().getFirst().endsWith("rel.txt --detach"), r.calls().toString());
    }

    @Test
    void r20TheCallersOwnEditOfTheItemIsNeitherReadNorTouched() throws IOException, InterruptedException {
        Path a = r.stream();
        write(a, ITEM + "- mine, uncommitted\n");
        Ran ran = r.edit(a, "--history", h());
        assertEquals(0, ran.exit(), ran.out());
        assertEquals(ITEM + "- asked\n", r.landed(1));
        assertEquals(ITEM + "- mine, uncommitted\n", read(a));
    }

    @Test
    void r21ShowSaysTheMainItReadThenMainsCopy() throws IOException, InterruptedException {
        Path a = r.stream();
        r.mainMoves(ITEM + "- theirs\n");
        Ran ran = r.show(a);
        assertEquals(0, ran.exit(), ran.out());
        String main = r.git(a, "ls-remote", "origin", "refs/heads/main").split("\\s")[0];
        assertEquals("read " + main + "\n" + ITEM + "- theirs\n", ran.out());
    }

    @Test
    void r22NeitherShowNorARecordMovesOriginMain() throws IOException, InterruptedException {
        Path a = r.stream();
        String before = r.git(a, "rev-parse", "refs/remotes/origin/main");
        r.mainMoves(ITEM + "- theirs\n");
        String read = r.shown(a);
        assertEquals(0, r.edit(a, "--read", read, "--history", h()).exit());
        assertEquals(before, r.git(a, "rev-parse", "refs/remotes/origin/main"));
    }

    @Test
    void r23AStatusOrStreamOfNoFormIsRefused() throws IOException, InterruptedException {
        Path a = r.stream();
        assertEquals(2, r.edit(a, "--status", "done").exit());
        assertEquals(2, r.edit(a, "--stream", "a b").exit());
        assertEquals(0, r.lands());
    }

    @Test
    void r24AStreamThatNeverEditedTheItemRebasesCleanOntoItsRecord() throws IOException, InterruptedException {
        Path a = r.stream();
        r.git(a, "commit", "-q", "-am", "code");
        assertEquals(0, r1(a, r.shown(a)).exit());
        r.lands(1);
        r.git(a, "fetch", "-q", "origin");
        Ran rebased = r.sh(a, "git", "rebase", "-q", "origin/main");
        assertEquals(0, rebased.exit(), rebased.out());
        assertEquals(ASKED, read(a));
    }
}
