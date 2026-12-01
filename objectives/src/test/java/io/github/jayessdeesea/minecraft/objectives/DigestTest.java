package io.github.jayessdeesea.minecraft.objectives;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The digest a pass writes (backlog/objective-lifecycle.md, commit 5): the halt; the starts due, oldest first, each with
 * its age and, but the next, why it is held; what is said; the questions waiting, each with its age.
 */
class DigestTest {

    private static final Instant NOW = Instant.parse("2026-11-30T12:00:00Z");
    private static final String MAIN = "0".repeat(39) + "1";

    private static ItemPath path(String slug) {
        return new ItemPath(slug);
    }

    private static Start start(String key, Kind kind, String slug, Duration ago) {
        return new Start("refs/dispatch/" + key, kind, List.of(path(slug)), NOW.minus(ago), null, null, MAIN);
    }

    private static Queue queue(String halted) {
        return new Queue(NOW, MAIN, halted, List.of());
    }

    private static ItemFacts waiting(String slug, Duration ago) {
        return new ItemFacts(path(slug), new ItemView(path(slug), Status.NEEDS_DECISION, null,
                List.of(new Question(1, ReturnsTo.BUILD, false)), null), true, null, null, null, NOW.minus(ago), null, false,
                null);
    }

    @Test
    void aQuietPassSaysNothingIsDue() {
        String digest = Digest.text(new Dispatch(List.of(), null, List.of(), List.of()), queue(null), List.of(), NOW);
        assertTrue(digest.contains(NOW.toString()) && digest.contains(MAIN), digest);
        assertTrue(digest.contains("Starts due") && digest.contains("none"), digest);
        assertFalse(digest.contains("HALTED"), digest);
    }

    @Test
    void theStartsAreOldestFirstWithTheirAgeTheNextMarked() {
        Start older = start("landing/x", Kind.TRIAGE_FIX, "a", Duration.ofMinutes(125));
        Start newer = start("rework/b/abcdef012345", Kind.DESIGN, "b", Duration.ofDays(1).plusHours(3));
        Dispatch d = new Dispatch(List.of(newer, older), older, List.of(), List.of());
        String digest = Digest.text(d, queue(null), List.of(), NOW);
        assertTrue(digest.indexOf("refs/dispatch/rework/b") < digest.indexOf("refs/dispatch/landing/x"), digest);
        assertTrue(digest.contains("next: TRIAGE_FIX backlog/a.md"), digest);
        assertTrue(digest.contains("(2h05m)"), digest);
        assertTrue(digest.contains("(1d03h)"), digest);
        assertTrue(digest.contains("held: one start a pass, behind refs/dispatch/landing/x"), digest);
    }

    @Test
    void aHaltedQueueIsSaidFirstAndHoldsEveryStart() {
        Start s = start("landing/x", Kind.REBASE, "a", Duration.ofMinutes(5));
        String digest = Digest.text(new Dispatch(List.of(s), null, List.of(new Said(Saying.HALTED, "queue",
                "the queue is halted (verify broken): nothing starts")), List.of()), queue("verify broken"), List.of(), NOW);
        assertTrue(digest.contains("HALTED: verify broken"), digest);
        assertTrue(digest.indexOf("HALTED") < digest.indexOf("Starts due"), digest);
        assertTrue(digest.contains("held: the queue is halted"), digest);
    }

    @Test
    void aQuestionWaitingHoldsAllButAnAnswersStartAndIsListedWithItsAge() {
        Start design = start("rework/b/abcdef012345", Kind.DESIGN, "b", Duration.ofHours(1));
        Start answer = start("answer/c/1234567890ab", Kind.RETURNS_TO_BUILD, "c", Duration.ofMinutes(30));
        Dispatch d = new Dispatch(List.of(design, answer), answer, List.of(), List.of(path("q")));
        String digest = Digest.text(d, queue(null), List.of(waiting("q", Duration.ofHours(50))), NOW);
        assertTrue(digest.contains("held: a question waits (backlog/q.md)"), digest);
        assertTrue(digest.contains("next: RETURNS_TO_BUILD backlog/c.md"), digest);
        assertTrue(digest.contains("Questions waiting"), digest);
        assertTrue(digest.contains("backlog/q.md") && digest.contains("(2d02h)"), digest);
    }

    @Test
    void everySaidLineIsInTheDigestAnswerTakenUpAmongThem() {
        List<Said> said = List.of(new Said(Saying.ANSWER_TAKEN_UP, "refs/dispatch/answer/a/1234567890ab",
                "[backlog/a.md] set back to needs-decision since its answer was taken up"),
                new Said(Saying.STALE, "backlog/b.md", "backlog/b.md's stream claude/b unmoved: stale"));
        String digest = Digest.text(new Dispatch(List.of(), null, said, List.of()), queue(null), List.of(), NOW);
        assertTrue(digest.contains("[ANSWER_TAKEN_UP] [backlog/a.md] set back to needs-decision"), digest);
        assertTrue(digest.contains("[STALE] backlog/b.md's stream claude/b unmoved: stale"), digest);
    }

    @Test
    void aSaidLineAcrossLinesIsOneBullet() {
        Said parser = new Said(Saying.ITEM_UNREADABLE, "backlog/a.md", "backlog/a.md can't be read: mapping values\n in"
                + " 'reader', line 3:\n   ^\n");
        String digest = Digest.text(new Dispatch(List.of(), null, List.of(parser), List.of()), queue(null), List.of(), NOW);
        assertTrue(digest.contains("- [ITEM_UNREADABLE] backlog/a.md can't be read: mapping values in 'reader', line 3: ^\n"),
                digest);
    }

    @Test
    void aQuestionWaitingWithNoFactsIsRefused() {
        Dispatch d = new Dispatch(List.of(), null, List.of(), List.of(path("q")));
        assertThrows(IllegalArgumentException.class, () -> Digest.text(d, queue(null), List.of(), NOW));
    }

    @Test
    void ageIsDaysHoursOrHoursMinutes() {
        assertEquals("0h00m", Digest.age(Duration.ZERO));
        assertEquals("0h59m", Digest.age(Duration.ofSeconds(3599)));
        assertEquals("23h59m", Digest.age(Duration.ofMinutes(23 * 60 + 59)));
        assertEquals("1d00h", Digest.age(Duration.ofDays(1)));
        assertEquals("-0h05m", Digest.age(Duration.ofMinutes(-5)));
    }

    @Test
    void aSaidLinesKeyIsWhatItsSubjectAndItsLine() {
        assertEquals("STALE backlog/b.md stale", Digest.key(new Said(Saying.STALE, "backlog/b.md", "stale")));
    }
}
