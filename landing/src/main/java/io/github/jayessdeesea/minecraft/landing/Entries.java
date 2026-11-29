package io.github.jayessdeesea.minecraft.landing;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** An entry's state, folded from the journal and where entries landed; the counts the caps are measured by. */
public final class Entries {

    private Entries() {
    }

    /**
     * A {@code Landing-Id} trailer on main wins over everything; then the first record that settles the entry; then
     * its attempts, if any; else it is queued.
     */
    public static EntryState state(EntryId id, List<JournalRecord> journal, Landings landed) {
        var sha = landed.of(id);
        if (sha.isPresent()) {
            return new EntryState.Landed(sha.get());
        }
        int attempts = 0;
        for (JournalRecord record : journal) {
            if (!about(record, id)) {
                continue;
            }
            switch (record) {
                case JournalRecord.Failed f -> {
                    return new EntryState.Failed(f.reason());
                }
                case JournalRecord.Bounced b -> {
                    return new EntryState.Bounced(b.reason());
                }
                case JournalRecord.Withdrawn w -> {
                    return new EntryState.Withdrawn();
                }
                case JournalRecord.Attempt a -> attempts++;
                default -> {
                }
            }
        }
        return attempts == 0 ? new EntryState.Queued() : new EntryState.Verifying(attempts);
    }

    /**
     * The tries at the entry, for the five-attempt cap: its Attempts, less each Attempt an integrator's fault about the
     * entry ended before its next Attempt. An entry is charged only for what is its own: a crash (an Attempt with
     * nothing after it) and its own faults count; the integrator's faults are bounded by the halt, not here. An Attempt
     * in a batch of more than one is no try: what such a batch comes to charges its culprit alone, and one with no
     * verdict sends its members alone. A batch of one is the entry alone, as an Attempt in no batch is, and counts as
     * one always did, but for a flake at its candidate, which is no one's; so does an Attempt naming a batch the journal
     * never formed, not known to be in more than one.
     */
    static int tries(EntryId id, List<JournalRecord> journal) {
        int tries = 0;
        boolean open = false;
        Sha tried = null;
        Map<BatchId, Integer> sizes = new HashMap<>();
        for (JournalRecord record : journal) {
            if (record instanceof JournalRecord.Batch b) {
                sizes.put(b.batch(), b.members().size());
            }
            if (open && record instanceof JournalRecord.Flake f && f.candidate().equals(tried)) {
                // a flake is no one's: the try it ended is taken back
                tries--;
                open = false;
            }
            if (!about(record, id)) {
                continue;
            }
            if (record instanceof JournalRecord.Attempt a) {
                boolean shared = a.inBatch().map(b -> sizes.getOrDefault(b, 1) > 1).orElse(false);
                tries += shared ? 0 : 1;
                open = !shared;
                tried = a.candidate();
            } else if (record instanceof JournalRecord.Fault f) {
                if (open && f.kind().blame() == FaultKind.Blame.INTEGRATOR) {
                    tries--;
                }
                open = false;
            }
        }
        return tries;
    }

    /**
     * Whether the entry's last Attempt was verified - so its push may have gone - and the entry is not settled: a
     * waiter then looks at main for itself, since the integrator's fetch may be what failed.
     */
    public static boolean pushed(EntryId id, List<JournalRecord> journal) {
        boolean verified = false;
        for (JournalRecord record : journal) {
            if (!about(record, id)) {
                continue;
            }
            if (record.settles()) {
                return false;
            }
            if (record instanceof JournalRecord.Attempt) {
                verified = false;
            } else if (record instanceof JournalRecord.Verified) {
                verified = true;
            }
        }
        return verified;
    }

    /** The faults of {@code kind} against entry {@code id}. */
    static int faults(EntryId id, FaultKind kind, List<JournalRecord> journal) {
        int n = 0;
        for (JournalRecord record : journal) {
            if (record instanceof JournalRecord.Fault f && f.kind() == kind && about(f, id)) {
                n++;
            }
        }
        return n;
    }

    /** The last fault of one of {@code kinds} against entry {@code id}, if any. */
    static java.util.Optional<JournalRecord.Fault> lastFault(EntryId id, java.util.Set<FaultKind> kinds,
                                                             List<JournalRecord> journal) {
        JournalRecord.Fault last = null;
        for (JournalRecord record : journal) {
            if (record instanceof JournalRecord.Fault f && kinds.contains(f.kind()) && about(f, id)) {
                last = f;
            }
        }
        return java.util.Optional.ofNullable(last);
    }

    static boolean about(JournalRecord record, EntryId id) {
        return record.entry().filter(id::equals).isPresent();
    }

    /**
     * Whether {@code record} is said of entry {@code id}: about it, or a fault naming no entry in one of
     * {@code batches}, the batches of more than one it was stacked in - no strike of its, but what became of its try.
     */
    static boolean said(JournalRecord record, EntryId id, java.util.Set<BatchId> batches) {
        return about(record, id) || record instanceof JournalRecord.Fault f && f.entry().isEmpty()
                && f.inBatch().filter(batches::contains).isPresent();
    }

    /** The batches entry {@code id} was stacked in, by their headers. */
    static java.util.Set<BatchId> batchesOf(EntryId id, List<JournalRecord> journal) {
        java.util.Set<BatchId> batches = new java.util.HashSet<>();
        for (JournalRecord record : journal) {
            if (record instanceof JournalRecord.Batch b && b.members().stream().anyMatch(m -> m.id().equals(id))) {
                batches.add(b.batch());
            }
        }
        return batches;
    }

    /** The faults said of entry {@code id} ({@link #said}), in journal order: its own, and its batches' that name none. */
    public static List<JournalRecord.Fault> faultsSaid(EntryId id, List<JournalRecord> journal) {
        java.util.Set<BatchId> batches = batchesOf(id, journal);
        return journal.stream().filter(r -> r instanceof JournalRecord.Fault && said(r, id, batches))
                .map(r -> (JournalRecord.Fault) r).toList();
    }
}
