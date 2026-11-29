package io.github.jayessdeesea.minecraft.landing.shell;

import io.github.jayessdeesea.minecraft.landing.BatchId;
import io.github.jayessdeesea.minecraft.landing.EntryId;
import io.github.jayessdeesea.minecraft.landing.JournalRecord;
import io.github.jayessdeesea.minecraft.landing.Scope;
import io.github.jayessdeesea.minecraft.landing.Sha;
import io.github.jayessdeesea.minecraft.landing.Triage;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * What a failure hands over, kept by the integrator ({@link Triage} decides): the culprit's candidate as
 * {@code refs/landing/failed/<id>}, each probe's log copied to {@code probes/<batch>/<n>-<scope>.log}, and the pruning
 * of both - and of waiters' marks - at the end of a run's passes, never inside a batch. The prune reads the injected
 * clock. A log is a witness: one not copied is said, and the outcome stands.
 */
final class TriageFiles {

    /** A culprit's candidate, set as it is charged. */
    static final String FAILED = "refs/landing/failed/";
    private static final String PART = ".part";
    private static final String BACKLOG_ITEM = "Backlog-Item";

    private final Git repo;
    private final Path probes;
    private final Path verifyLog;
    private final Path waiters;
    private final Clock clock;
    private final Steps steps;
    private final PrintStream out;

    TriageFiles(Config config, Git repo, Clock clock, Steps steps, PrintStream out) {
        this.repo = repo;
        this.probes = config.probes();
        this.verifyLog = config.verifyLog();
        this.waiters = config.waiters();
        this.clock = clock;
        this.steps = steps;
        this.out = out;
    }

    /**
     * Step 14: the culprit's ref set to its candidate, replacing one an earlier charge of it set. A witness: one git will
     * not write is said, and the charge goes on.
     */
    void charged(EntryId id, Sha candidate) {
        try {
            repo.setRef(FAILED + id, candidate);
        } catch (Git.Failed e) {
            out.println("[Fault] " + FAILED + id + " not set (" + e.getMessage() + "): the charge stands, its candidate "
                    + candidate);
        }
        steps.reached(14);
    }

    /**
     * The {@code n}th probe of {@code batch}'s log, just answered, copied beside the others: first to a part file, then
     * moved into its name, so a run that dies mid-copy leaves no log under the name, only a part the next prune
     * clears. Step 15 is the copy made, not yet in its place. The verify's own log is read, never moved.
     */
    void keep(BatchId batch, int n, Scope scope) {
        Path dir = probes.resolve(batch.value());
        Path kept = dir.resolve(Triage.logName(n, scope));
        Path part = dir.resolve(kept.getFileName() + PART);
        IntegratorRun.witness("log's copy", () -> copy(part), out);
        steps.reached(15);
        IntegratorRun.witness("log's copy", () -> move(part, kept), out);
    }

    private void copy(Path part) {
        try {
            Files.createDirectories(part.getParent());
            Files.copy(verifyLog, part, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void move(Path part, Path kept) {
        try {
            Files.move(part, kept, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * After a run's last pass: each failed ref whose time is up goes ({@link Triage#failedRefGoes}), its item read from
     * its commit's {@code Backlog-Item} trailers as git parses them and looked for in main at {@code mainTip}; each
     * batch's probe logs but the last {@link Triage#KEPT_BATCHES} formed go, and any part file a dead copy left; and an
     * unheld waiter's mark of an entry submitted more than {@link Triage#KEEP_FAILED} ago. A ref or directory whose name
     * is not one the integrator writes is left alone. Housekeeping: a failure is said, and changes nothing of the run.
     */
    void prune(java.util.function.Supplier<List<JournalRecord>> journal, java.util.function.Supplier<Sha> mainTip) {
        // housekeeping: whatever fails here is said, and the run's exit, journal and halts are as without it; a process
        // tree not proven gone is no housekeeping, and ends the run as anywhere
        try {
            pruneRefs(journal.get(), mainTip.get());
        } catch (Children.NotGone e) {
            throw e;
        } catch (RuntimeException e) {
            out.println("[Fault] housekeeping: the failed refs not pruned (" + e + "): the run goes on");
        }
        List<JournalRecord> records;
        try {
            records = journal.get();
        } catch (RuntimeException e) {
            out.println("[Fault] housekeeping: the journal unread for the logs' prune (" + e + "): the run goes on");
            return;
        }
        housekeeping("the probe logs' prune", () -> pruneLogs(records));
        housekeeping("the waiters' marks' prune", this::pruneMarks);
    }

    /** A housekeeping step: one that throws is said, as a fault, and the run goes on as without it. */
    private void housekeeping(String what, Runnable step) {
        try {
            step.run();
        } catch (RuntimeException e) {
            out.println("[Fault] housekeeping: " + what + " not done (" + e + "): the run goes on");
        }
    }

    private void pruneRefs(List<JournalRecord> journal, Sha mainTip) {
        for (String name : repo.names(FAILED)) {
            Optional<EntryId> id = entry(name);
            if (id.isEmpty()) {
                continue;
            }
            Optional<Sha> at = repo.resolve(FAILED + name);
            if (at.isEmpty()) {
                continue;
            }
            boolean itemOnMain = repo.trailers(at.get(), BACKLOG_ITEM).stream().anyMatch(item -> onMain(mainTip, item));
            java.time.Instant since = Triage.failedAt(id.get(), journal).orElseGet(() -> repo.committed(at.get()));
            if (Triage.failedRefGoes(since, itemOnMain, clock.instant())) {
                repo.deleteRef(FAILED + name);
                out.println(FAILED + name + " pruned");
            }
        }
    }

    /** Whether main at {@code tip} holds the path {@code item} names: an item under {@code backlog/}, or none. */
    private boolean onMain(Sha tip, String item) {
        return item.startsWith("backlog/") && !item.contains("..") && repo.resolve(tip.value() + ":" + item).isPresent();
    }

    private void pruneLogs(List<JournalRecord> journal) {
        Set<String> kept = new HashSet<>(Triage.keptBatches(journal).stream().map(BatchId::value).toList());
        for (Path dir : listed(probes)) {
            String name = dir.getFileName().toString();
            if (batch(name).isEmpty()) {
                continue;
            }
            if (!kept.contains(name)) {
                delete(dir);
            } else {
                listed(dir).stream().filter(f -> f.getFileName().toString().endsWith(PART)).forEach(TriageFiles::delete);
            }
        }
    }

    private void pruneMarks() {
        WaiterMark marks = new WaiterMark(waiters, out);
        for (Path file : listed(waiters)) {
            Optional<EntryId> id = entry(file.getFileName().toString());
            if (id.isPresent() && !clock.instant().isBefore(id.get().submitted().plus(Triage.KEEP_FAILED))) {
                marks.deleteIfGone(id.get());
            }
        }
    }

    private static List<Path> listed(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void delete(Path path) {
        try (Stream<Path> tree = Files.walk(path)) {
            for (Path p : tree.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Optional<EntryId> entry(String name) {
        try {
            return Optional.of(EntryId.parse(name));
        } catch (IllegalArgumentException notAnEntry) {
            return Optional.empty();
        }
    }

    private static Optional<BatchId> batch(String name) {
        try {
            return Optional.of(BatchId.parse(name));
        } catch (IllegalArgumentException notABatch) {
            return Optional.empty();
        }
    }
}
