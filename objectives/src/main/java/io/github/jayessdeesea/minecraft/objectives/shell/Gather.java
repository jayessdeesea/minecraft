package io.github.jayessdeesea.minecraft.objectives.shell;

import io.github.jayessdeesea.minecraft.objectives.Answer;
import io.github.jayessdeesea.minecraft.objectives.EntryState;
import io.github.jayessdeesea.minecraft.objectives.ItemFacts;
import io.github.jayessdeesea.minecraft.objectives.ItemPath;
import io.github.jayessdeesea.minecraft.objectives.ItemReader;
import io.github.jayessdeesea.minecraft.objectives.ItemView;
import io.github.jayessdeesea.minecraft.objectives.Queue;
import io.github.jayessdeesea.minecraft.objectives.Revision;
import io.github.jayessdeesea.minecraft.objectives.Round;
import io.github.jayessdeesea.minecraft.objectives.Status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

/**
 * What {@code Dispatcher.decide} is handed, read from git and the queue: the queue by {@link LandingState}; every item
 * on main - the ref named, {@code origin/main} as launch.sh's worktree has it, never HEAD - and every item an entry
 * names, with what git says of it: read on main in one {@code cat-file --batch}, its history from one {@code git log} of
 * backlog/ on main's first parents, the branches' tips from one {@code for-each-ref}; for an item rework on main or
 * named by an entry, and for an answered needs-decision item, its revisions each read at its commit ({@link Round},
 * {@link Answer}); an item never on main read at its last entry's candidate when that entry failed; and the starts made,
 * by {@link Refs}. An item whose facts can't be gathered, or are refused, is read as unreadable, why said: one item
 * never fails the pass.
 */
final class Gather {

    private static final String BACKLOG = "backlog/";

    private final Git git;
    private final LandingState landing;
    private final Refs refs;
    private final String main;
    private final ItemReader reader = new ItemReader();

    /** Over {@code git}, run at the repository's top, with {@code main} the ref that is main. */
    Gather(Git git, LandingState landing, Refs refs, String main) {
        this.git = git;
        this.landing = landing;
        this.refs = refs;
        this.main = main;
    }

    /** Where the starts made are read, and made. */
    Refs refs() {
        return refs;
    }

    /** A commit on main and its time. */
    private record Commit(String sha, Instant at) {
    }

    Gathered gather() {
        Queue queue = landing.read();
        TreeSet<String> paths = new TreeSet<>();
        git.ok("ls-tree", "--name-only", main, BACKLOG).lines()
                .forEach(name -> ItemPath.parse(name).ifPresent(p -> paths.add(p.toString())));
        Map<ItemPath, Queue.Entry> lastEntry = new HashMap<>();
        queue.entries().stream().sorted(Comparator.comparing(Queue.Entry::submitted).thenComparing(Queue.Entry::id))
                .forEach(e -> e.items().forEach(v -> ItemPath.parse(v).ifPresent(p -> {
                    paths.add(p.toString());
                    lastEntry.put(p, e);
                })));
        Map<String, List<Commit>> history = log();
        Map<String, Instant> branches = branches();
        List<String> names = List.copyOf(paths);
        List<Optional<String>> onMain = git.show(names.stream().map(p -> main + ":" + p).toList());
        List<ItemFacts> facts = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            ItemPath path = ItemPath.parse(names.get(i)).orElseThrow();
            List<Commit> commits = history.getOrDefault(path.toString(), List.of());
            try {
                facts.add(facts(path, onMain.get(i), commits, lastEntry.get(path), branches));
            } catch (RuntimeException e) {
                facts.add(new ItemFacts(path, ItemView.unreadable(path, "its facts couldn't be gathered: " + e.getMessage()),
                        true, null, null, null, commits.isEmpty() ? queue.at() : commits.getFirst().at(), null, false, null));
            }
        }
        return new Gathered(queue, facts, refs.started());
    }

    private ItemFacts facts(ItemPath path, Optional<String> text, List<Commit> commits, Queue.Entry entry,
                            Map<String, Instant> branches) {
        ItemView onMain = text.map(t -> reader.read(path, t)).orElse(null);
        boolean everOnMain = onMain != null || !commits.isEmpty();
        ItemView fromEntry = everOnMain ? null : atCandidate(path, entry);
        ItemView current = onMain != null ? onMain : fromEntry;
        boolean answered = onMain != null && onMain.status() == Status.NEEDS_DECISION && onMain.answered();
        boolean rounds = onMain != null && onMain.status() == Status.REWORK || entry != null;
        List<Revision> revisions = answered || rounds ? revisions(path, commits) : List.of();
        Round round = rounds ? Round.of(revisions) : new Round(null, null);
        String stream = current == null ? null : current.stream();
        Instant tip = stream == null ? null : branches.get(stream);
        return new ItemFacts(path, onMain, everOnMain, fromEntry, round.start(),
                onMain != null && onMain.status() == Status.REWORK ? round.reworkCommit() : null,
                commits.isEmpty() ? null : commits.getFirst().at(), tip, tip != null,
                answered ? Answer.of(revisions) : null);
    }

    /** The item at its last entry's candidate, when that entry failed: the change that brought it is there. */
    private ItemView atCandidate(ItemPath path, Queue.Entry entry) {
        if (entry == null || entry.state() != EntryState.FAILED || entry.candidate() == null) {
            return null;
        }
        return git.show(List.of(entry.candidate() + ":" + path)).getFirst().map(text -> reader.read(path, text)).orElse(null);
    }

    /** The item at each commit of main that changed it, newest first: none where the commit deleted it. */
    private List<Revision> revisions(ItemPath path, List<Commit> commits) {
        List<Optional<String>> texts = git.show(commits.stream().map(c -> c.sha() + ":" + path).toList());
        List<Revision> revisions = new ArrayList<>();
        for (int i = 0; i < commits.size(); i++) {
            Commit c = commits.get(i);
            revisions.add(new Revision(c.sha(), c.at(), texts.get(i).map(text -> reader.read(path, text)).orElse(null)));
        }
        return revisions;
    }

    /** Each path under backlog/ to the commits of main's first parents that changed it, newest first. */
    private Map<String, List<Commit>> log() {
        Map<String, List<Commit>> byPath = new LinkedHashMap<>();
        String out = git.ok("log", "--first-parent", "--no-renames", "--format=%x00%H%x09%cI", "--name-only", main, "--",
                BACKLOG);
        for (String chunk : out.split("\0")) {
            if (chunk.isBlank()) {
                continue;
            }
            List<String> lines = chunk.lines().toList();
            String[] head = lines.getFirst().split("\t");
            if (head.length != 2) {
                throw new IllegalStateException("git log said '" + lines.getFirst() + "' for a commit");
            }
            Commit commit = new Commit(head[0], Git.time(head[1]));
            lines.subList(1, lines.size()).stream().filter(l -> !l.isBlank())
                    .forEach(name -> byPath.computeIfAbsent(name, k -> new ArrayList<>()).add(commit));
        }
        return byPath;
    }

    /** Each local branch, by its name under refs/heads/, to its tip's commit time. */
    private Map<String, Instant> branches() {
        Map<String, Instant> tips = new HashMap<>();
        for (String line : git.ok("for-each-ref", "--format=%(refname)%09%(committerdate:iso-strict)", "refs/heads/").split("\n")) {
            if (line.isBlank()) {
                continue;
            }
            String[] f = line.split("\t");
            tips.put(f[0].substring("refs/heads/".length()), Git.time(f[1]));
        }
        return tips;
    }
}
