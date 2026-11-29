package io.github.jayessdeesea.minecraft.landing.shell;

import io.github.jayessdeesea.minecraft.landing.Bounce;
import io.github.jayessdeesea.minecraft.landing.Commit;
import io.github.jayessdeesea.minecraft.landing.EntryId;
import io.github.jayessdeesea.minecraft.landing.Exemption;
import io.github.jayessdeesea.minecraft.landing.FaultKind;
import io.github.jayessdeesea.minecraft.landing.Faulted;
import io.github.jayessdeesea.minecraft.landing.MergeOutcome;
import io.github.jayessdeesea.minecraft.landing.Sha;
import io.github.jayessdeesea.minecraft.landing.Stale;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * An entry's candidate on main: the request and stale checks, then merge-tree and commit-tree, held as a value. Writes
 * nothing to the journal and no ref; what it finds - a bounce, a fault, the candidate - is returned for the run to say.
 * A git call that fails where nothing reads its outcome throws {@link Git.Failed}.
 */
final class Candidates {

    /** What building an entry's candidate came to. */
    sealed interface Built {
        /** The candidate, on {@code mainTip}, and the reason every path it changes needs no verify, if it is so. */
        record Made(Sha candidate, Sha mainTip, Optional<String> exempt) implements Built {
        }

        /** Refused before verification: the request or its staleness. */
        record Refused(Bounce bounce) implements Built {
        }

        /** No candidate, and not the entry's to bounce: the integrator's fault about it. */
        record Failed(FaultKind kind, String detail) implements Built {
        }
    }

    private final Config config;
    private final Git repo;
    private final Gather gather;
    private final Steps steps;

    Candidates(Config config, Git repo, Gather gather, Steps steps) {
        this.config = config;
        this.repo = repo;
        this.gather = gather;
        this.steps = steps;
    }

    /** Steps 3 and 4 for entry {@code id}. */
    Built build(EntryId id) {
        Sha mainTip = gather.mainTip();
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
        Git.Result merged = repo.run(List.of("merge-tree", "--write-tree", "-z", "--name-only", "--no-messages",
                "--merge-base=" + base.value(), mainTip.value(), request.sha().value()));
        Sha treeSha;
        switch (MergeOutcome.of(merged.exit(), merged.out(), repo.tree(mainTip))) {
            case Bounce b -> {
                return new Built.Refused(b);
            }
            case Faulted f -> {
                return new Built.Failed(f.kind(), f.detail() + " " + merged.err().strip());
            }
            case MergeOutcome.Candidate c -> treeSha = c.tree();
        }
        Optional<Sha> candidate = commitTree(treeSha, mainTip, request);
        if (candidate.isEmpty()) {
            return new Built.Failed(FaultKind.CANDIDATE, "git commit-tree made no candidate on " + mainTip);
        }
        Optional<String> exempt = Exemption.of(changed(mainTip, candidate.get()));
        steps.reached(4);
        return new Built.Made(candidate.get(), mainTip, exempt);
    }

    /** The paths the candidate changes on main, a move as its deletion and its addition. */
    private List<String> changed(Sha mainTip, Sha candidate) {
        return java.util.Arrays.stream(repo.ok("diff", "--name-only", "--no-renames", "-z", mainTip.value(), candidate.value())
                .split("\u0000")).filter(p -> !p.isEmpty()).toList();
    }

    /** The candidate: main's tip as its one parent, the merged tree, the request's message and author. */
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
