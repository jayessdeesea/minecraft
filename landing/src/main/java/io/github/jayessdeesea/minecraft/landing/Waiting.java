package io.github.jayessdeesea.minecraft.landing;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * What a waiter says of its entry, from three sources each with its one writer: the journal (state, attempts, faults,
 * back-off, halt), the progress file (the verify running) and the queue's refs (who is ahead). A line is said when its
 * key changes and every {@code feedback.seconds} otherwise; the key is the state, the attempt, the module, the newest
 * fault, the number ahead and the quiet and last-looked warnings - no counts, percents or ages - so progress reads as
 * counts moving and a small output age, a stuck verify as a growing quiet, a dead integrator as a growing last look,
 * and a queue not started as a journal growing old.
 */
public final class Waiting {

    /** Past this the integrator's last look is said: it may be gone. */
    static final Duration LOOKED = Duration.ofMinutes(1);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm'Z'").withZone(ZoneOffset.UTC);
    private static final Set<FaultKind> ENDED = Set.of(FaultKind.VERIFY_STALLED, FaultKind.VERIFY_TIMEOUT);

    private Waiting() {
    }

    /** A line and what about it is a change: {@code key}, the text without its counts and ages. */
    public record Said(String key, String text) {
    }

    /**
     * The entry's line. {@code next} and {@code ahead} - the integrator's next step and the requests older than this
     * one - are read only while it is queued; {@code progress} is the running verify's, whoever's it is, and is said of
     * this entry only if its batch holds it, of the ones ahead only if its batch holds one of {@code ahead}. The time
     * this one has to wait counts the batches ahead of its own, of {@code max} at most each: the running one's time
     * left, then a whole verify for each batch the rest ahead fill, and one for its own.
     */
    public static Said line(EntryId id, EntryState state, List<JournalRecord> journal, Optional<VerifyProgress> progress,
                            Optional<Step> next, List<EntryId> ahead, int max, Instant now) {
        if (state.settled()) {
            return new Said("settled", id + " settled: " + state);
        }
        if (Entries.pushed(id, journal)) {
            return new Said("verified", id + " verified; being pushed");
        }
        Optional<JournalRecord.Fault> fault = newestFault(id, journal);
        if (fault.isPresent()) {
            JournalRecord.Fault f = fault.get();
            return new Said("fault " + f.kind() + " " + f.at(), id + " [Fault] " + f.kind() + ": " + f.detail() + strikes(id, f,
                    journal));
        }
        Optional<VerifyProgress> mine = progress.filter(p -> p.of(id));
        if (state instanceof EntryState.Verifying v) {
            if (mine.isEmpty()) {
                Instant since = journal.stream().filter(r -> r instanceof JournalRecord.Attempt && Entries.about(r, id))
                        .map(JournalRecord::at).reduce((a, b) -> b).orElseThrow();
                return new Said("attempt " + v.attempts(), id + " attempt " + v.attempts() + " since " + CLOCK.format(since)
                        + "; no verify running yet");
            }
            return verifying(id, v.attempts(), mine.get(), confirming(mine.get(), journal), now);
        }
        String queued = id + " queued " + Span.of(Duration.between(id.submitted(), now));
        if (next.orElse(null) instanceof Step.Halt h) {
            return new Said("queued halted", queued + "; the queue is halted: " + h.reason());
        }
        if (next.orElse(null) instanceof Step.Idle idle && idle.until().isPresent()) {
            String after = journal.stream().filter(r -> r instanceof JournalRecord.Fault f
                            && f.kind().blame() == FaultKind.Blame.INTEGRATOR).map(r -> (JournalRecord.Fault) r)
                    .reduce((a, b) -> b).map(f -> " after " + f.kind() + ": " + f.detail()).orElse("");
            return new Said("queued backing off", queued + "; the integrator backs off until "
                    + CLOCK.format(idle.until().get()) + after);
        }
        if (!ahead.isEmpty()) {
            String text = queued + ", " + ahead.size() + " ahead";
            String key = "queued " + ahead.size() + " ahead";
            // only a verify of a batch holding an entry ahead is the one ahead: a file of any other is no one's
            Optional<VerifyProgress> theirs = progress.filter(p -> p.members().stream().anyMatch(ahead::contains));
            if (theirs.isPresent()) {
                VerifyProgress p = theirs.get();
                Duration looked = Duration.between(p.at(), now);
                boolean lookedSaid = looked.compareTo(LOOKED) > 0;
                long rest = ahead.stream().filter(a -> !p.of(a)).count();
                long batches = rest / max + 1;
                key += " " + p.maven().where() + (lookedSaid ? " unlooked" : "");
                text += ": " + String.join(", ", p.members().stream().map(EntryId::value).toList()) + " verifying "
                        + Span.of(Duration.between(p.started(), now)) + ", " + p.estimate()
                        .map(e -> e.words() + " - " + p.maven().where() + "; this one about "
                                + Span.about(e.left().plus(e.expected().multipliedBy(batches))))
                        .orElse(p.maven().words())
                        + (lookedSaid ? unlooked(looked) : "");
            }
            return new Said(key, text);
        }
        String last = journal.isEmpty() ? "the journal is empty"
                : "the journal's last line is " + Span.of(Duration.between(journal.getLast().at(), now)) + " old";
        return new Said("queued next", queued + "; next to be attempted; " + last);
    }

    private static Said verifying(EntryId id, int attempts, VerifyProgress p, Optional<Integer> confirming, Instant now) {
        Duration quiet = Duration.between(p.lastGrew(), now);
        Duration looked = Duration.between(p.at(), now);
        boolean quietSaid = quiet.compareTo(p.stall().dividedBy(2)) > 0;
        boolean lookedSaid = looked.compareTo(LOOKED) > 0;
        String where = p.estimate().map(e -> e.words() + " - " + p.maven().where() + ", " + p.maven().classesDone() + " of "
                        + e.classes() + " test classes" + (p.maven().classesFailing() > 0 ? ", " + p.maven().classesFailing()
                        + " failing" : ""))
                .orElse(p.maven().words() + " " + VerifyEstimate.NONE);
        // a member of a batch of more than one says which, and where in it: its culprit search probes prefixes
        String batch = p.members().size() > 1 ? p.batch().map(b -> ", batch " + b).orElse("") + ", "
                + (p.members().indexOf(id) + 1) + " of " + p.members().size() : "";
        String confirm = confirming.map(n -> ", confirming a red on " + n + (n == 1 ? " class" : " classes")).orElse("");
        String text = id + " verifying, attempt " + attempts + batch + confirm + ", "
                + Span.of(Duration.between(p.started(), now))
                + ": " + where
                + "; last output " + Span.of(quiet) + " ago"
                + (quietSaid ? "; quiet " + Span.of(quiet) + " - ended at " + Span.of(p.stall()) : "")
                + (lookedSaid ? unlooked(looked) : "");
        return new Said("verifying " + attempts + (confirming.isPresent() ? " confirming" : "") + " " + p.maven().where()
                + (quietSaid ? " quiet" : "")
                + (lookedSaid ? " unlooked" : ""), text);
    }

    /**
     * The classes the running verify reruns, when it is its batch's flake confirm: the last probe of its candidate on
     * named tests, that candidate its batch's tip - no bisect probes the tip.
     */
    private static Optional<Integer> confirming(VerifyProgress p, List<JournalRecord> journal) {
        Optional<Sha> tip = journal.stream()
                .filter(r -> r instanceof JournalRecord.Batch b && p.batch().equals(Optional.of(b.batch())))
                .map(r -> ((JournalRecord.Batch) r).members().getLast().candidate()).reduce((a, b) -> b);
        return journal.stream().filter(r -> r instanceof JournalRecord.Probe).map(r -> (JournalRecord.Probe) r)
                .reduce((a, b) -> b).filter(probe -> probe.scope() == Scope.TESTS && probe.candidate().equals(p.candidate())
                        && tip.equals(Optional.of(p.candidate()))).map(probe -> probe.tests().size());
    }

    /** A verify's integrator not looking for over a minute: it may be gone, and the task starts another. */
    private static String unlooked(Duration looked) {
        return "; the integrator last looked " + Span.of(looked) + " ago - it may be gone; the task starts one within 5m";
    }

    /**
     * The last record said of the entry, if it is a fault: a fault since its last attempt, the newest thing said of it -
     * its own, or one of a batch it was stacked in that names no entry. A probe of one of its candidates after such a
     * fault is the batch taken up again past it, so the fault is no longer the newest.
     */
    private static Optional<JournalRecord.Fault> newestFault(EntryId id, List<JournalRecord> journal) {
        java.util.Set<BatchId> batches = Entries.batchesOf(id, journal);
        java.util.Set<Sha> candidates = new java.util.HashSet<>();
        JournalRecord last = null;
        for (JournalRecord r : journal) {
            if (r instanceof JournalRecord.Batch b && batches.contains(b.batch())) {
                b.members().forEach(m -> candidates.add(m.candidate()));
            }
            if (Entries.said(r, id, batches) || r instanceof JournalRecord.Probe p && candidates.contains(p.candidate())) {
                last = r;
            }
        }
        return last instanceof JournalRecord.Fault f ? Optional.of(f) : Optional.empty();
    }

    /**
     * "; 1 of 2" for an ended verify, "; 1 of 3" for main moving under the push; the integrator's own count no strike,
     * nor a batch's that names no entry.
     */
    private static String strikes(EntryId id, JournalRecord.Fault f, List<JournalRecord> journal) {
        if (f.entry().isEmpty()) {
            return "";
        }
        if (ENDED.contains(f.kind())) {
            return "; " + (Entries.faults(id, FaultKind.VERIFY_STALLED, journal) + Entries.faults(id, FaultKind.VERIFY_TIMEOUT,
                    journal)) + " of " + Integrator.MOST_ENDED_VERIFIES;
        }
        if (f.kind() == FaultKind.OUTSIDE_PUSH) {
            return "; " + Entries.faults(id, f.kind(), journal) + " of " + Integrator.MOST_MAIN_MOVES;
        }
        return "";
    }

    /** Said when nothing has been, when the key changed, or once {@code every} has gone since the last. */
    public static boolean due(Optional<Said> last, Instant lastAt, Said now, Instant at, Duration every) {
        return last.isEmpty() || !last.get().key().equals(now.key()) || !at.isBefore(lastAt.plus(every));
    }
}
