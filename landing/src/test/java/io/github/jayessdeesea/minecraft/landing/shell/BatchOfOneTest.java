package io.github.jayessdeesea.minecraft.landing.shell;

import io.github.jayessdeesea.minecraft.landing.BatchId;
import io.github.jayessdeesea.minecraft.landing.FailReason;
import io.github.jayessdeesea.minecraft.landing.FaultKind;
import io.github.jayessdeesea.minecraft.landing.JournalRecord;
import io.github.jayessdeesea.minecraft.landing.Scope;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every entry goes through the batch path as a batch of one at {@code batch.max=1} (backlog/landing-batches.md, commit
 * 5), its red naming no class, so the confirm reruns nothing (ConfirmShellTest's): its journal is {@code Batch}, the {@code Attempt} naming it, the {@code Probe}
 * of the whole suite and its {@code Probed}, then the {@code Verified} naming it and the push - and its outcome, exit,
 * strikes and tries are what they were alone. {@code refs/landing/batch/<batch>} is set at forming and gone when the next
 * forms.
 */
@Tag("slow")
class BatchOfOneTest {

    @TempDir
    Path dir;

    /** The journal's record types after the cutover, in order. */
    private static List<String> types(ScratchRepo s) {
        return s.journal().stream().skip(1).map(r -> r.getClass().getSimpleName()).toList();
    }

    private static <T extends JournalRecord> T only(ScratchRepo s, Class<T> type) {
        List<T> found = s.journal().stream().filter(type::isInstance).map(type::cast).toList();
        assertEquals(1, found.size(), type.getSimpleName() + " in " + s.journal());
        return found.getFirst();
    }

    private static List<String> batchRefs(ScratchRepo s) {
        return s.git(s.a).ok("for-each-ref", "--format=%(refname) %(objectname)", "refs/landing/batch").lines().toList();
    }

    @Test
    void aLandingIsABatchOfOneProbedWholeThenVerifiedAndPushed() {
        ScratchRepo s = new ScratchRepo(dir, 501);
        s.write(s.a.resolve("x"), "1\nA\n3\n");
        assertEquals(0, s.land(s.a, "A edits x", s.inline()), s.printed());
        assertEquals(List.of("SeenMain", "Batch", "Attempt", "Probe", "Probed", "Verified", "SeenMain"), types(s));
        JournalRecord.Batch batch = only(s, JournalRecord.Batch.class);
        JournalRecord.Attempt attempt = only(s, JournalRecord.Attempt.class);
        JournalRecord.Probe probe = only(s, JournalRecord.Probe.class);
        JournalRecord.Verified verified = only(s, JournalRecord.Verified.class);
        assertEquals(s.init, batch.base());
        assertEquals(1, batch.members().size());
        assertEquals(attempt.id(), batch.members().getFirst().id());
        assertEquals(attempt.candidate(), batch.members().getFirst().candidate());
        assertEquals(batch.batch(), attempt.batch());
        assertEquals(new JournalRecord.Probe(probe.run(), probe.at(), attempt.candidate(), Scope.WHOLE, List.of()), probe);
        assertTrue(only(s, JournalRecord.Probed.class).passed());
        assertEquals(batch.batch(), verified.batch());
        assertEquals(attempt.candidate(), verified.candidate());
        assertEquals(s.mainTip(), verified.candidate());
        assertEquals(List.of("refs/landing/batch/" + batch.batch() + " " + attempt.candidate()), batchRefs(s));
        assertEquals(0, s.audit(), s.printed());
    }

    @Test
    void aRedProbeOfABatchOfOneIsChargedAtOnce() {
        ScratchRepo s = new ScratchRepo(dir, 502);
        s.write(s.a.resolve("fail"), "\n");
        s.git(s.a).ok("add", "fail");
        assertEquals(1, s.land(s.a, "A breaks it", s.inline()), s.printed());
        assertEquals(List.of("SeenMain", "Batch", "Attempt", "Probe", "Probed", "Failed"), types(s));
        JournalRecord.Probed probed = only(s, JournalRecord.Probed.class);
        assertEquals(false, probed.passed());
        assertEquals(FailReason.BUILD_FAILED, only(s, JournalRecord.Failed.class).reason());
        // today's detail for an entry alone: the red log's last ten ERROR and BUILD lines
        assertEquals("[INFO] BUILD FAILURE", only(s, JournalRecord.Failed.class).detail());
        assertEquals(List.of("init"), s.subjects());
        assertEquals(List.of(), s.requestRefs());
        assertEquals(0, s.audit(), s.printed());
    }

    @Test
    void aBatchOfOneExemptMemberLandsWithNoProbe() {
        ScratchRepo s = new ScratchRepo(dir, 503);
        s.verify = "echo '[INFO] BUILD FAILURE' > \"$VERIFY_LOG\"; exit 1";
        s.write(s.a.resolve("docs/a.md"), "a\n");
        s.git(s.a).ok("add", "docs/a.md");
        assertEquals(0, s.land(s.a, "A writes docs", s.inline()), s.printed());
        assertEquals(List.of("SeenMain", "Batch", "Attempt", "Verified", "SeenMain"), types(s));
        JournalRecord.Batch batch = only(s, JournalRecord.Batch.class);
        assertEquals(Optional.of("no verify: 1 path, none built, run or tested"),
                batch.members().getFirst().exemption());
        JournalRecord.Verified verified = only(s, JournalRecord.Verified.class);
        assertEquals(batch.batch(), verified.batch());
        assertEquals("no verify: 1 path, none built, run or tested", verified.exempt());
        assertEquals(0, s.audit(), s.printed());
    }

    /** A bounce is the entry's own on main: no batch is formed for it. */
    @Test
    void aBounceFormsNoBatch() {
        ScratchRepo s = new ScratchRepo(dir, 504);
        s.write(s.a.resolve("x"), "1\nA\n3\n");
        assertEquals(0, s.land(s.a, "A edits x", s.inline()), s.printed());
        s.write(s.b.resolve("x"), "1\nB\n3\n");
        assertEquals(3, s.land(s.b, "B edits x", s.inline()), s.printed());
        assertEquals(1, s.journal().stream().filter(r -> r instanceof JournalRecord.Batch).count(), s.printed());
        assertEquals(0, s.audit(), s.printed());
    }

    /** The next batch formed deletes the last one's ref: at most the last batch has one. */
    @Test
    void theNextBatchDeletesTheLastOnesRef() {
        ScratchRepo s = new ScratchRepo(dir, 505);
        s.write(s.a.resolve("x"), "1\nA\n3\n");
        assertEquals(0, s.land(s.a, "A edits x", s.inline()), s.printed());
        s.git(s.b).ok("pull", "-q", "--rebase", "origin", "main");
        s.write(s.b.resolve("y"), "yb\n");
        assertEquals(0, s.land(s.b, "B edits y", s.inline()), s.printed());
        List<BatchId> batches = s.journal().stream().filter(r -> r instanceof JournalRecord.Batch)
                .map(r -> ((JournalRecord.Batch) r).batch()).toList();
        assertEquals(2, batches.size(), s.printed());
        assertEquals(List.of("refs/landing/batch/" + batches.getLast() + " " + s.mainTip()), batchRefs(s));
        assertEquals(0, s.audit(), s.printed());
    }

    /** A fault from the header on carries the batch, and, in a batch of one, its entry, so its tries fold as alone. */
    @Test
    void aProbesFaultNamesTheBatchAndItsEntry() {
        ScratchRepo s = new ScratchRepo(dir, 506);
        s.verify = "exit 0";
        s.write(s.a.resolve("x"), "1\nN\n3\n");
        assertEquals(5, s.queue(s.a, "A edits x"));
        String id = s.lastQueued();
        s.integrate();
        JournalRecord.Batch batch = only(s, JournalRecord.Batch.class);
        JournalRecord.Fault fault = s.journal().stream().filter(r -> r instanceof JournalRecord.Fault f
                && f.kind() == FaultKind.VERIFY_NO_RESULT).map(r -> (JournalRecord.Fault) r).findFirst().orElseThrow();
        assertEquals(Optional.of(id), fault.entry().map(e -> e.value()), s.printed());
        assertEquals(batch.batch(), fault.batch(), s.printed());
    }

    /** The catch-all: a ref deletion failing after the charge is REPO, about the entry and naming its batch. */
    @Test
    void aRepoFaultAfterTheChargeNamesTheBatch() {
        ScratchRepo s = new ScratchRepo(dir, 507);
        s.write(s.a.resolve("fail"), "\n");
        s.git(s.a).ok("add", "fail");
        assertEquals(5, s.queue(s.a, "A breaks it"));
        String id = s.lastQueued();
        Path fake = s.root.resolve("git.sh");
        s.write(fake, "if [ \"$1\" = update-ref ] && [ \"$2\" = -d ]; then exit 1; fi\nexec git \"$@\"\n");
        s.gitProgram = List.of("sh", fake.toString());
        assertEquals(6, s.integrate(), s.printed());
        JournalRecord.Batch batch = only(s, JournalRecord.Batch.class);
        assertTrue(s.journal().stream().anyMatch(r -> r instanceof JournalRecord.Fault f && f.kind() == FaultKind.REPO
                && f.entry().map(e -> e.value().equals(id)).orElse(false) && batch.batch().equals(f.batch())),
                s.printed());
    }

    /** A second attempt after a probe's fault forms a batch of its own: the entry's tries are two, as alone. */
    @Test
    void anAttemptAfterAProbesFaultIsABatchOfItsOwn() {
        ScratchRepo s = new ScratchRepo(dir, 508);
        s.verify = "exit 0";
        s.write(s.a.resolve("x"), "1\nN\n3\n");
        assertEquals(5, s.queue(s.a, "A edits x"));
        String id = s.lastQueued();
        s.integrate();
        s.verify = ScratchRepo.VERIFY;
        s.clock.advance(java.time.Duration.ofMinutes(6));
        assertEquals(0, s.integrate(), s.printed());
        assertEquals(0, s.run(s.a, Poke.NONE, "state", id), s.printed());
        assertEquals(2, s.journal().stream().filter(r -> r instanceof JournalRecord.Batch).count(), s.printed());
        assertEquals(2, s.journal().stream().filter(r -> r instanceof JournalRecord.Attempt).count(), s.printed());
        assertEquals(0, s.audit(), s.printed());
    }

    /**
     * A rename and an edit on main, and another edit of the same line under the old name: the member's own conflict with
     * main, bounced as alone, with no batch formed - whatever the stack, which for a batch of one is main. An edit of
     * the old name that meets nothing merges clean, git following the rename.
     */
    @Test
    void aRenameModifyConflictWithMainBounces() {
        ScratchRepo s = new ScratchRepo(dir, 511);
        s.git(s.a).ok("mv", "x", "z");
        s.write(s.a.resolve("z"), "1\nA\n3\n");
        assertEquals(0, s.land(s.a, "A moves x to z and edits it", s.inline()), s.printed());
        s.write(s.b.resolve("x"), "1\nB\n3\n");
        assertEquals(3, s.land(s.b, "B edits x", s.inline()), s.printed());
        assertTrue(s.printed().contains("bounced: CONFLICT"), s.printed());
        assertEquals(1, s.journal().stream().filter(r -> r instanceof JournalRecord.Batch).count(), s.printed());
        assertEquals(0, s.audit(), s.printed());
    }

    /** The whole-suite probe asks the verify for its scope by name: one that runs only on "whole" lands. */
    @Test
    void theWholeProbeNamesItsScope() {
        ScratchRepo s = new ScratchRepo(dir, 509);
        s.verify = "[ \"$VERIFY_SCOPE\" = whole ] || exit 3; echo '[INFO] BUILD SUCCESS' > \"$VERIFY_LOG\"";
        s.write(s.a.resolve("x"), "1\nW\n3\n");
        assertEquals(0, s.land(s.a, "A edits x", s.inline()), s.printed());
    }

    /** A misused scope exits 2 saying why in the log, and the fault carries the line, not only "no BUILD line". */
    @Test
    void aMisusedScopesLineIsInItsFault() {
        ScratchRepo s = new ScratchRepo(dir, 510);
        s.verify = "echo 'verify.sh: VERIFY_SCOPE=bogus is not a scope (whole, build or tests)' > \"$VERIFY_LOG\"; exit 2";
        s.write(s.a.resolve("x"), "1\nM\n3\n");
        assertEquals(5, s.queue(s.a, "A edits x"));
        s.integrate();
        assertTrue(s.journal().stream().anyMatch(r -> r instanceof JournalRecord.Fault f && f.kind() == FaultKind.VERIFY_NO_RESULT
                && f.detail().contains("verify.sh: VERIFY_SCOPE=bogus is not a scope")), s.printed());
    }
}
