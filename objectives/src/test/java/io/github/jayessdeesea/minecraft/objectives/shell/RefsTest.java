package io.github.jayessdeesea.minecraft.objectives.shell;

import io.github.jayessdeesea.minecraft.objectives.ItemPath;
import io.github.jayessdeesea.minecraft.objectives.Kind;
import io.github.jayessdeesea.minecraft.objectives.Start;
import io.github.jayessdeesea.minecraft.objectives.Started;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A start's ref, made once: a commit on the base's tree with {@code Dispatch-Kind:} and {@code Dispatch-Item:} trailers
 * and the clock's time as its committer date, under the namespace given ({@code refs/dispatch-shadow/} in shadow), by
 * {@code update-ref} against the zero oid - a second create of the same key is refused and leaves the first.
 */
class RefsTest {

    private static final Instant AT = Instant.parse("2026-11-30T12:34:56Z");

    @TempDir
    Path dir;

    private static Start start(String base, String key, Kind kind, String... slugs) {
        return new Start("refs/dispatch/" + key, kind, java.util.Arrays.stream(slugs).map(ItemPath::new).toList(), AT,
                null, null, base);
    }

    @Test
    void aStartsRefCarriesItsKindItemsAndTheClocksTime() {
        Scratch s = new Scratch(dir);
        String base = s.commit(Instant.parse("2026-11-29T00:00:00Z"), "x.txt", "x\n");
        Git git = new Git(s.repo, s.env, Duration.ofSeconds(60));
        Refs refs = new Refs(git, Refs.SHADOW);
        assertTrue(refs.create(start(base, "landing/e1", Kind.TRIAGE_FIX, "a", "b"), AT));
        assertEquals(List.of(new Started("refs/dispatch/landing/e1", AT, Kind.TRIAGE_FIX,
                List.of(new ItemPath("a"), new ItemPath("b")))), refs.started());
        String made = s.git("rev-parse", "refs/dispatch-shadow/landing/e1");
        assertEquals(s.git("rev-parse", base + "^{tree}"), s.git("rev-parse", made + "^{tree}"));
        assertEquals(String.valueOf(AT.getEpochSecond()), s.git("log", "-1", "--format=%ct", made));
        assertTrue(s.git("log", "-1", "--format=%B", made).contains("Dispatch-Kind: TRIAGE_FIX\nDispatch-Item: backlog/a.md\n"
                + "Dispatch-Item: backlog/b.md"), s.git("log", "-1", "--format=%B", made));
        assertFalse(s.git("for-each-ref", "refs/dispatch/").contains("refs/dispatch/"), "shadow writes no real key");
    }

    @Test
    void aSecondCreateOfTheSameKeyIsRefusedAndLeavesTheFirst() {
        Scratch s = new Scratch(dir);
        String base = s.commit(Instant.parse("2026-11-29T00:00:00Z"), "x.txt", "x\n");
        Refs refs = new Refs(new Git(s.repo, s.env, Duration.ofSeconds(60)), Refs.SHADOW);
        assertTrue(refs.create(start(base, "rework/a/abcdef012345", Kind.DESIGN, "a"), AT));
        String first = s.git("rev-parse", "refs/dispatch-shadow/rework/a/abcdef012345");
        assertFalse(refs.create(start(base, "rework/a/abcdef012345", Kind.REBASE, "a"), AT.plusSeconds(60)));
        assertEquals(first, s.git("rev-parse", "refs/dispatch-shadow/rework/a/abcdef012345"));
        assertEquals(1, refs.started().size());
        assertEquals(Kind.DESIGN, refs.started().getFirst().kind());
    }

    @Test
    void aStartOutsideTheDispatchKeysIsRefused() {
        Scratch s = new Scratch(dir);
        String base = s.commit(Instant.parse("2026-11-29T00:00:00Z"), "x.txt", "x\n");
        Refs refs = new Refs(new Git(s.repo, s.env, Duration.ofSeconds(60)), Refs.SHADOW);
        Start elsewhere = new Start("refs/heads/main", Kind.DESIGN, List.of(new ItemPath("a")), AT, null, null, base);
        assertThrows(IllegalArgumentException.class, () -> refs.create(elsewhere, AT));
    }

    @Test
    void aRefWithNoKindIsLoud() {
        Scratch s = new Scratch(dir);
        String base = s.commit(Instant.parse("2026-11-29T00:00:00Z"), "x.txt", "x\n");
        s.git("update-ref", "refs/dispatch-shadow/landing/hand-made", base);
        Refs refs = new Refs(new Git(s.repo, s.env, Duration.ofSeconds(60)), Refs.SHADOW);
        IllegalStateException e = assertThrows(IllegalStateException.class, refs::started);
        assertTrue(e.getMessage().contains("hand-made"), e.getMessage());
    }
}
