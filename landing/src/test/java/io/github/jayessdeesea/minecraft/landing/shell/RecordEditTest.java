package io.github.jayessdeesea.minecraft.landing.shell;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * tools/ops/record-edit.awk, record.sh's pure core alone: main's copy of an item, the copy read and the named edits in,
 * the new copy or a refusal out (backlog/objective-lifecycle.md, commit 5b; DEVELOPMENT.md, record.sh). A status or a
 * stream replaces its front-matter line; History entries are appended, one main holds - whitespace aside - skipped;
 * Questions and a Notes subsection are replaced only while main's still match the copy read, else 8.
 */
class RecordEditTest {

    private static final Path AWK = RecordRepo.OPS.resolve("record-edit.awk");

    /** An item with each section the edits touch: Questions, Notes holding a design, History last. */
    private static final String ITEM = "---\nstatus: proposed\n---\n\n# A\n\n## Questions\n1. Which? `answer:`\n\n"
            + "## Notes\nSome notes.\n\n### Design: x\nold design\n\n## History\n- one\n- two\n";

    @TempDir
    Path dir;

    record Out(int exit, String out, String err) {
    }

    /**
     * The awk on {@code main}, the copy read {@code read} (absent when null), and {@code edits} as name, value pairs:
     * STATUS and STREAM as values, HISTORY, QUESTIONS and NOTES as the text of a file (QUESTIONS setting QSET),
     * NOTES_HEADING as a value.
     */
    private Out against(String main, String read, String... edits) throws IOException, InterruptedException {
        Path m = dir.resolve("main.md");
        Path r = dir.resolve("read.md");
        Files.writeString(m, main);
        Map<String, String> env = new HashMap<>();
        if (read == null) {
            env.put("READ_ABSENT", "1");
        } else {
            Files.writeString(r, read);
        }
        env.put("READ", ScratchRepo.slash(r));
        for (int i = 0; i < edits.length; i += 2) {
            String name = edits[i];
            String value = edits[i + 1];
            if (List.of("HISTORY", "QUESTIONS", "NOTES").contains(name)) {
                Path f = dir.resolve(name.toLowerCase() + ".txt");
                Files.writeString(f, value);
                value = ScratchRepo.slash(f);
            }
            if (name.equals("QUESTIONS")) {
                env.put("QSET", "1");
            }
            env.put(name, value);
        }
        ProcessBuilder builder = new ProcessBuilder("sh", "-c", "exec awk -f \"$1\" \"$2\"", "sh", ScratchRepo.slash(AWK),
                ScratchRepo.slash(m)).directory(dir.toFile());
        builder.environment().keySet().removeAll(List.of("STATUS", "STREAM", "HISTORY", "QUESTIONS", "QSET", "NOTES",
                "NOTES_HEADING", "READ", "READ_ABSENT"));
        builder.environment().putAll(env);
        Process p = builder.start();
        p.getOutputStream().close();
        CompletableFuture<byte[]> err = CompletableFuture.supplyAsync(() -> {
            try {
                return p.getErrorStream().readAllBytes();
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(p.waitFor(60, TimeUnit.SECONDS));
        return new Out(p.exitValue(), out, new String(err.join(), StandardCharsets.UTF_8));
    }

    private Out edit(String main, String... edits) throws IOException, InterruptedException {
        return against(main, main, edits);
    }

    private static void applied(Out out, String expected) {
        assertEquals(0, out.exit(), out.err());
        assertEquals(expected, out.out());
    }

    private static void refused(Out out, int exit, String says) {
        assertEquals(exit, out.exit(), out.out() + out.err());
        assertEquals("", out.out(), "nothing written when refused");
        assertTrue(out.err().contains(says), "no '" + says + "' in: " + out.err());
    }

    // ---- front matter ----

    @Test
    void e01AStatusReplacesItsLine() throws IOException, InterruptedException {
        applied(edit(ITEM, "STATUS", "in-progress"), ITEM.replace("status: proposed", "status: in-progress"));
    }

    @Test
    void e02AStatusLineIsReplacedWholeItsCommentGone() throws IOException, InterruptedException {
        String main = ITEM.replace("status: proposed", "status: proposed   # note");
        applied(edit(main, "STATUS", "ready"), ITEM.replace("status: proposed", "status: ready"));
    }

    @Test
    void e03AStreamAbsentIsAddedLastBeforeTheClosingLine() throws IOException, InterruptedException {
        applied(edit(ITEM, "STREAM", "claude/b"), ITEM.replace("status: proposed\n---", "status: proposed\nstream: claude/b\n---"));
    }

    @Test
    void e04AKeyTwiceInTheFrontMatterIsRefused() throws IOException, InterruptedException {
        refused(edit(ITEM.replace("status: proposed\n", "status: proposed\nstatus: ready\n"), "STATUS", "ready"), 2, "status");
    }

    @Test
    void e05NoFrontMatterIsRefused() throws IOException, InterruptedException {
        refused(edit(ITEM.substring("---\nstatus: proposed\n---\n".length()), "STATUS", "ready"), 2, "no front matter");
        refused(edit("---\nstatus: proposed\n\n# A\n", "STATUS", "ready"), 2, "no front matter");
    }

    @Test
    void e06AStatusLineInTheBodyIsLeftAlone() throws IOException, InterruptedException {
        String main = ITEM.replace("Some notes.", "status: x");
        applied(edit(main, "STATUS", "ready"), main.replace("status: proposed", "status: ready"));
    }

    @Test
    void e07AStatusAlreadySoChangesNothing() throws IOException, InterruptedException {
        String main = ITEM.replace("status: proposed", "status: landed");
        applied(edit(main, "STATUS", "landed"), main);
    }

    @Test
    void e31AStatusWithNoSpaceBeforeItsCommentIsReplacedWhole() throws IOException, InterruptedException {
        applied(edit(ITEM.replace("status: proposed", "status: ready#x"), "STATUS", "rework"),
                ITEM.replace("status: proposed", "status: rework"));
    }

    // ---- History ----

    @Test
    void e08AnEntryIsAppendedAfterTheLast() throws IOException, InterruptedException {
        applied(edit(ITEM, "HISTORY", "- three\n"), ITEM + "- three\n");
    }

    @Test
    void e09AnEntryMainHoldsIsSkipped() throws IOException, InterruptedException {
        applied(edit(ITEM, "HISTORY", "- two\n"), ITEM);
    }

    @Test
    void e10AnEntryMainHoldsWrappedOrSpacedOtherwiseIsSkipped() throws IOException, InterruptedException {
        String main = ITEM + "- a  long\n  entry here\n";
        applied(edit(main, "HISTORY", "- a long entry\n  here\n"), main);
        applied(edit(main, "HISTORY", "- a long entry here\n"), main);
    }

    @Test
    void e11OnlyTheEntriesMainLacksAreAppendedInFileOrder() throws IOException, InterruptedException {
        applied(edit(ITEM, "HISTORY", "- two\n\n- three\n- four\n"), ITEM + "- three\n- four\n");
    }

    @Test
    void e12AnEntryOfSeveralLinesIsAppendedWhole() throws IOException, InterruptedException {
        applied(edit(ITEM, "HISTORY", "- three\n  more\n  and more\n"), ITEM + "- three\n  more\n  and more\n");
    }

    @Test
    void e13AnEntryGoesAtTheEndOfHistoryBeforeTheNextSection() throws IOException, InterruptedException {
        String main = ITEM + "\n## Other\nx\n";
        applied(edit(main, "HISTORY", "- three\n"), ITEM + "- three\n\n## Other\nx\n");
    }

    @Test
    void e14NoHistoryOneIsAddedAtTheEnd() throws IOException, InterruptedException {
        String main = "---\nstatus: proposed\n---\n\n# A\n";
        applied(edit(main, "HISTORY", "- e\n"), main + "\n## History\n- e\n");
    }

    @Test
    void e15AHistoryFileLineNeitherEntryNorContinuationIsRefused() throws IOException, InterruptedException {
        refused(edit(ITEM, "HISTORY", "- e\nstray\n"), 2, "stray");
    }

    @Test
    void e16AHistoryHeadingInAFenceIsNoHistory() throws IOException, InterruptedException {
        String main = ITEM.replace("Some notes.\n", "Some notes.\n```\n## History\n- fake\n```\n~~~~\n## History\n```\n~~~~\n");
        applied(edit(main, "HISTORY", "- fake\n"), main + "- fake\n");
    }

    @Test
    void e17TwoHistoriesAreRefused() throws IOException, InterruptedException {
        refused(edit(ITEM + "\n## History\n- again\n", "HISTORY", "- three\n"), 2, "History");
    }

    // ---- Questions ----

    @Test
    void e18QuestionsUnchangedSinceReadAreReplaced() throws IOException, InterruptedException {
        applied(edit(ITEM, "QUESTIONS", "2. Other? `answer:`\n"), ITEM.replace("1. Which?", "2. Other?"));
    }

    @Test
    void e19QuestionsChangedOnMainSinceReadAreEight() throws IOException, InterruptedException {
        String main = ITEM.replace("`answer:`", "`answer:` yes");
        Out out = against(main, ITEM, "QUESTIONS", "2. Other? `answer:`\n");
        refused(out, 8, "Questions");
        assertTrue(out.err().contains("-1. Which? `answer:`\n") && out.err().contains("+1. Which? `answer:` yes\n"), out.err());
    }

    @Test
    void e20QuestionsAlreadyAsTheFileChangeNothing() throws IOException, InterruptedException {
        String main = ITEM.replace("1. Which?", "2. Other?");
        applied(against(main, ITEM, "QUESTIONS", "2. Other? `answer:`\n"), main);
    }

    @Test
    void e21AnEmptyQuestionsFileRemovesTheSection() throws IOException, InterruptedException {
        applied(edit(ITEM, "QUESTIONS", ""), ITEM.replace("## Questions\n1. Which? `answer:`\n\n", ""));
    }

    @Test
    void e22QuestionsAbsentBothSidesGoBeforeHistory() throws IOException, InterruptedException {
        String main = ITEM.replace("## Questions\n1. Which? `answer:`\n\n", "");
        applied(edit(main, "QUESTIONS", "1. New? `answer:`\n"),
                main.replace("## History\n", "## Questions\n1. New? `answer:`\n\n## History\n"));
    }

    @Test
    void e23QuestionsOnMainAbsentAtReadAreEight() throws IOException, InterruptedException {
        refused(against(ITEM, ITEM.replace("## Questions\n1. Which? `answer:`\n\n", ""), "QUESTIONS", "1. New? `answer:`\n"),
                8, "Questions");
    }

    @Test
    void e24QuestionsDifferingOnlyInLineEndsAndTrailingSpaceAreReplaced() throws IOException, InterruptedException {
        String main = ITEM.replace("## Questions\n1. Which? `answer:`\n\n", "## Questions\r\n1. Which? `answer:`  \r\n\r\n");
        applied(against(main, ITEM, "QUESTIONS", "2. Other? `answer:`\n"),
                main.replace("1. Which? `answer:`  \r\n", "2. Other? `answer:`\n"));
    }

    // ---- Notes ----

    @Test
    void e25ANotesSubsectionAbsentBothSidesIsAppendedToNotes() throws IOException, InterruptedException {
        applied(edit(ITEM, "NOTES_HEADING", "### Design: y", "NOTES", "D\n"),
                ITEM.replace("old design\n", "old design\n\n### Design: y\nD\n"));
    }

    @Test
    void e26ANotesSubsectionUnchangedSinceReadIsReplaced() throws IOException, InterruptedException {
        applied(edit(ITEM, "NOTES_HEADING", "### Design: x", "NOTES", "D\n"), ITEM.replace("old design\n", "D\n"));
    }

    @Test
    void e27ANotesSubsectionChangedOnMainSinceReadIsEight() throws IOException, InterruptedException {
        refused(against(ITEM.replace("old design", "their design"), ITEM, "NOTES_HEADING", "### Design: x", "NOTES", "D\n"),
                8, "### Design: x");
    }

    @Test
    void e28AFencedSubsectionHeadingIsNotTheSubsection() throws IOException, InterruptedException {
        String main = ITEM.replace("Some notes.\n", "Some notes.\n\n### Other\n```\n### Design: x\nfenced\n```\n");
        applied(edit(main, "NOTES_HEADING", "### Design: x", "NOTES", "D\n"), main.replace("old design\n", "D\n"));
    }

    @Test
    void e29NoNotesSectionOneIsMadeBeforeQuestions() throws IOException, InterruptedException {
        String main = ITEM.replace("## Notes\nSome notes.\n\n### Design: x\nold design\n\n", "");
        applied(edit(main, "NOTES_HEADING", "### Design: x", "NOTES", "D\n"),
                main.replace("## Questions\n", "## Notes\n\n### Design: x\nD\n\n## Questions\n"));
    }

    @Test
    void e29bNoNotesNorQuestionsTheNotesGoBeforeHistory() throws IOException, InterruptedException {
        String main = "---\nstatus: proposed\n---\n\n# A\n\n## History\n- one\n";
        applied(edit(main, "NOTES_HEADING", "### Design: x", "NOTES", "D\n"),
                main.replace("## History\n", "## Notes\n\n### Design: x\nD\n\n## History\n"));
    }

    @Test
    void e29cNoSectionsAtAllTheNotesGoAtTheEnd() throws IOException, InterruptedException {
        String main = "---\nstatus: proposed\n---\n\n# A\n";
        applied(edit(main, "NOTES_HEADING", "### Design: x", "NOTES", "D\n"), main + "\n## Notes\n\n### Design: x\nD\n");
    }

    /** Notes made where Questions are made too: the Notes first, then the Questions, then History. */
    @Test
    void e29dNotesAndQuestionsBothMadeKeepTheirOrder() throws IOException, InterruptedException {
        String main = "---\nstatus: proposed\n---\n\n# A\n\n## History\n- one\n";
        applied(edit(main, "QUESTIONS", "1. New? `answer:`\n", "NOTES_HEADING", "### Design: x", "NOTES", "D\n"),
                main.replace("## History\n", "## Notes\n\n### Design: x\nD\n\n## Questions\n1. New? `answer:`\n\n## History\n"));
    }

    // ---- review round 1 ----

    @Test
    void e32AMainWithNoFinalNewlineHoldingEveryEditComesBackAsItWas() throws IOException, InterruptedException {
        String main = ITEM.substring(0, ITEM.length() - 1);
        applied(edit(main, "HISTORY", "- two\n"), main);
    }

    @Test
    void e33ACrlfStatusLineAlreadyTheValueIsLeftAlone() throws IOException, InterruptedException {
        String main = ITEM.replace("status: proposed\n", "status: ready\r\n");
        applied(edit(main, "STATUS", "ready"), main);
    }

    /** One file naming an entry twice appends it once. */
    @Test
    void e34AnEntryTwiceInTheFileIsAppendedOnce() throws IOException, InterruptedException {
        applied(edit(ITEM, "HISTORY", "- three\n- three\n"), ITEM + "- three\n");
    }

    /** status: and stream: are unguarded: set as given over whatever main holds, whatever was read. */
    @Test
    void e35AStatusIsSetOverMainsWhateverWasRead() throws IOException, InterruptedException {
        String main = ITEM.replace("status: proposed", "status: blocked");
        applied(against(main, ITEM.replace("status: proposed", "status: ready"), "STATUS", "in-progress"),
                ITEM.replace("status: proposed", "status: in-progress"));
    }

    // ---- together ----

    @Test
    void e30EveryEditTogetherIsEachAppliedOnce() throws IOException, InterruptedException {
        applied(edit(ITEM, "STATUS", "needs-decision", "STREAM", "claude/b", "HISTORY", "- three\n", "QUESTIONS",
                        "2. Next? `answer:`\n", "NOTES_HEADING", "### Design: x", "NOTES", "new\n"),
                "---\nstatus: needs-decision\nstream: claude/b\n---\n\n# A\n\n## Questions\n2. Next? `answer:`\n\n"
                        + "## Notes\nSome notes.\n\n### Design: x\nnew\n\n## History\n- one\n- two\n- three\n");
    }
}
