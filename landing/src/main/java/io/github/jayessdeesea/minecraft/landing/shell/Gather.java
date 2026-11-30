package io.github.jayessdeesea.minecraft.landing.shell;

import io.github.jayessdeesea.minecraft.landing.Audit;
import io.github.jayessdeesea.minecraft.landing.Commit;
import io.github.jayessdeesea.minecraft.landing.EntryId;
import io.github.jayessdeesea.minecraft.landing.InstalledJar;
import io.github.jayessdeesea.minecraft.landing.JournalRecord;
import io.github.jayessdeesea.minecraft.landing.Landings;
import io.github.jayessdeesea.minecraft.landing.Main;
import io.github.jayessdeesea.minecraft.landing.MainReads;
import io.github.jayessdeesea.minecraft.landing.Policy;
import io.github.jayessdeesea.minecraft.landing.Sha;
import io.github.jayessdeesea.minecraft.landing.Snapshot;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What the pure core decides over, gathered from git and the journal: the integrator's snapshot after a fetch, and the
 * audit's input. Every part of one gathering is read from the same main tip, so they agree.
 */
public final class Gather {

    static final String QUEUE = "refs/queue/";
    static final String WITHDRAW = "refs/queue-withdraw/";
    /** A batch's tip, set as it forms and gone when the next forms: it keeps every candidate of the batch reachable. */
    static final String BATCH = "refs/landing/batch/";
    /** The trailer a commit names its backlog items by, one line an item (backlog/README.md). */
    static final String BACKLOG_ITEM = "Backlog-Item";

    private final Git git;
    private final String remote;
    private final Clock clock;
    private final Sleeper sleeper;
    private final Duration wait;
    private final PrintStream out;

    /** {@code sleeper}, {@code wait} and {@code out}: how an absent read of main waits before it is read again, and says so. */
    public Gather(Git git, String remote, Clock clock, Sleeper sleeper, Duration wait, PrintStream out) {
        this.git = git;
        this.remote = remote;
        this.clock = clock;
        this.sleeper = sleeper;
        this.wait = wait;
        this.out = out;
    }

    /** Main as last fetched: {@link #mainTip(String)}, said of no one. */
    public Sha mainTip() {
        return mainTip("");
    }

    /**
     * Main as last fetched - the one read of the shared ref. Any {@code git fetch} in any worktree of the repository
     * rewrites it, and a read mid-rewrite finds it absent: no answer, said with its count (of {@code who}, if named) and
     * read again after the poll's wait; {@link MainReads#MOST_ABSENT} in a row throws, as any failed git call does.
     */
    public Sha mainTip(String who) {
        String of = who.isEmpty() ? "" : who + " ";
        MainReads reads = MainReads.NONE;
        while (true) {
            Optional<Sha> read = mainRead();
            reads = reads.read(read.isPresent());
            if (read.isPresent()) {
                return read.get();
            }
            if (reads.givenUp()) {
                throw new Git.Failed(of + reads.said() + ": no refs/remotes/" + remote + "/main");
            }
            out.println(of + reads.said());
            sleeper.sleep(wait);
        }
    }

    private Optional<Sha> mainRead() {
        return git.resolve("refs/remotes/" + remote + "/main");
    }

    /**
     * The {@code Backlog-Item} values of entry {@code id}'s request ({@code refs/queue/<id>}), as git parses its
     * message's trailers, in order; none when it has no request that is a commit.
     */
    public List<String> requestItems(EntryId id) {
        return git.resolve(QUEUE + id + "^{commit}").map(this::items).orElse(List.of());
    }

    /** The {@code Backlog-Item} values of {@code commit}, as git parses its message's trailers, in order. */
    public List<String> items(Sha commit) {
        return git.trailers(commit, BACKLOG_ITEM);
    }

    /** Where each entry landed: a trailer scan of all of main's history at {@code tip}. */
    public Landings landings(Sha tip) {
        return Landings.of(git.log(tip.value()));
    }

    /**
     * The integrator's snapshot, only after a fetch that worked: with the paths each queued request changes on its
     * base, a move as both its names, which say who goes alone or needs no verify - two git calls a request. A request
     * with no parent changes nothing here: forming bounces it. Under a largest batch of 1 no member is ever stacked
     * behind another, so who goes alone changes no pick: no path is read, and no git call is added to a pass - batching
     * off is the queue as it was before batches.
     */
    public Snapshot forming(List<JournalRecord> journal, Policy policy) {
        Snapshot seen = snapshot(journal, mainTip());
        if (policy.max() == 1) {
            return seen;
        }
        Map<EntryId, Set<String>> changed = new HashMap<>();
        for (EntryId id : seen.queued()) {
            Optional<Commit> request = git.commit(QUEUE + id).filter(c -> !c.parents().isEmpty());
            request.ifPresent(c -> changed.put(id, Arrays.stream(git.ok("diff", "--name-only", "--no-renames", "-z",
                    c.parents().getFirst().value(), c.sha().value()).split("\u0000")).filter(p -> !p.isEmpty())
                    .collect(Collectors.toSet())));
        }
        return new Snapshot(seen.journal(), seen.landed(), seen.queued(), seen.withdrawals(), seen.now(), changed, seen.main());
    }

    /** A waiter's snapshot, main read at {@code tip} already: no paths, since it reads only a halt or a back-off. */
    public Snapshot snapshot(List<JournalRecord> journal, Sha tip) {
        return new Snapshot(journal, landings(tip), git.refs(QUEUE), git.refs(WITHDRAW), clock.instant(), Map.of(),
                Optional.of(tip));
    }

    /** The audit's input: main since the journal's K, the landings, the ancestry and the install, all at one tip. */
    public Audit.Input auditInput(List<JournalRecord> journal, boolean noIntegratorMidStep, Config config) {
        Sha tip = mainTip();
        Optional<Sha> k = Audit.cutover(journal);
        List<Commit> sinceK = k.map(c -> git.log(c.value() + ".." + tip.value())).orElse(List.of());
        Set<Audit.Edge> confirmed = new HashSet<>();
        for (Audit.Edge edge : Audit.questions(journal, tip)) {
            if (git.exists(edge.ancestor().value()) && git.exists(edge.descendant().value())
                    && git.isAncestor(edge.ancestor(), edge.descendant())) {
                confirmed.add(edge);
            }
        }
        List<String> strays = new java.util.ArrayList<>(git.strays(QUEUE));
        strays.addAll(git.strays(WITHDRAW));
        return new Audit.Input(journal, new Main(tip, k, sinceK), landings(tip), git.refs(QUEUE), confirmed,
                noIntegratorMidStep, clock.instant(), install(config, tip), strays, git.names(BATCH));
    }

    /**
     * The installed tool as the audit's I8 sees it: the jar landing.args names - none if it is unreadable, not in form,
     * names no file or a jar not named by its commit - and its last change to {@code landing/}, against main's at
     * {@code tip}.
     */
    private Audit.Install install(Config config, Sha tip) {
        Optional<String> hookHash = config.hook().filter(Files::isRegularFile).map(Gather::sha256);
        Optional<Sha> built = Installer.named(config.args()).filter(jar -> Files.isRegularFile(Path.of(jar)))
                .flatMap(jar -> InstalledJar.builtFrom(InstalledJar.fileName(jar)))
                .filter(from -> git.exists(from.value()))
                .flatMap(from -> lastLandingChange(from.value()));
        return new Audit.Install(hookHash, config.hookHash(), built, lastLandingChange(tip.value()));
    }

    /** The last commit touching {@code landing/} as of {@code commit}; none if there is none. */
    private Optional<Sha> lastLandingChange(String commit) {
        String last = git.ok("log", "-1", "--format=%H", commit, "--", "landing").strip();
        return last.isEmpty() ? Optional.empty() : Optional.of(Sha.parse(last));
    }

    private static String sha256(Path file) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        } catch (IOException e) {
            throw new UncheckedIOException("the hook " + file + " unreadable", e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("no SHA-256 in this JVM", e);
        }
    }
}
