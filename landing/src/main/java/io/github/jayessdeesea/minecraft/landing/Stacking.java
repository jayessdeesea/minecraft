package io.github.jayessdeesea.minecraft.landing;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Where an entry goes as a batch forms (backlog/landing-batches.md, recommendation 5), from its merge onto main and onto
 * the tip of the members stacked ahead of it. What is its own against main bounces it as today - a conflict, nothing to
 * land, a request malformed or carrying a landed change. What arises only against the members ahead is not its fault,
 * so it is held for the next batch, naming the files and the members ahead whose paths meet them. A fault on either
 * merge is the integrator's, about the entry, and checked first: git said what is not understood, so neither answer is
 * taken, and the forming ends with no {@code Batch} written.
 */
public final class Stacking {

    private Stacking() {
    }

    /** A member stacked ahead, and the paths its candidate changes on its parent. */
    public record Ahead(EntryId id, Set<String> paths) {
        public Ahead {
            paths = Set.copyOf(paths);
        }
    }

    /**
     * {@code againstMain} any check on main ({@link MergeOutcome#of}, a {@link Stale} bounce); {@code againstStack} the
     * merge onto the stack's tip, which is main's for the first member; {@code own} the paths the entry changes;
     * {@code ahead} the members ahead in stack order. Against the stack only the merge answers: a bounce of another
     * reason there is the caller's mistake, refused.
     */
    public static Placement place(MergeOutcome againstMain, MergeOutcome againstStack, Set<String> own, List<Ahead> ahead) {
        if (againstMain instanceof Faulted f) {
            return f;
        }
        if (againstStack instanceof Faulted f) {
            return f;
        }
        if (againstMain instanceof Bounce b) {
            return b;
        }
        return switch (againstStack) {
            case MergeOutcome.Candidate c -> new Placement.Stacked(c.tree());
            case Bounce b when b.reason() == BounceReason.CONFLICT -> held(b.named(), ahead);
            case Bounce b when b.reason() == BounceReason.NOTHING_TO_LAND ->
                    held(List.copyOf(new TreeSet<>(own.stream().filter(p -> met(p, ahead)).toList())), ahead);
            case Bounce b -> throw new IllegalArgumentException("a " + b.reason() + " bounce against the stack: only the "
                    + "merge is asked there");
            case Faulted f -> f;
        };
    }

    /** Held on {@code named} by the members ahead that changed one of them; by none, git's answer is not understood. */
    private static Placement held(List<String> named, List<Ahead> ahead) {
        List<EntryId> meeting = ahead.stream().filter(a -> named.stream().anyMatch(a.paths()::contains)).map(Ahead::id).toList();
        if (named.isEmpty() || meeting.isEmpty()) {
            return new Faulted(FaultKind.MERGE_TREE, "clean on main, not on the stack, on " + named + ", which no member "
                    + "ahead " + ahead.stream().map(Ahead::id).toList() + " changed");
        }
        return new Placement.Held(named, meeting);
    }

    private static boolean met(String path, List<Ahead> ahead) {
        return ahead.stream().anyMatch(a -> a.paths().contains(path));
    }
}
