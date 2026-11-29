package io.github.jayessdeesea.minecraft.landing;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

/**
 * The integrator's decision, one step at a time. In order: halted, attempt
 * nothing; settle what is settled - landed on main, recorded, withdrawn, or over a cap; wait out an integrator fault's
 * back-off; take up a batch an earlier pass left open - a crash, a fault, a back-off - where its records leave it;
 * form a batch of one of an entry attempted alone with no outcome, a flake aside; form the batch {@link Forming#pick}
 * picks from the queue under the operator's {@link Policy}; else idle. A batch of one left open is formed anew on main
 * as it is then, as an attempt with no outcome always was, so its entry's tries and strikes fold as they did alone -
 * but past its whole red into the flake confirm, where it is taken up, its whole verify spent; with the largest batch 1
 * every batch is one, so the queue is as it was before batches but for the confirm. A batch
 * of more than one is formed anew only when it has no probe yet, nothing spent on it; once over, its members are
 * picked again with the rest of the queue, alone where its end says so. An entry is
 * charged only for what is its own: it fails at its fifth try ({@link Entries#tries}), its second verify the watchdog
 * ended - stalled or at the cap, the later one's reason - or the third time main moves under its push. The integrator's own faults are bounded by a halt, never by failing entries:
 * three running, a fetch's aside, halt the queue until the operator resumes it.
 */
public final class Integrator {

    static final int MOST_ATTEMPTS = 5;
    /** The verifies the watchdog may end, stalled or at the cap, before the entry fails: the two share the strikes. */
    static final int MOST_ENDED_VERIFIES = 2;
    static final int MOST_MAIN_MOVES = 3;
    /** The integrator's faults running, a fetch's aside, that halt the queue. */
    static final int MOST_INTEGRATOR_FAULTS = 3;
    /** The wait after the first, second and any later integrator fault running. */
    static final List<Duration> BACKOFF = List.of(Duration.ofMinutes(5), Duration.ofMinutes(10), Duration.ofMinutes(20));

    private Integrator() {
    }

    public static Step next(Snapshot snapshot, Policy policy) {
        Optional<JournalRecord.Halted> halted = halted(snapshot.journal());
        if (halted.isPresent()) {
            return new Step.Halt(halted.get().reason(), false);
        }
        Streak streak = Streak.of(snapshot.journal(), snapshot.landed());
        if (streak.running() >= MOST_INTEGRATOR_FAULTS) {
            JournalRecord.Fault f = streak.lastHalting();
            return new Step.Halt(streak.running() + " integrator faults running, the last " + f.kind() + " about "
                    + f.entry().map(EntryId::value).or(() -> f.inBatch().map(b -> "batch " + b)).orElse("no entry") + ": "
                    + f.detail(), true);
        }
        TreeSet<EntryId> asked = new TreeSet<>(snapshot.queued());
        asked.addAll(snapshot.withdrawals());
        for (EntryId id : asked) {
            Optional<Step.Settle> settle = settle(id, snapshot);
            if (settle.isPresent()) {
                return settle.get();
            }
        }
        if (streak.faults() > 0) {
            Instant until = streak.last().plus(BACKOFF.get(Math.min(streak.faults(), BACKOFF.size()) - 1));
            if (snapshot.now().isBefore(until)) {
                return new Step.Idle(Optional.of(until));
            }
        }
        TreeSet<EntryId> queued = new TreeSet<>(snapshot.queued());
        List<BatchLog> batches = Batches.of(snapshot.journal());
        if (!batches.isEmpty() && resumes(batches.getLast(), snapshot, policy)) {
            return new Step.Resume(batches.getLast().id().orElseThrow());
        }
        Map<EntryId, String> alone = Forming.alone(batches, snapshot.landed(), policy, snapshot.changed());
        for (EntryId id : queued) {
            if (Entries.state(id, snapshot.journal(), snapshot.landed()) instanceof EntryState.Verifying
                    && (policy.max() == 1 || lastAlone(id, batches))) {
                // taken up first, as it always was: an entry attempted alone, or any while batching is off
                return new Step.Form(List.of(id), Optional.ofNullable(alone.get(id)));
            }
        }
        List<Forming.Queued> asQueued = queued.stream().map(id -> new Forming.Queued(id,
                Optional.ofNullable(snapshot.changed().get(id)).flatMap(Exemption::of))).toList();
        return switch (Forming.pick(asQueued, alone, policy.max())) {
            case Forming.Pick.Idle idle -> new Step.Idle(Optional.empty());
            case Forming.Pick.Stack stack -> new Step.Form(stack.members(), stack.alone());
        };
    }

    /**
     * Whether batch {@code last} is taken up where it was. One of more than one, while batching is on: once it has a
     * probe - before one nothing is spent, so it is formed again with whoever queued since - and while
     * {@link Culprit#next} on main as it is now says a step to take, or says no verdict that no fault naming the batch
     * has said yet. One of one, at any largest batch, only past its whole red with failing classes: the confirm due,
     * answered or faulted by the integrator, and what it comes to not yet written - the whole verify is spent, and a new
     * attempt would spend it again. Any other batch of one left open is formed again, as an attempt with no outcome
     * always was.
     */
    private static boolean resumes(BatchLog last, Snapshot snapshot, Policy policy) {
        if (last.size() == 1 ? !confirming(last, snapshot, policy)
                : policy.max() == 1 || last.records().stream().noneMatch(r -> r instanceof JournalRecord.Probe)) {
            return false;
        }
        // its own records first: only a batch they leave open asks where main is
        Culprit.Next next = Culprit.next(last, snapshot.landed(), last.base(), policy);
        if (!(next instanceof Culprit.Next.Over over)) {
            return snapshot.main().orElseThrow(() -> new IllegalStateException("batch " + last.id().orElseThrow()
                    + " of " + last.size() + " is open and the snapshot has no word on main to resume it on"))
                    .equals(last.base());
        }
        JournalRecord said = last.records().getLast();
        return over.ending() == Culprit.Ending.ALONE
                && !(said instanceof JournalRecord.Fault f && f.inBatch().equals(last.id()));
    }

    /** Whether batch of one {@code one} is past its whole red into the confirm, and not over ({@link #resumes}). */
    private static boolean confirming(BatchLog one, Snapshot snapshot, Policy policy) {
        Culprit.Next next = Culprit.next(one, snapshot.landed(), one.base(), policy);
        // a batch of one has nothing to bisect: any probe of it on named tests is its confirm
        return next instanceof Culprit.Next.Probe p && p.scope() == Scope.TESTS || !(next instanceof Culprit.Next.Over)
                && one.records().stream().anyMatch(r -> r instanceof JournalRecord.Probe p && p.scope() == Scope.TESTS);
    }

    /**
     * Whether entry {@code id}'s last batch was of one - its try alone - and not a flake, or it is in none. A flake is
     * over, no one's: its entry is picked again with the rest of the queue.
     */
    private static boolean lastAlone(EntryId id, List<BatchLog> batches) {
        for (int i = batches.size() - 1; i >= 0; i--) {
            if (batches.get(i).member(id).isPresent()) {
                return batches.get(i).size() == 1
                        && batches.get(i).records().stream().noneMatch(r -> r instanceof JournalRecord.Flake);
            }
        }
        return true;
    }

    private static Optional<Step.Settle> settle(EntryId id, Snapshot snapshot) {
        List<JournalRecord> journal = snapshot.journal();
        EntryState state = Entries.state(id, journal, snapshot.landed());
        if (state.settled()) {
            return Optional.of(new Step.Settle(id, state, false));
        }
        if (snapshot.withdrawals().contains(id)) {
            return Optional.of(new Step.Settle(id, new EntryState.Withdrawn(), true));
        }
        if (Entries.faults(id, FaultKind.VERIFY_TIMEOUT, journal) + Entries.faults(id, FaultKind.VERIFY_STALLED, journal)
                >= MOST_ENDED_VERIFIES) {
            boolean stalledLast = Entries.lastFault(id, java.util.Set.of(FaultKind.VERIFY_TIMEOUT, FaultKind.VERIFY_STALLED),
                    journal).map(f -> f.kind() == FaultKind.VERIFY_STALLED).orElseThrow();
            return failed(id, stalledLast ? FailReason.STALLED : FailReason.TIMED_OUT);
        }
        if (Entries.faults(id, FaultKind.OUTSIDE_PUSH, journal) >= MOST_MAIN_MOVES) {
            return failed(id, FailReason.MAIN_MOVED);
        }
        if (Entries.tries(id, journal) >= MOST_ATTEMPTS) {
            return failed(id, FailReason.ATTEMPTS);
        }
        return Optional.empty();
    }

    /** How long a kill is given to prove its tree gone (the job's ten seconds). */
    static final Duration KILL = Duration.ofSeconds(10);
    /** How long the thread dumps before a watchdog's kill may take in all, each JVM's twenty seconds within it. */
    public static final Duration DUMPS = Duration.ofMinutes(1);
    /** What a run keeps in hand past its last attempt's worst case. */
    static final Duration BUDGET_MARGIN = Duration.ofMinutes(5);

    /**
     * Whether a run may start another attempt: only while what has gone ({@code elapsed}), and the attempt's worst case -
     * a whole verify at {@code verifyTimeout}, its thread dumps and kill, a push and the fetch after it each at their remote time - and a
     * margin, fit the run's {@code budget}. The task's own time limit is the budget and a margin, so a run is never
     * stopped mid-push; out of budget, it ends and the next start takes up the queue.
     */
    public static boolean budgetAllows(Duration elapsed, Duration verifyTimeout, Duration remoteTimeout, Duration budget) {
        return cap(elapsed, Optional.empty(), verifyTimeout, remoteTimeout, budget).isPresent();
    }

    /** A verify's cap, and, when what the run had left held it below what the history asked, the line that says so. */
    public record Cap(Duration cap, Optional<String> held) {
    }

    /**
     * The attempt's verify cap, decided at the check from what the run has left (operator's decision 4, amended): the
     * larger of {@code floor} ({@code verify.timeout.minutes}) and twice the expected total, if the history has one -
     * held to what is left of the {@code budget} after {@code elapsed}, the dumps and the kill, two remote calls and the margin. An
     * attempt starts if and only if that is at least the floor: none, and the next start takes up the queue.
     * {@link #budgetAllows} is this with no history.
     */
    public static Optional<Cap> cap(Duration elapsed, Optional<Duration> expected, Duration floor, Duration remoteTimeout,
                                    Duration budget) {
        Duration wanted = expected.map(e -> e.multipliedBy(2)).filter(twice -> twice.compareTo(floor) > 0).orElse(floor);
        Duration left = budget.minus(elapsed).minus(leastBudget(Duration.ZERO, remoteTimeout));
        if (left.compareTo(floor) < 0) {
            return Optional.empty();
        }
        if (wanted.compareTo(left) <= 0) {
            return Optional.of(new Cap(wanted, Optional.empty()));
        }
        return Optional.of(new Cap(left, Optional.of("the verify cap 2 x " + Span.of(expected.orElseThrow()) + " = "
                + Span.of(wanted) + " is held to " + Span.of(left) + " by what is left of the run budget " + Span.of(budget)
                + ", " + Span.of(elapsed) + " gone")));
    }

    /** One attempt's worst case and the margin: a budget below it has room for no attempt, and is refused. */
    public static Duration leastBudget(Duration verifyTimeout, Duration remoteTimeout) {
        return verifyTimeout.plus(DUMPS).plus(KILL).plus(remoteTimeout.multipliedBy(2)).plus(BUDGET_MARGIN);
    }

    /**
     * Whether a run should start at all: not while the journal ends in failed fetches or a pass's own git failures
     * (REPO) whose back-off is still running - an offline machine's, or a broken repository's, every scheduled start
     * would journal another. The run that is not due exits writing nothing.
     */
    public static boolean runDue(List<JournalRecord> journal, Instant now) {
        int failed = 0;
        Instant last = null;
        for (int i = journal.size() - 1; i >= 0; i--) {
            if (!(journal.get(i) instanceof JournalRecord.Fault f
                    && (f.kind() == FaultKind.FETCH_FAILED || f.kind() == FaultKind.REPO))) {
                break;
            }
            failed++;
            if (last == null) {
                last = f.at();
            }
        }
        return failed == 0 || !now.isBefore(last.plus(BACKOFF.get(Math.min(failed, BACKOFF.size()) - 1)));
    }

    /**
     * The halt a pass's own failure brings, read from the journal alone, where main cannot be: three integrator faults
     * running, a fetch's aside, since a Verified or a Resumed, and no halt already in force. Each Verified is taken as
     * landed, so this halts no sooner than {@link #next} would.
     */
    public static Optional<String> haltDue(List<JournalRecord> journal) {
        if (halted(journal).isPresent()) {
            return Optional.empty();
        }
        java.util.Map<EntryId, Sha> verified = new java.util.HashMap<>();
        journal.forEach(r -> {
            if (r instanceof JournalRecord.Verified v) {
                verified.put(v.id(), v.candidate());
            }
        });
        Streak streak = Streak.of(journal, new Landings(verified));
        return streak.running() >= MOST_INTEGRATOR_FAULTS
                ? Optional.of(streak.running() + " integrator faults running, the last " + streak.lastHalting().kind() + ": "
                + streak.lastHalting().detail()) : Optional.empty();
    }

    /** The halt in force: the last {@code Halted} with no {@code Resumed} after it. Every waiter reads it as exit 4. */
    public static Optional<JournalRecord.Halted> halted(List<JournalRecord> journal) {
        JournalRecord.Halted halted = null;
        for (JournalRecord record : journal) {
            if (record instanceof JournalRecord.Halted h) {
                halted = h;
            } else if (record instanceof JournalRecord.Resumed) {
                halted = null;
            }
        }
        return Optional.ofNullable(halted);
    }

    private static Optional<Step.Settle> failed(EntryId id, FailReason reason) {
        return Optional.of(new Step.Settle(id, new EntryState.Failed(reason), true));
    }

    /**
     * Two counts of the integrator's faults. For the back-off, every one since the queue last got anywhere - an entry
     * settled, an entry's own fault, a verified candidate on main, the operator's resume - and the last one's time.
     * For the halt, those but a fetch's since a verified candidate was found on main or the operator resumed: a settle,
     * a bounce or an entry's fault does not break that run, and the last of them names the halt. Main moving under a
     * batch's push, which names no entry, counts toward the halt but not the back-off: it is no one's, and the batch
     * re-forms at once on the new main.
     */
    private record Streak(int faults, Instant last, int running, JournalRecord.Fault lastHalting) {

        static Streak of(List<JournalRecord> journal, Landings landed) {
            int faults = 0;
            Instant last = null;
            int running = 0;
            JournalRecord.Fault lastHalting = null;
            for (JournalRecord record : journal) {
                switch (record) {
                    case JournalRecord.Fault f when f.kind() == FaultKind.OUTSIDE_PUSH && f.entry().isEmpty() -> {
                        // main moved under a batch's push: no member's, so no strike; three running halt (decision 10)
                        running++;
                        lastHalting = f;
                    }
                    case JournalRecord.Fault f when f.kind().blame() == FaultKind.Blame.INTEGRATOR -> {
                        faults++;
                        last = f.at();
                        if (f.kind() != FaultKind.FETCH_FAILED) {
                            running++;
                            lastHalting = f;
                        }
                    }
                    case JournalRecord.Fault f when f.kind().blame() == FaultKind.Blame.ENTRY -> faults = 0;
                    case JournalRecord.Verified v when landed(v, landed) -> {
                        faults = 0;
                        running = 0;
                    }
                    case JournalRecord.Resumed r -> {
                        faults = 0;
                        running = 0;
                    }
                    default -> {
                        if (record.settles()) {
                            faults = 0;
                        }
                    }
                }
            }
            return new Streak(faults, last, running, lastHalting);
        }

        private static boolean landed(JournalRecord.Verified verified, Landings landed) {
            return landed.of(verified.id()).filter(verified.candidate()::equals).isPresent();
        }
    }
}
