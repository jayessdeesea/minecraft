package io.github.jayessdeesea.minecraft.objectives;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * An item as the dispatcher reads it (backlog/README.md, "Item format"): its front matter's {@code status:} and
 * {@code stream:}, and under {@code ## Questions} each item of the first ordered list - its number, its
 * {@code returns-to:} and whether its {@code answer:} is written. Never throws: an item it can't read has no status and
 * says why.
 */
class ItemReaderTest {

    private static final ItemPath A = new ItemPath("a");
    private final ItemReader reader = new ItemReader();

    @Test
    void anItemInTheLifecycleForm() {
        ItemView v = reader.read(A, """
                ---
                status: needs-decision
                priority: P1
                stream: claude/recursing-solomon-408615
                depends-on: [other-slug]
                ---

                # Title

                ## Why
                1. not a question

                ## Questions
                1. **The seam.** (a) or (b). Recommendation: (a).
                   `returns-to: build`. `answer:` "Defaults" (operator, 2026-11-30: the recommendations)
                2. Which holds. `returns-to: design`. `answer:`
                3. No stage named. `answer:` yes

                ## History
                1. not a question either
                """);
        assertEquals(new ItemView(A, Status.NEEDS_DECISION, "claude/recursing-solomon-408615", List.of(
                new Question(1, ReturnsTo.BUILD, true), new Question(2, ReturnsTo.DESIGN, false),
                new Question(3, null, true)), null), v);
    }

    /** test-suite-shape's form: an unbackticked {@code answer:} with nothing after it is open. */
    @Test
    void anUnbacktickedEmptyAnswerIsOpen() {
        ItemView v = reader.read(A, """
                ---
                status: ready
                ---
                ## Questions
                1. Should the verify run the map's check? Recommendation: the verify.
                   `returns-to: build`. answer:
                """);
        assertEquals(List.of(new Question(1, ReturnsTo.BUILD, false)), v.questions());
    }

    @Test
    void anAnswerInsideItsCodeSpanIsWritten() {
        ItemView v = reader.read(A, front("ready") + "## Questions\n1. Which? `returns-to: triage` `answer: (b)`\n");
        assertEquals(List.of(new Question(1, ReturnsTo.TRIAGE, true)), v.questions());
    }

    /** The template's {@code returns-to: triage | design | build} names no one stage. */
    @Test
    void theTemplatesReturnsToIsNone() {
        ItemView v = reader.read(A, front("ready") + "## Questions\n1. q - `returns-to: triage | design | build`, "
                + "`answer:`\n");
        assertEquals(List.of(new Question(1, null, false)), v.questions());
    }

    @Test
    void numbersFollowTheListsStart() {
        ItemView v = reader.read(A, front("ready") + "## Questions\n3. one `answer:`\n4. two `answer:` no\n");
        assertEquals(List.of(new Question(3, null, false), new Question(4, null, true)), v.questions());
    }

    /** Review R4: prose between two questions breaks the list; both lists are Questions, a bullet list none. */
    @Test
    void everyOrderedListUnderQuestions() {
        ItemView v = reader.read(A, front("ready") + "## Questions\nSome prose.\n\n- a bullet `answer:` x\n\n"
                + "1. first `answer:`\n\nMore prose.\n\n2. second list `answer:` yes\n\n## History\n1. no\n");
        assertEquals(List.of(new Question(1, null, false), new Question(2, null, true)), v.questions());
    }

    /** Review R3: an answer of nothing but empty quotes is open. */
    @ParameterizedTest
    @ValueSource(strings = {"`answer:` \"\"", "`answer:` ''", "answer: \"\"  "})
    void emptyQuotesAreNoAnswer(String answer) {
        ItemView v = reader.read(A, front("needs-decision") + "## Questions\n1. q `returns-to: design` " + answer + "\n");
        assertEquals(List.of(new Question(1, ReturnsTo.DESIGN, false)), v.questions());
    }

    /** Review R2: backlog/README.md's template, copied as an item, reads its one Question open. */
    @Test
    void theReadmesTemplateReadsOpen() throws java.io.IOException {
        String readme = java.nio.file.Files.readString(java.nio.file.Path.of("../backlog/README.md"));
        int from = readme.indexOf("```markdown\n") + "```markdown\n".length();
        String template = readme.substring(from, readme.indexOf("\n```", from) + 1);
        ItemView v = reader.read(A, template);
        assertEquals(Status.PROPOSED, v.status(), String.valueOf(v.unreadable()));
        assertEquals(List.of(new Question(1, null, false)), v.questions());
    }

    @Test
    void aQuestionsHeadingNotAtLevelTwoIsNone() {
        assertEquals(List.of(), reader.read(A, front("ready") + "### Questions\n1. q `answer:`\n").questions());
        assertEquals(List.of(), reader.read(A, front("ready") + "## Why\n1. q `answer:`\n").questions());
    }

    @Test
    void theFrontMattersCommentAndEmptyStream() {
        ItemView v = reader.read(A, "---\nstatus: proposed        # proposed | ready\nstream: ~\n---\n# T\n");
        assertEquals(new ItemView(A, Status.PROPOSED, null, List.of(), null), v);
        assertNull(reader.read(A, "---\nstatus: in-progress\nstream:\n---\n").stream());
    }

    @Test
    void windowsLineEndingsReadAsUnix() {
        ItemView v = reader.read(A, "---\r\nstatus: in-progress\r\nstream: claude/x\r\n---\r\n## Questions\r\n"
                + "1. q `returns-to: design` `answer:`\r\n");
        assertEquals(new ItemView(A, Status.IN_PROGRESS, "claude/x", List.of(new Question(1, ReturnsTo.DESIGN, false)),
                null), v);
    }

    /** Front matter is the lines after a first line {@code ---} up to the next, as commit.sh bounds it. */
    @ParameterizedTest
    @ValueSource(strings = {
            "# no front matter\nstatus: ready\n",
            "\n---\nstatus: ready\n---\n",
            "---\nstatus: ready\n",
            "---\nstatus: ready\nstatus: landed\n---\n",
            "---\nstatus: [ready\n---\n",
            "---\nstatus: done\n---\n",
            "---\nstatus: ready#x\n---\n",
            "---\n- status\n- ready\n---\n",
            "---\nstatus: [ready]\n---\n",
            "---\npriority: P1\n---\n",
            "---\n---\n",
            "---\nstatus: in-progress\nstream: [a, b]\n---\n"})
    void anUnreadableItemHasNoStatusAndSaysWhy(String text) {
        ItemView v = reader.read(A, text);
        assertNull(v.status(), text);
        assertNotNull(v.unreadable(), text);
        assertEquals(List.of(), v.questions(), text);
    }

    @Test
    void anItemWithNoQuestionsHasNone() {
        assertEquals(new ItemView(A, Status.LANDED, "claude/x", List.of(), null),
                reader.read(A, "---\nstatus: landed\nstream: claude/x\n---\n# T\n## Why\nx\n"));
    }

    private static String front(String status) {
        return "---\nstatus: " + status + "\n---\n";
    }
}
