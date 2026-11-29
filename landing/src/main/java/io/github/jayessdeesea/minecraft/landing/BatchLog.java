package io.github.jayessdeesea.minecraft.landing;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One batch folded from the journal: its {@code members} stacked on {@code base}, and its {@code records} in journal
 * order, its own header or Attempt first. {@code id} is none for an Attempt written before batches, which is a batch of
 * one: its entry alone on main.
 */
public record BatchLog(Optional<BatchId> id, Sha base, List<Member> members, List<JournalRecord> records) {

    public BatchLog {
        Objects.requireNonNull(id, "a batch's id, or none");
        Objects.requireNonNull(base, "a batch's base");
        members = List.copyOf(members);
        records = List.copyOf(records);
        if (members.isEmpty()) {
            throw new IllegalArgumentException("a batch of no members");
        }
    }

    public int size() {
        return members.size();
    }

    /** Entry {@code entry} as stacked in this batch, if it is a member. */
    public Optional<Member> member(EntryId entry) {
        return members.stream().filter(m -> m.id().equals(entry)).findFirst();
    }
}
