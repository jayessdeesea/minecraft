package io.github.jayessdeesea.minecraft.landing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Every batch in the journal, oldest first, each with the records that are its own. None is "the current batch": a
 * caller that wants the open one says which. A batch's records are:
 * <ul>
 * <li>its {@code Batch} header and every record that names it, wherever it stands;</li>
 * <li>the probes, answers and flakes after its header and before the next batch's - they name a candidate, not a
 * batch, and run only in the batch last formed;</li>
 * <li>a member's {@code Failed} or {@code Withdrawn} while it is the batch last formed: the charge and a withdrawal mid
 * search. A member's bounce or a fault in no batch is the next forming's, and a {@code Held} always is.</li>
 * </ul>
 * An Attempt written before batches - one in no batch - is a batch of one: its entry alone on the Attempt's parent,
 * with every record about the entry until the next batch, as the journal held them before there were batches.
 */
public final class Batches {

    private Batches() {
    }

    public static List<BatchLog> of(List<JournalRecord> journal) {
        List<Building> logs = new ArrayList<>();
        Map<BatchId, Building> named = new HashMap<>();
        Building last = null;
        for (JournalRecord record : journal) {
            switch (record) {
                case JournalRecord.Batch b -> {
                    last = new Building(Optional.of(b.batch()), b.base(), b.members());
                    logs.add(last);
                    named.put(b.batch(), last);
                    last.records.add(b);
                }
                case JournalRecord.Attempt a when a.batch() == null -> {
                    last = new Building(Optional.empty(), a.parent(),
                            List.of(new Member(a.id(), a.candidate(), a.parent(), null)));
                    logs.add(last);
                    last.records.add(a);
                }
                case JournalRecord.Held h -> {
                }
                default -> {
                    Building owner = record.inBatch().isPresent() ? named.get(record.inBatch().get()) : owner(record, last);
                    if (owner != null) {
                        owner.records.add(record);
                    }
                }
            }
        }
        return logs.stream().map(Building::log).toList();
    }

    /** The batch last formed, when a record naming none is its own; else null. */
    private static Building owner(JournalRecord record, Building last) {
        if (last == null) {
            return null;
        }
        boolean member = record.entry().filter(last::has).isPresent();
        if (last.id.isEmpty()) {
            return member ? last : null;
        }
        return switch (record) {
            case JournalRecord.Probe p -> last;
            case JournalRecord.Probed p -> last;
            case JournalRecord.Flake f -> last;
            case JournalRecord.Failed f when member -> last;
            case JournalRecord.Withdrawn w when member -> last;
            default -> null;
        };
    }

    private static final class Building {
        final Optional<BatchId> id;
        final Sha base;
        final List<Member> members;
        final List<JournalRecord> records = new ArrayList<>();

        Building(Optional<BatchId> id, Sha base, List<Member> members) {
            this.id = id;
            this.base = base;
            this.members = members;
        }

        boolean has(EntryId entry) {
            return members.stream().anyMatch(m -> m.id().equals(entry));
        }

        BatchLog log() {
            return new BatchLog(id, base, members, records);
        }
    }
}
