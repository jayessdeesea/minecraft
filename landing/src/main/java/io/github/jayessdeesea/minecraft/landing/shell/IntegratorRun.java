package io.github.jayessdeesea.minecraft.landing.shell;

import io.github.jayessdeesea.minecraft.landing.BatchId;
import io.github.jayessdeesea.minecraft.landing.BatchLog;
import io.github.jayessdeesea.minecraft.landing.Batches;
import io.github.jayessdeesea.minecraft.landing.Bounce;
import io.github.jayessdeesea.minecraft.landing.Culprit;
import io.github.jayessdeesea.minecraft.landing.EntryId;
import io.github.jayessdeesea.minecraft.landing.EntryState;
import io.github.jayessdeesea.minecraft.landing.ExitCode;
import io.github.jayessdeesea.minecraft.landing.FailReason;
import io.github.jayessdeesea.minecraft.landing.FaultKind;
import io.github.jayessdeesea.minecraft.landing.Faulted;
import io.github.jayessdeesea.minecraft.landing.Integrator;
import io.github.jayessdeesea.minecraft.landing.JournalRecord;
import io.github.jayessdeesea.minecraft.landing.Landings;
import io.github.jayessdeesea.minecraft.landing.Member;
import io.github.jayessdeesea.minecraft.landing.RunToken;
import io.github.jayessdeesea.minecraft.landing.Scope;
import io.github.jayessdeesea.minecraft.landing.Sha;
import io.github.jayessdeesea.minecraft.landing.Snapshot;
import io.github.jayessdeesea.minecraft.landing.Stacking;
import io.github.jayessdeesea.minecraft.landing.Step;
import io.github.jayessdeesea.minecraft.landing.Expected;
import io.github.jayessdeesea.minecraft.landing.MavenLog;
import io.github.jayessdeesea.minecraft.landing.VerifyEnd;
import io.github.jayessdeesea.minecraft.landing.VerifyEstimate;
import io.github.jayessdeesea.minecraft.landing.VerifyOutcome;
import io.github.jayessdeesea.minecraft.landing.VerifyPass;
import io.github.jayessdeesea.minecraft.landing.VerifyProgress;

import java.io.PrintStream;
import java.nio.file.Files;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.random.RandomGenerator;

/**
 * {@code landing integrate}: whoever holds the lock integrates, until the queue is empty, a back-off or a halt.
 * Each pass: 1 fetch; 2 the core's next step; to form a batch, for each member 3 the request and stale checks and 4
 * merge-tree and commit-tree into a candidate held as a value ({@link Candidates}), on the member before it - or a
 * {@code Held} journaled for one clean on main and not on the members ahead; 11 the {@code Batch} journaled, 5 the
 * members' Attempts, {@code refs/landing/batch/<batch>} set to its tip; then the batch's steps as {@link Culprit#next}
 * says them from its records - 12 a Probe journaled and its candidate checked out in the landing worktree and verified,
 * 6, 13 its Probed; or, to land, 7 the members' Verifieds, 8 the push, 9 a fetch and the push classified by what it
 * found ({@link Pusher}), 10 the requests' refs deleted; or the culprit charged, 14 its candidate kept first. Each
 * answered probe's log is kept ({@link TriageFiles}, 15). A crash anywhere is the next run's to reconcile: a batch of
 * more than one with a probe is resumed from its records ({@link Step.Resume}), any other formed again. Audited at the
 * start and the end, what a failure handed over pruned just before the end's.
 */
public final class IntegratorRun {

    /** Passes past which a run that has settled nothing is a bug, said loud rather than looped. */
    static final int MOST_PASSES = 1000;

    private final Config config;
    private final Git repo;
    private final Git tree;
    private final Journal journal;
    private final IntegratorLock lock;
    private final Verifier verifier;
    private final Clock clock;
    private final RandomGenerator random;
    private final Steps steps;
    private final PrintStream out;
    private final Gather gather;
    private final Optional<java.nio.file.Path> taskLog;

    public IntegratorRun(Config config, Git repo, Journal journal, IntegratorLock lock, Verifier verifier, Clock clock,
                         RandomGenerator random, Sleeper sleeper, Steps steps, PrintStream out) {
        this(config, repo, journal, lock, verifier, clock, random, sleeper, steps, out, Optional.empty(), Optional.empty());
    }

    /**
     * With the task's log, which the run that takes the lock keeps to its size; {@code sleeper} waits the poll before an
     * absent read of main is read again; {@code own} the jar this process runs from, which its push names to the hook.
     */
    public IntegratorRun(Config config, Git repo, Journal journal, IntegratorLock lock, Verifier verifier, Clock clock,
                         RandomGenerator random, Sleeper sleeper, Steps steps, PrintStream out,
                         Optional<java.nio.file.Path> taskLog, Optional<java.nio.file.Path> own) {
        this.taskLog = taskLog;
        this.config = config;
        this.repo = repo;
        this.tree = repo.at(config.worktree());
        this.journal = journal;
        this.lock = lock;
        this.verifier = verifier;
        this.clock = clock;
        this.random = random;
        this.steps = steps;
        this.out = out;
        this.gather = new Gather(repo, config.remote(), clock, sleeper, config.poll(), out);
        this.candidates = new Candidates(config, repo, steps);
        this.pusher = new Pusher(config, repo, gather, journal, clock, steps, out, this::deleteRefs, own);
        this.watch = new WatchFiles(config.verifyProgress(), config.verifyHistory(), out);
        this.triage = new TriageFiles(config, repo, clock, steps, out);
    }

    private final WatchFiles watch;
    private final TriageFiles triage;
    private final Candidates candidates;
    private final Pusher pusher;

    /**
     * What a pass has in hand, for the faults its catch-alls journal: the entry - the one being settled, or a batch of
     * one's member - and the batch once its header is written; each none until known. One a run, passed down.
     */
    private static final class InHand {
        EntryId entry;
        BatchId batch;
    }

    /**
     * 0 the queue empty, backing off, or a failing fetch's or repository's back-off running; 4 the lock held by another,
     * or the queue halted; 6 a git call the pass needed failed (journaled REPO, and Halted if it is the third running)
     * - and a process tree not proven gone throws {@link Children.NotGone}, journaled as what ended it - a git call's
     * timeout, or the verify's stall or cap.
     */
    public int integrate() {
        Optional<IntegratorLock.Held> held = lock.tryAcquire();
        if (held.isEmpty()) {
            out.println("another integrator holds " + config.lock());
            return ExitCode.HALTED;
        }
        try (IntegratorLock.Held h = held.get()) {
            // only the lock's holder rotates: two runs never move the log at once
            taskLog.ifPresent(log -> TaskLog.rotate(log, out));
            // a crashed run's progress is no verify running: the file is there only while this holder's verify runs
            watch.clearProgress();
            Optional<JournalRecord.Halted> halted = Integrator.halted(journal.read());
            if (halted.isPresent()) {
                // read before any git call: a halted run writes nothing, however broken the repository
                out.println("halted: " + halted.get().reason());
                return ExitCode.HALTED;
            }
            if (!Integrator.runDue(journal.read(), clock.instant())) {
                out.println("a failing fetch's or repository's back-off is running: nothing tried, nothing written");
                return ExitCode.OK;
            }
            RunToken run = RunToken.next(random);
            InHand working = new InHand();
            try {
                return passes(run, working);
            } catch (Git.Failed e) {
                fault(run, FaultKind.REPO, working, e.getMessage());
                Integrator.haltDue(journal.read()).ifPresent(reason -> {
                    journal.append(new JournalRecord.Halted(run, clock.instant(), reason));
                    out.println("halted: " + reason);
                });
                return ExitCode.LANDING_FAILED;
            } catch (Children.NotGone e) {
                List<JournalRecord> records = journal.read();
                boolean said = !records.isEmpty() && records.getLast() instanceof JournalRecord.Fault f
                        && f.detail().endsWith(e.getMessage());
                if (!said) {
                    fault(run, FaultKind.REPO, working, e.getMessage());
                }
                throw e;
            }
        }
    }

    /** The passes of one run, until the queue is empty, a back-off or a halt; {@code working} what is in hand. */
    private int passes(RunToken run, InHand working) {
        Auditor auditor = new Auditor(gather, journal, config, clock, out);
        java.time.Instant started = clock.instant();
        boolean audited = false;
        int exit = ExitCode.OK;
        for (int pass = 0; ; pass++) {
            working.entry = null;
            working.batch = null;
            if (pass == MOST_PASSES) {
                throw new IllegalStateException(MOST_PASSES + " passes and the queue not settled: a bug");
            }
            if (!fetch(run, null)) {
                break;
            }
            steps.reached(1);
            if (!audited) {
                ensureWorktree();
                auditor.audit(Optional.of(run), true);
                audited = true;
            }
            noteMain(run);
            Snapshot seen = gather.forming(journal.read(), config.policy());
            Step step = Integrator.next(seen, config.policy());
            steps.reached(2);
            Optional<Expected> expected = Optional.empty();
            Optional<Integrator.Cap> cap = Optional.of(new Integrator.Cap(config.verifyTimeout(), Optional.empty()));
            if (step instanceof Step.Form || step instanceof Step.Resume) {
                // read once a batch: what its verify is measured against; its cap and whether it starts at all are one
                // decision, from what the run has left now
                expected = watch.readHistory().expected();
                cap = Integrator.cap(java.time.Duration.between(started, clock.instant()), expected.map(Expected::total),
                        config.verifyTimeout(), config.gitRemoteTimeout(), config.runBudget());
                if (cap.isEmpty()) {
                    out.println("this run's budget (" + config.runBudget() + ") has no room for another attempt: the next "
                            + "start takes up the queue");
                    break;
                }
                cap.get().held().ifPresent(out::println);
            }
            Attempting attempting = new Attempting(expected, cap.orElseThrow().cap(), seen.landed());
            boolean going = switch (step) {
                case Step.Halt halt -> {
                    if (halt.record()) {
                        journal.append(new JournalRecord.Halted(run, clock.instant(), halt.reason()));
                    }
                    out.println("halted: " + halt.reason());
                    exit = ExitCode.HALTED;
                    yield false;
                }
                case Step.Idle idle -> {
                    out.println(idle.until().map(t -> "backing off until " + t).orElse("the queue is empty"));
                    yield false;
                }
                case Step.Settle settle -> {
                    working.entry = settle.id();
                    settle(run, settle);
                    yield true;
                }
                case Step.Form form -> {
                    working.entry = form.members().size() == 1 ? form.members().getFirst() : null;
                    guarded(run, FaultKind.CANDIDATE, working, s -> form(run, form, s, attempting, working));
                    yield true;
                }
                case Step.Resume resume -> {
                    // a batch of more than one's faults name the batch and no entry; a batch of one's keep its entry
                    working.batch = resume.batch();
                    working.entry = Batches.of(seen.journal()).stream().filter(b -> b.id().equals(Optional.of(resume.batch())))
                            .filter(b -> b.size() == 1).map(b -> b.members().getFirst().id()).findFirst().orElse(null);
                    out.println("batch " + resume.batch() + " taken up where it was");
                    guarded(run, FaultKind.VERIFY_TAMPERED, working, s -> drive(run, resume.batch(),
                            seen.main().orElseThrow(), s, attempting, working));
                    yield true;
                }
            };
            if (!going) {
                break;
            }
        }
        if (audited) {
            // between batches, never inside one: what a failure handed over, kept as long as it is kept
            triage.prune(journal::read, gather::mainTip);
            auditor.audit(Optional.of(run), true);
        }
        return exit;
    }

    private boolean fetch(RunToken run, EntryId about) {
        Git.Result r;
        try {
            r = repo.remote().run(List.of("fetch", "-q", config.remote(),
                    "+refs/heads/main:refs/remotes/" + config.remote() + "/main"));
        } catch (Children.NotGone e) {
            fault(run, FaultKind.FETCH_FAILED, about, null, "the fetch timed out, and " + e.getMessage());
            throw e;
        }
        if (!r.ok()) {
            fault(run, FaultKind.FETCH_FAILED, about, null, "the fetch exited " + r.exit() + ": " + r.err().strip());
        }
        return r.ok();
    }

    private void ensureWorktree() {
        if (!Files.exists(config.worktree().resolve(".git"))) {
            repo.ok("worktree", "prune");
            repo.ok("worktree", "add", "-q", "--detach", config.worktree().toString(), gather.mainTip().value());
        }
    }

    /** A SeenMain only when main moved since the last: the journal grows by what is new. */
    private void noteMain(RunToken run) {
        Sha tip = gather.mainTip();
        Optional<Sha> last = journal.read().stream().filter(r -> r instanceof JournalRecord.SeenMain)
                .map(r -> ((JournalRecord.SeenMain) r).sha()).reduce((first, second) -> second);
        if (!last.equals(Optional.of(tip))) {
            journal.append(new JournalRecord.SeenMain(run, clock.instant(), tip));
        }
    }

    /** The record, with its request's items read while its refs are there, then the refs. */
    private void settle(RunToken run, Step.Settle settle) {
        if (settle.record()) {
            List<String> items = gather.requestItems(settle.id());
            switch (settle.outcome()) {
                case EntryState.Withdrawn w -> journal.append(new JournalRecord.Withdrawn(run, clock.instant(), settle.id(),
                        items));
                case EntryState.Failed f -> journal.append(new JournalRecord.Failed(run, clock.instant(), settle.id(),
                        f.reason(), "the entry's cap", items));
                default -> throw new IllegalStateException("no record to write for " + settle);
            }
        }
        deleteRefs(settle.id());
        out.println(settle.id() + " settled: " + settle.outcome());
    }

    /**
     * What a batch's verify is measured against, and its cap - both from the history, read once a batch - and where
     * entries landed as the pass found them.
     */
    private record Attempting(Optional<Expected> expected, java.time.Duration cap, Landings landed) {
    }

    /**
     * A batch formed, or resumed, and taken to its end, from {@code first} the kind of its first step. A git call that
     * fails where nothing reads its outcome - it timed out, or the repository failed it - is the step's integrator
     * fault: building a candidate's before the header, about its entry; the verify's up to the push, about the batch.
     * From the push on, main says what happened: a failed look is the push's FETCH_FAILED, and a ref deletion failing
     * after a landing or a charge is REPO, which ends the run.
     */
    private void guarded(RunToken run, FaultKind first, InHand working, java.util.function.Consumer<FaultKind[]> steps) {
        FaultKind[] step = {first};
        try {
            steps.accept(step);
        } catch (Git.Failed e) {
            if (step[0] == FaultKind.REPO) {
                throw e;
            }
            fault(run, step[0], working, e.getMessage());
        }
    }

    /**
     * Each member's candidate on the one before it, main's tip for the first; a member bounced or faulted ends the
     * forming with no Batch written, and the next pass forms again from what is left. Then the last batch's ref goes,
     * the header and the Attempts are written, and the new batch's ref is set to its tip: a crash at any point leaves
     * no ref but the last batch's.
     */
    private void form(RunToken run, Step.Form form, FaultKind[] step, Attempting attempting, InHand working) {
        Sha mainTip = gather.mainTip();
        Sha onto = mainTip;
        List<Member> members = new ArrayList<>();
        List<Stacking.Ahead> ahead = new ArrayList<>();
        for (EntryId id : form.members()) {
            // a git call failing as its candidate is built is about it
            working.entry = id;
            switch (candidates.build(id, mainTip, onto, ahead)) {
                case Candidates.Built.Refused r -> {
                    bounce(run, id, r.bounce(), step);
                    return;
                }
                case Candidates.Built.Failed f -> {
                    fault(run, f.kind(), id, null, f.detail());
                    return;
                }
                case Candidates.Built.Held h -> {
                    // not its fault: no try, and it waits for the next batch, on the main this one makes
                    journal.append(new JournalRecord.Held(run, clock.instant(), id, h.held().named(), h.held().ahead()));
                    out.println(id + " held for the next batch: " + h.held().named() + " meet " + h.held().ahead());
                }
                case Candidates.Built.Made made -> {
                    members.add(new Member(id, made.candidate(), made.parent(), made.exempt().orElse(null)));
                    ahead.add(new Stacking.Ahead(id, made.paths()));
                    onto = made.candidate();
                }
            }
        }
        // a batch of one - formed so, or what holds left of more - keeps its entry on its faults, so its tries fold alone
        working.entry = members.size() == 1 ? members.getFirst().id() : null;
        repo.names(Gather.BATCH).forEach(name -> repo.deleteRef(Gather.BATCH + name));
        BatchId batch = BatchId.next(clock, random);
        journal.append(new JournalRecord.Batch(run, clock.instant(), batch, mainTip, members, form.alone().orElse(null)));
        working.batch = batch;
        steps.reached(11);
        for (Member m : members) {
            journal.append(new JournalRecord.Attempt(run, clock.instant(), m.id(), m.candidate(), m.parent(), batch));
        }
        steps.reached(5);
        step[0] = FaultKind.VERIFY_TAMPERED;
        if (!repo.createRef(Gather.BATCH + batch, onto)) {
            throw new Git.Failed(Gather.BATCH + batch + " was already set");
        }
        drive(run, batch, mainTip, step, attempting, working);
    }

    /**
     * The batch's steps, as {@link Culprit#next} says them from its own records, until it lands, is charged, is a
     * flake or is over - or a probe ends in a fault, which the next pass takes up as the integrator's back-off and the
     * strikes say. Main is {@code mainTip} throughout: the pass reads it once. A member's withdrawal asked once its
     * search is under way ends the batch before its next probe - a batch of one's confirm - and, in a batch of more than
     * one, before its charge or its landing, for the next pass to settle and re-form the rest. No verdict in a batch of
     * more than one is said once, a fault naming the batch, unless the probe's own fault said it.
     */
    private void drive(RunToken run, BatchId batch, Sha mainTip, FaultKind[] step, Attempting attempting, InHand working) {
        for (int probes = 0; ; probes++) {
            BatchLog log = Batches.of(journal.read()).stream().filter(b -> b.id().equals(Optional.of(batch))).findFirst()
                    .orElseThrow(() -> new IllegalStateException("batch " + batch + " not in the journal it was written to"));
            if (probes > 2 * log.size() + 2) {
                throw new IllegalStateException(probes + " probes of batch " + batch + " of " + log.size() + ": a bug");
            }
            switch (Culprit.next(log, attempting.landed(), mainTip, config.policy())) {
                case Culprit.Next.Probe p -> {
                    // the pass's snapshot read the withdrawals before its first probe; a batch of one's other is its confirm
                    if (probes > 0 && withdrawn(log)) {
                        return;
                    }
                    if (!probed(run, log, p, step, attempting, working)) {
                        return;
                    }
                }
                case Culprit.Next.Land land -> {
                    // a member withdrawn while the batch verified is not pushed: the rest re-form without it
                    if (log.size() == 1 || !withdrawn(log)) {
                        land(run, batch, log.base(), land.members(), step, working);
                    }
                    return;
                }
                case Culprit.Next.Charge charge -> {
                    // a culprit withdrawn mid-search is withdrawn, not charged
                    if (log.size() == 1 || !withdrawn(log)) {
                        charge(run, log, charge, step);
                    }
                    return;
                }
                case Culprit.Next.Flake flake -> {
                    // no one charged: the batch is over, read so at the next step, and its members form again
                    journal.append(new JournalRecord.Flake(run, clock.instant(), flake.candidate(), flake.tests()));
                    out.println("a flake at " + flake.candidate() + ": red whole, passed on " + flake.tests());
                }
                case Culprit.Next.Over over -> {
                    if (over.ending() == Culprit.Ending.ALONE && !(log.records().getLast() instanceof JournalRecord.Fault f
                            && f.inBatch().equals(log.id()))) {
                        fault(run, FaultKind.NO_VERDICT, null, batch, "batch " + batch + " came to no verdict: " + over.why()
                                + "; no one is charged, and its members go next alone");
                    }
                    out.println("batch " + batch + " over: " + over.why());
                    return;
                }
            }
        }
    }

    /** Whether a member of {@code log} has a withdrawal asked: its search ends, said, for the next pass to settle it. */
    private boolean withdrawn(BatchLog log) {
        java.util.Set<EntryId> asked = repo.refs(Gather.WITHDRAW);
        Optional<Member> gone = log.members().stream().filter(m -> asked.contains(m.id())).findFirst();
        gone.ifPresent(m -> out.println(m.id() + " withdrawn mid-search: batch " + log.id().orElseThrow() + " is over"));
        return gone.isPresent();
    }

    /**
     * The verify, watched: at each look the progress file is written for waiters - where the build is and, with a
     * history, the percent done and time left. Gone when the verify ends, which ends with its lines on the task's log.
     */
    private Verifier.Run verify(BatchLog log, Culprit.Next.Probe probe, Attempting attempting) {
        Map<String, String> scope = probe.scope().environment(probe.tests());
        List<EntryId> members = log.members().stream().map(Member::id).toList();
        try {
            return verifier.run(config.worktree(), attempting.cap(), scope, w -> {
                MavenLog maven = MavenLog.of(Verifier.lines(config.verifyLog()));
                watch.writeProgress(new VerifyProgress(log.id(), members, probe.candidate(), w.started(),
                        w.lastLook(), w.lastGrew(), w.bytes(), config.verifyLimits().stall(), attempting.cap(),
                        maven.progress(), VerifyEstimate.of(attempting.expected(), maven,
                        java.time.Duration.between(w.started(), w.lastLook()))));
            });
        } finally {
            watch.clearProgress();
        }
    }

    /**
     * The one fence for a witness step on the outcome path - the ended lines, keeping a pass: one that throws is said,
     * as a fault, every time, and the outcome stands. Not a fallback: what it fences only says or keeps, and decides
     * nothing; and without it a throw there loses a whole verify and throws again on the same log at the retry.
     */
    static void witness(String what, Runnable step, PrintStream out) {
        try {
            step.run();
        } catch (RuntimeException e) {
            out.println("[Fault] the verify's " + what + " not said (" + e + "): the outcome stands");
        }
    }

    /** Every verify that ran ends with its time against expected and its longest quiet, and an [Overrun] past 1.25x. */
    private void ended(Attempting attempting, Sha candidate, Verifier.Watched watched, List<String> lines) {
        witness("time", () -> VerifyEstimate.ended(attempting.expected(), candidate, watched.took(), watched.longestQuiet(),
                VerifyPass.of(lines, clock.instant(), candidate, watched.took())).forEach(out::println), out);
    }

    /**
     * Steps 12, 6 and 13: the Probe journaled, its candidate checked out and verified on its scope, and its Probed -
     * whether it was answered; a fault instead is no answer. An answered probe's log is kept as the batch's next (step
     * 15 within 13). A whole-suite pass is what later verifies are measured against.
     */
    private boolean probed(RunToken run, BatchLog log, Culprit.Next.Probe probe, FaultKind[] step, Attempting attempting,
                           InHand working) {
        Sha candidate = probe.candidate();
        journal.append(new JournalRecord.Probe(run, clock.instant(), candidate, probe.scope(), probe.tests()));
        steps.reached(12);
        if (!tree.run(List.of("checkout", "-q", "-f", "--detach", candidate.value())).ok()
                || !tree.run(List.of("clean", "-q", "-fd")).ok()) {
            fault(run, FaultKind.VERIFY_TAMPERED, working, "the landing worktree could not be put on " + candidate);
            return false;
        }
        Sha before = tree.resolve("HEAD").orElseThrow();
        boolean cleanBefore = clean();
        Verifier.Run verify;
        try {
            verify = verify(log, probe, attempting);
        } catch (Verifier.NoRun e) {
            // no outcome - its log not cleared, its command not started, its log not read: the integrator's; one that
            // ran says its time as any
            e.watched().ifPresent(w -> ended(attempting, candidate, w, List.of()));
            fault(run, FaultKind.VERIFY_NO_RESULT, working, e.getMessage());
            return false;
        } catch (Verifier.NotGone e) {
            // journaled as the kind that ended it: the entry's either way
            ended(attempting, candidate, e.watched(), List.of());
            boolean stalled = e.end() instanceof VerifyEnd.Stalled;
            fault(run, stalled ? FaultKind.VERIFY_STALLED : FaultKind.VERIFY_TIMEOUT, working, "the verify of " + candidate
                    + (stalled ? " stalled" : " ran its cap") + ", and " + e.getMessage());
            throw e;
        }
        Sha after = tree.resolve("HEAD").orElseThrow();
        boolean cleanAfter = clean();
        steps.reached(6);
        ended(attempting, candidate, new Verifier.Watched(verify.took(), verify.longestQuiet()), verify.lines());
        switch (VerifyOutcome.of(verify.lines(), verify.end(), candidate, before, after, cleanBefore, cleanAfter)) {
            case VerifyOutcome.BuildFailed f -> {
                MavenLog maven = MavenLog.of(verify.lines());
                journal.append(new JournalRecord.Probed(run, clock.instant(), false, maven.failed(), maven.skipped(),
                        errors(verify.lines())));
            }
            case Faulted f -> {
                // a misused scope exits 2 saying why in the log, which the fault carries
                String said = verify.lines().stream().filter(l -> l.startsWith("verify.sh: ")).map(l -> "; " + l)
                        .reduce("", String::concat);
                fault(run, f.kind(), working, f.detail() + said);
                return false;
            }
            case VerifyOutcome.Verified v -> {
                journal.append(new JournalRecord.Probed(run, clock.instant(), true, List.of(), List.of(), List.of()));
                if (probe.scope() == Scope.WHOLE) {
                    // a pass is what later verifies are measured against: read from its log once, now
                    witness("pass", () -> VerifyPass.of(verify.lines(), clock.instant(), candidate, verify.took())
                            .ifPresent(watch::addPass), out);
                }
            }
        }
        long earlier = log.records().stream().filter(r -> r instanceof JournalRecord.Probe).count();
        triage.keep(log.id().orElseThrow(), (int) earlier + 1, probe.scope());
        steps.reached(13);
        return true;
    }

    /**
     * Step 7 on: each member's Verified, oldest first - an exempt one saying why it ran nothing - then the push of the
     * last onto the batch's base.
     */
    private void land(RunToken run, BatchId batch, Sha base, List<Member> members, FaultKind[] step, InHand working) {
        if (members.stream().allMatch(m -> m.exemption().isPresent())) {
            // nothing the suite builds or tests: pushed as it is, and kept out of the history the verifies are measured by
            steps.reached(6);
        }
        for (Member m : members) {
            journal.append(new JournalRecord.Verified(run, clock.instant(), m.id(), m.candidate(), m.parent(),
                    m.exemption().orElse(null), batch));
            m.exemption().ifPresent(e -> out.println(m.id() + " " + e));
        }
        pusher.push(run, members.stream().map(Member::id).toList(), members.getLast().candidate(), base, step,
                (r, kind, detail) -> fault(r, kind, working, detail));
    }

    /**
     * The culprit's candidate kept as {@code refs/landing/failed/<id>}, its Failed with its request's items, then its
     * requests' refs - a deletion failing once the record is written is REPO, the run's end. The ref first: a run dead
     * between leaves the batch open, charged again by the next, and a ref with no Failed is pruned. A batch of one's
     * detail is an entry's alone: its red log's last ten ERROR and BUILD lines, a line each.
     */
    private void charge(RunToken run, BatchLog log, Culprit.Next.Charge charge, FaultKind[] step) {
        EntryId id = charge.culprit().id();
        String detail = log.size() > 1 ? charge.detail() : log.records().stream()
                .filter(r -> r instanceof JournalRecord.Probed p && !p.passed()).map(r -> (JournalRecord.Probed) r)
                .reduce((first, second) -> second).map(p -> String.join("\n", p.errors())).orElseThrow();
        triage.charged(id, charge.culprit().candidate());
        journal.append(new JournalRecord.Failed(run, clock.instant(), id, FailReason.BUILD_FAILED, detail,
                gather.requestItems(id)));
        charge.fault().ifPresent(out::println);
        step[0] = FaultKind.REPO;
        deleteRefs(id);
        out.println(id + " failed its verify");
    }

    /** The landing worktree's tracked files as the candidate has them. */
    private boolean clean() {
        return tree.ok("status", "--porcelain", "--untracked-files=no").isBlank();
    }

    /**
     * Bounced: the record, its request's items read first ({@code BounceReason.readsItems}), then the refs - a deletion
     * failing once the record is written is REPO, the run's end.
     */
    private void bounce(RunToken run, EntryId id, Bounce bounce, FaultKind[] step) {
        List<String> items = bounce.reason().readsItems() ? gather.requestItems(id) : List.of();
        journal.append(new JournalRecord.Bounced(run, clock.instant(), id, bounce.reason(), bounce.named(), items));
        step[0] = FaultKind.REPO;
        deleteRefs(id);
        out.println(id + " bounced: " + bounce.reason() + " " + bounce.named());
    }

    /** A fault about what the pass has in hand: its entry, and its batch from the header on. */
    private void fault(RunToken run, FaultKind kind, InHand working, String detail) {
        fault(run, kind, working.entry, working.batch, detail);
    }

    private void fault(RunToken run, FaultKind kind, EntryId id, BatchId batch, String detail) {
        journal.append(new JournalRecord.Fault(run, clock.instant(), kind, id, detail, batch));
        out.println("[Fault] " + kind + (id == null ? "" : " " + id) + ": " + detail);
    }

    private void deleteRefs(EntryId id) {
        repo.deleteRef(Gather.QUEUE + id);
        repo.deleteRef(Gather.WITHDRAW + id);
    }

    /** What a failed verify's log said of its errors, the last ten lines of them. */
    private static List<String> errors(List<String> lines) {
        List<String> errors = lines.stream().filter(l -> l.contains("ERROR") || l.contains("BUILD")).toList();
        return List.copyOf(errors.subList(Math.max(0, errors.size() - 10), errors.size()));
    }
}
