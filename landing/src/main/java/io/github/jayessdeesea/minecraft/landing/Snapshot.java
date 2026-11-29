package io.github.jayessdeesea.minecraft.landing;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * What the integrator has seen, after a fetch, to choose its next step by: the journal in the order written, where
 * entries landed on main, the request refs ({@code refs/queue/<id>}), the withdrawal refs
 * ({@code refs/queue-withdraw/<id>}), the time, the paths each queued request changes on its base - which say
 * which go alone or need no verify - and main's tip, which says whether a batch left open is still on its base. A
 * waiter's snapshot has no paths: it reads only a halt or a back-off from the step, which no path changes.
 */
public record Snapshot(List<JournalRecord> journal, Landings landed, Set<EntryId> queued, Set<EntryId> withdrawals,
                       Instant now, Map<EntryId, Set<String>> changed, Optional<Sha> main) {

    public Snapshot {
        if (landed == null || now == null || main == null) {
            throw new IllegalArgumentException("a snapshot with no landings, no time or no word on main");
        }
        journal = List.copyOf(journal);
        queued = Set.copyOf(queued);
        withdrawals = Set.copyOf(withdrawals);
        changed = Map.copyOf(changed);
    }

    /** With no word on main's tip: one that meets a batch left open to resume refuses it ({@link Integrator#next}). */
    public Snapshot(List<JournalRecord> journal, Landings landed, Set<EntryId> queued, Set<EntryId> withdrawals,
                    Instant now, Map<EntryId, Set<String>> changed) {
        this(journal, landed, queued, withdrawals, now, changed, Optional.empty());
    }

    /** With no paths gathered. */
    public Snapshot(List<JournalRecord> journal, Landings landed, Set<EntryId> queued, Set<EntryId> withdrawals,
                    Instant now) {
        this(journal, landed, queued, withdrawals, now, Map.of());
    }
}
