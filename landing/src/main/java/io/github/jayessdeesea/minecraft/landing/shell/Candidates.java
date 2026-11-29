package io.github.jayessdeesea.minecraft.landing.shell;

import io.github.jayessdeesea.minecraft.landing.Bounce;
import io.github.jayessdeesea.minecraft.landing.Commit;
import io.github.jayessdeesea.minecraft.landing.EntryId;
import io.github.jayessdeesea.minecraft.landing.Exemption;
import io.github.jayessdeesea.minecraft.landing.FaultKind;
import io.github.jayessdeesea.minecraft.landing.Faulted;
import io.github.jayessdeesea.minecraft.landing.MergeOutcome;
import io.github.jayessdeesea.minecraft.landing.Placement;
import io.github.jayessdeesea.minecraft.landing.Sha;
import io.github.jayessdeesea.minecraft.landing.Stacking;
import io.github.jayessdeesea.minecraft.landing.Stale;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * An entry's candidate on the stack it joins - main for a batch's first member, the member before it for any other: the
 * request and stale checks, then merge-tree onto main and onto the stack's tip, placed by {@link Stacking#place}, and
 * commit-tree, held as a value. Writes nothing to the journal and no ref; what it finds - a bounce, a hold, a fault, the
 * candidate - is returned for the run to say. A git call that fails where nothing reads its outcome throws
 * {@link Git.Failed}.
 */
final class Candidates {

    /** What building an entry's candidate came to. */
    sealed interface Built {
        /**
         * The candidate, on {@code parent}, the reason every path it changes needs no verify, if it is so, and the
         * paths it changes there, a move as both its names.
         */
        record Made(Sha candidate, Sha parent, Optional<String> exempt, Set<String> paths) implements Built {
            public Made {
                paths = Set.copyOf(paths);
            }
        }

        /** Refused before verification: the request or its staleness, or its own merge onto main. */
        record Refused(Bounce bounce) implements Built {
        }

        /** Clean on main, not on the members ahead: for the next batch. */
        record Held(Placement.Held held) implements Built {
        }

        /** No candidate, and not the entry's to bounce: the integrator's fault about it. */
        record Failed(FaultKind kind, String detail) implements Built {
        }
    }

    private final Config config;
    private final Git repo;
    private final Steps steps;

    Candidates(Config config, Git repo, Steps steps) {
        this.config = config;
        this.repo = repo;
        this.steps = steps;
    }

    /** A merge-tree's outcome, and what git said on stderr. */
    private record Merged(MergeOutcome outcome, String err) {
    }

    /**
     * Steps 3 and 4 for entry {@code id}, onto {@code onto} - {@code mainTip} for a batch's first member, merged once -
     * with the members {@code ahead} of it in stack order.
     */
    Built build(EntryId id, Sha mainTip, Sha onto, List<Stacking.Ahead> ahead) {
        Optional<Commit> squash = repo.commit(Gather.QUEUE + id);
        boolean sourcePresent = squash.filter(c -> c.landingSources().size() == 1 && Sha.valid(c.landingSources().getFirst()))
                .map(c -> repo.exists(c.landingSources().getFirst())).orElse(false);
        Optional<Bounce> refused = Stale.request(id, squash, sourcePresent);
        if (refused.isPresent()) {
            return new Built.Refused(refused.get());
        }
        Commit request = squash.orElseThrow();
        Sha base = request.parents().getFirst();
        Sha source = Sha.parse(request.landingSources().getFirst());
        Optional<Bounce> stale;
        try {
            // what is landed is main's: a member ahead is not, so a source built on its source is not stale - it stacks,
            // its own diff on the tip, and if that member is charged it lands on main without it
            List<Commit> landed = repo.log(base.value() + ".." + mainTip.value());
            Set<String> inHistory = Stale.questions(landed).stream()
                    .filter(q -> repo.exists(q) && repo.isAncestor(Sha.parse(q), source)).collect(Collectors.toSet());
            stale = Stale.check(landed, inHistory, repo.log(base.value() + ".." + source.value()));
        } catch (Git.Failed e) {
            return new Built.Failed(FaultKind.CANDIDATE, e.getMessage());
        }
        if (stale.isPresent()) {
            return new Built.Refused(stale.get());
        }
        steps.reached(3);
        Merged onMain = merge(base, mainTip, request);
        Merged onStack = onto.equals(mainTip) ? onMain : merge(base, onto, request);
        Set<String> own = ahead.isEmpty() ? Set.of() : Set.copyOf(changed(base, request.sha()));
        Sha treeSha;
        switch (Stacking.place(onMain.outcome(), onStack.outcome(), own, ahead)) {
            case Bounce b -> {
                return new Built.Refused(b);
            }
            case Faulted f -> {
                String err = (onMain.outcome() instanceof Faulted ? onMain : onStack).err();
                return new Built.Failed(f.kind(), f.detail() + " " + err);
            }
            case Placement.Held h -> {
                return new Built.Held(h);
            }
            case Placement.Stacked st -> treeSha = st.tree();
        }
        Optional<Sha> candidate = commitTree(treeSha, onto, request);
        if (candidate.isEmpty()) {
            return new Built.Failed(FaultKind.CANDIDATE, "git commit-tree made no candidate on " + onto);
        }
        List<String> paths = changed(onto, candidate.get());
        Optional<String> exempt = Exemption.of(paths);
        steps.reached(4);
        return new Built.Made(candidate.get(), onto, exempt, Set.copyOf(paths));
    }

    /** The request merged onto {@code onto} from its {@code base}. */
    private Merged merge(Sha base, Sha onto, Commit request) {
        Git.Result merged = repo.run(List.of("merge-tree", "--write-tree", "-z", "--name-only", "--no-messages",
                "--merge-base=" + base.value(), onto.value(), request.sha().value()));
        return new Merged(MergeOutcome.of(merged.exit(), merged.out(), repo.tree(onto)), merged.err().strip());
    }

    /** The paths {@code to} changes on {@code from}, a move as its deletion and its addition. */
    private List<String> changed(Sha from, Sha to) {
        return java.util.Arrays.stream(repo.ok("diff", "--name-only", "--no-renames", "-z", from.value(), to.value())
                .split("\u0000")).filter(p -> !p.isEmpty()).toList();
    }

    /** The candidate: {@code parent} as its one parent, the merged tree, the request's message and author. */
    private Optional<Sha> commitTree(Sha treeSha, Sha parent, Commit request) {
        Git.Result who = repo.run(List.of("log", "-1", "--format=%an%x00%ae%x00%aI", request.sha().value()));
        Git.Result message = repo.run(List.of("log", "-1", "--format=%B", request.sha().value()));
        if (!who.ok() || !message.ok()) {
            return Optional.empty();
        }
        String[] author = who.line().split("\u0000", -1);
        Git.Result made = repo.with(Map.of("GIT_AUTHOR_NAME", author[0], "GIT_AUTHOR_EMAIL", author[1], "GIT_AUTHOR_DATE",
                        author[2], "GIT_COMMITTER_NAME", config.committerName(), "GIT_COMMITTER_EMAIL", config.committerEmail()))
                .run(List.of("commit-tree", treeSha.value(), "-p", parent.value(), "-F", "-"), message.out());
        return made.ok() && Sha.valid(made.line()) ? Optional.of(Sha.parse(made.line())) : Optional.empty();
    }
}
