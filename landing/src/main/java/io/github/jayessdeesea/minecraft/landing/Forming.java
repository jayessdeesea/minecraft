package io.github.jayessdeesea.minecraft.landing;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Which queued entries the next batch stacks (backlog/landing-batches.md, recommendations 1, 7 and 9): oldest first, up
 * to {@code max}. An entry that must go alone - in a probe with no verdict, in two flake batches running, changing the
 * gate - goes alone, where red is final, and one further down ends the walk, so no batch is formed past it and it is
 * never overtaken. A leading run of exempt entries is a batch of its own, landed with no verify, since one verified
 * entry among them would cost them all the suite; an exempt entry behind a verified one rides along in its batch.
 */
public final class Forming {

    private Forming() {
    }

    /** A queued entry, and why it lands with no verify, if it does ({@link Exemption}). */
    public record Queued(EntryId id, Optional<String> exempt) {
    }

    /** No batch to form, or the entries to stack, oldest first - with the reason when it is one entry gone alone. */
    public sealed interface Pick {
        record Idle() implements Pick {
        }

        record Stack(List<EntryId> members, Optional<String> alone) implements Pick {
            public Stack {
                members = List.copyOf(members);
                if (members.isEmpty() || (alone.isPresent() && members.size() > 1)) {
                    throw new IllegalArgumentException("a stack of " + members.size() + (alone.isPresent() ? " alone" : ""));
                }
            }
        }
    }

    /**
     * The next batch from {@code queued}, in any order; {@code alone} the entries that must go alone and why, any not
     * queued ignored; {@code max} the largest batch, 1 forming every batch of one.
     */
    public static Pick pick(Collection<Queued> queued, Map<EntryId, String> alone, int max) {
        if (max < 1) {
            throw new IllegalArgumentException("a largest batch of " + max);
        }
        List<Queued> oldest = queued.stream().sorted(Comparator.comparing(Queued::id)).toList();
        if (oldest.isEmpty()) {
            return new Pick.Idle();
        }
        Queued first = oldest.getFirst();
        if (alone.containsKey(first.id())) {
            return new Pick.Stack(List.of(first.id()), Optional.of(alone.get(first.id())));
        }
        boolean exemptRun = first.exempt().isPresent();
        List<EntryId> members = new ArrayList<>();
        for (Queued q : oldest) {
            if (members.size() == max || alone.containsKey(q.id()) || (exemptRun && q.exempt().isEmpty())) {
                break;
            }
            members.add(q.id());
        }
        return new Pick.Stack(members, Optional.empty());
    }
}
