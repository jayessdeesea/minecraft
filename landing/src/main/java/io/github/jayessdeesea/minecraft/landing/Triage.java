package io.github.jayessdeesea.minecraft.landing;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * What a failure hands over, the decisions of it (backlog/landing-batches.md, "What a failure hands over"): where a
 * probe's log is kept and which batches' logs are, when a culprit's {@code refs/landing/failed/<id>} goes, and the
 * audit's notes of the last day - each flake, each batch of more than one with no verdict, each culprit charged whose
 * waiter is gone. None is a fault: they are for the watch that reads them, and the audit's exit ignores them.
 */
public final class Triage {

    /** How long a culprit's candidate is kept once no item it names is on main, from its {@code Failed}. */
    public static final Duration KEEP_FAILED = Duration.ofDays(14);
    /** How many batches' probe logs are kept: the last formed. */
    public static final int KEPT_BATCHES = 10;
    /** How far back the audit's notes look. */
    public static final Duration NOTED = Duration.ofHours(24);
    /** What starts every note, for a watch to find them by. */
    public static final String MARK = "[Triage] ";

    private Triage() {
    }

    /** The name of the {@code n}th probe of its batch's kept log, 1 first: {@code <n>-<scope>.log}. */
    public static String logName(int n, Scope scope) {
        return n + "-" + scope.word() + ".log";
    }

    /** The batches whose probe logs are kept: the last {@link #KEPT_BATCHES} formed, in journal order. */
    public static List<BatchId> keptBatches(List<JournalRecord> journal) {
        List<BatchId> formed = journal.stream().filter(r -> r instanceof JournalRecord.Batch)
                .map(r -> ((JournalRecord.Batch) r).batch()).toList();
        return formed.subList(Math.max(0, formed.size() - KEPT_BATCHES), formed.size());
    }

    /**
     * Whether a culprit's ref goes now: kept while main holds an item its commit's {@code Backlog-Item} trailer names
     * ({@code itemOnMain}), else until {@link #KEEP_FAILED} past {@code since} - its entry's last {@code Failed}, or,
     * with none in the journal (compacted, or the run dead before the charge), its candidate's committer date.
     */
    public static boolean failedRefGoes(Instant since, boolean itemOnMain, Instant now) {
        return !itemOnMain && !now.isBefore(since.plus(KEEP_FAILED));
    }

    /** The {@code at} of {@code id}'s last {@code Failed}, if it has one. */
    public static Optional<Instant> failedAt(EntryId id, List<JournalRecord> journal) {
        return journal.stream().filter(r -> r instanceof JournalRecord.Failed f && f.id().equals(id))
                .map(JournalRecord::at).reduce((first, second) -> second);
    }

    /** A culprit charged on a probe: its {@code Failed} and the batch it was charged in. */
    public record Charged(JournalRecord.Failed failed, BatchId batch) {
    }

    /** Every culprit charged on a probe since {@code since}, oldest first: a BUILD_FAILED in a batch's own records. */
    public static List<Charged> charged(List<JournalRecord> journal, Instant since) {
        List<Charged> charged = new ArrayList<>();
        for (BatchLog batch : Batches.of(journal)) {
            if (batch.id().isEmpty()) {
                continue;
            }
            batch.records().stream().filter(r -> r instanceof JournalRecord.Failed f && f.reason() == FailReason.BUILD_FAILED
                    && !f.at().isBefore(since)).forEach(r -> charged.add(new Charged((JournalRecord.Failed) r,
                    batch.id().get())));
        }
        return charged;
    }

    /**
     * The audit's notes of the {@link #NOTED} before {@code now}, oldest first, one line each, {@code gone} saying of a
     * charged culprit whether no waiter heard it:
     * <ul>
     * <li>{@code [Triage] <at> flake: batch <b>, <candidate> red whole, passed on [<tests>]}</li>
     * <li>{@code [Triage] <at> no verdict: batch <b> of <n>: <the fault's first line>}</li>
     * <li>{@code [Triage] <at> waiter gone: <id> charged in batch <b>, landing state <id>}</li>
     * </ul>
     * A batch with no verdict is {@link #noVerdict}'s; a batch of one so ended is its entry's strikes and tries, as
     * before batches.
     */
    public static List<String> notes(List<JournalRecord> journal, Instant now, Predicate<EntryId> gone) {
        Instant since = now.minus(NOTED);
        List<Noted> noted = new ArrayList<>();
        for (BatchLog batch : Batches.of(journal)) {
            if (batch.id().isEmpty()) {
                continue;
            }
            BatchId id = batch.id().get();
            for (JournalRecord r : batch.records()) {
                if (r.at().isBefore(since)) {
                    continue;
                }
                if (r instanceof JournalRecord.Flake f) {
                    noted.add(new Noted(f.at(), "flake: batch " + id + ", " + f.candidate() + " red whole, passed on "
                            + f.tests()));
                }
            }
            noVerdict(batch).filter(f -> !f.at().isBefore(since)).ifPresent(f -> noted.add(new Noted(f.at(),
                    "no verdict: batch " + id + " of " + batch.size() + ": " + f.detail().lines().findFirst().orElse(""))));
        }
        for (Charged c : charged(journal, since)) {
            if (gone.test(c.failed().id())) {
                noted.add(new Noted(c.failed().at(), "waiter gone: " + c.failed().id() + " charged in batch " + c.batch()
                        + ", landing state " + c.failed().id()));
            }
        }
        return noted.stream().sorted(Comparator.comparing(Noted::at)).map(n -> MARK + n.at() + " " + n.text()).toList();
    }

    /**
     * The fault that ended a batch of more than one with no verdict, if one did: one naming the batch of an entry's
     * kind - its no verdict, a stall or the cap - but main moving under its push, which is no probe's.
     */
    public static Optional<JournalRecord.Fault> noVerdict(BatchLog batch) {
        return batch.size() < 2 ? Optional.empty() : batch.records().stream()
                .filter(r -> r instanceof JournalRecord.Fault f && f.inBatch().equals(batch.id())
                        && f.kind().blame() == FaultKind.Blame.ENTRY && f.kind() != FaultKind.OUTSIDE_PUSH)
                .map(r -> (JournalRecord.Fault) r).findFirst();
    }

    private record Noted(Instant at, String text) {
    }
}
