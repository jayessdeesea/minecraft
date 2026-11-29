package io.github.jayessdeesea.minecraft.landing;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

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

    /**
     * The entries that must go alone, and why, for {@link #pick}: one whose last batch, of more than one, came to no
     * verdict, or, batching on, was left with no probe; one whose last two batches running were flakes; and one whose
     * request {@code changed} the gate. Each
     * batch is read by its own records alone, as if main were still its base, since main moving under a batch says
     * nothing of its members.
     */
    public static Map<EntryId, String> alone(List<BatchLog> batches, Landings landed, Policy policy,
                                             Map<EntryId, Set<String>> changed) {
        Map<EntryId, List<Culprit.Ending>> endings = new HashMap<>();
        Map<EntryId, Boolean> unprobed = new HashMap<>();
        for (BatchLog batch : batches) {
            boolean flaked = batch.records().stream().anyMatch(r -> r instanceof JournalRecord.Flake);
            Culprit.Next next = batch.size() == 1 && !flaked ? null : Culprit.next(batch, landed, batch.base(), policy);
            // formed and left with no probe - a run that died before one, which is no try: alone next, where the tries
            // count, so a crash that repeats there is bounded
            boolean never = next != null && !(next instanceof Culprit.Next.Over) && policy.max() > 1
                    && batch.records().stream().noneMatch(r -> r instanceof JournalRecord.Probe);
            Optional<Culprit.Ending> ending = next instanceof Culprit.Next.Over over ? Optional.of(over.ending())
                    : never ? Optional.of(Culprit.Ending.ALONE) : Optional.empty();
            batch.members().forEach(m -> {
                endings.computeIfAbsent(m.id(), k -> new ArrayList<>()).add(ending.orElse(Culprit.Ending.AGAIN));
                unprobed.put(m.id(), never);
            });
        }
        Map<EntryId, String> alone = new HashMap<>();
        endings.forEach((id, theirs) -> {
            if (theirs.getLast() == Culprit.Ending.ALONE) {
                alone.put(id, unprobed.get(id) ? "in a batch left with no probe" : "in a probe with no verdict");
            } else if (theirs.size() > 1 && theirs.getLast() == Culprit.Ending.FLAKE
                    && theirs.get(theirs.size() - 2) == Culprit.Ending.FLAKE) {
                alone.put(id, "in two flake batches running");
            }
        });
        changed.forEach((id, paths) -> gate(paths).ifPresent(why -> alone.putIfAbsent(id, why)));
        return alone;
    }

    /**
     * Why a change to {@code paths} goes alone, if it does: it changes the gate - {@code tools/ops/verify.sh}, a
     * {@code pom.xml} or a {@code junit-platform.properties} - which is then judged by itself.
     */
    public static Optional<String> gate(Collection<String> paths) {
        return paths.stream().filter(Forming::gates).sorted().findFirst().map(p -> "changes the gate: " + p);
    }

    private static boolean gates(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        return path.equals("tools/ops/verify.sh") || name.equals("pom.xml") || name.equals("junit-platform.properties");
    }
}
