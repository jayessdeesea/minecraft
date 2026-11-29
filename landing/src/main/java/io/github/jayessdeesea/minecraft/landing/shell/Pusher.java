package io.github.jayessdeesea.minecraft.landing.shell;

import io.github.jayessdeesea.minecraft.landing.EntryId;
import io.github.jayessdeesea.minecraft.landing.FaultKind;
import io.github.jayessdeesea.minecraft.landing.Faulted;
import io.github.jayessdeesea.minecraft.landing.JournalRecord;
import io.github.jayessdeesea.minecraft.landing.Landings;
import io.github.jayessdeesea.minecraft.landing.PushOutcome;
import io.github.jayessdeesea.minecraft.landing.RunToken;
import io.github.jayessdeesea.minecraft.landing.Sha;

import java.io.PrintStream;
import java.time.Clock;
import java.util.List;
import java.util.function.Consumer;

/**
 * Pushing a verified batch to main, steps 7 to 10: the push of its last candidate onto its base, a fetch, what main
 * says happened, and the members' request refs deleted once they landed. A batch lands whole, so it is on main when
 * every member is. Faults are said and refs deleted by the run's own, passed in, so the journal's records and the
 * output's lines have one place.
 */
final class Pusher {

    /** The run's fault about a batch: its journal record and its output line. */
    @FunctionalInterface
    interface Fault {
        void say(RunToken run, FaultKind kind, String detail);
    }

    private final Config config;
    private final Git repo;
    private final Gather gather;
    private final Journal journal;
    private final Clock clock;
    private final Steps steps;
    private final PrintStream out;
    private final Consumer<EntryId> deleteRefs;
    private final java.util.Optional<java.nio.file.Path> own;

    /** {@code own} the jar this process runs from, which its push names to the hook. */
    Pusher(Config config, Git repo, Gather gather, Journal journal, Clock clock, Steps steps, PrintStream out,
           Consumer<EntryId> deleteRefs, java.util.Optional<java.nio.file.Path> own) {
        this.config = config;
        this.repo = repo;
        this.gather = gather;
        this.journal = journal;
        this.clock = clock;
        this.steps = steps;
        this.out = out;
        this.deleteRefs = deleteRefs;
        this.own = own;
    }

    /**
     * Steps 8 to 10 for a batch of {@code members}: the push of {@code candidate}, its last, onto {@code base}, a
     * fetch, and what main says happened; {@code fault} says a fault about the batch.
     */
    void push(RunToken run, List<EntryId> members, Sha candidate, Sha base, FaultKind[] step, Fault fault) {
        String named = String.join(", ", members.stream().map(EntryId::value).toList());
        steps.reached(7);
        step[0] = FaultKind.FETCH_FAILED;
        Git.Result push;
        boolean fetchOk;
        boolean onMain = false;
        boolean moved = false;
        try {
            // the hook asks the pushing jar's own may-push, whatever was installed since this run began
            push = own.map(jar -> repo.with(java.util.Map.of("LANDING_JAR", jar.toString()))).orElse(repo).remote()
                    .run(List.of("push", "-q", config.remote(), candidate.value() + ":refs/heads/main"));
        } catch (Children.NotGone e) {
            fault.say(run, FaultKind.FETCH_FAILED, "the push timed out, and " + e.getMessage());
            throw e;
        }
        boolean pushOk = steps.pushReported(push.ok());
        steps.reached(8);
        try {
            fetchOk = repo.remote().run(List.of("fetch", "-q", config.remote(),
                    "+refs/heads/main:refs/remotes/" + config.remote() + "/main")).ok();
            if (fetchOk) {
                Sha tip = gather.mainTip();
                Landings landed = gather.landings(tip);
                onMain = members.stream().allMatch(m -> landed.of(m).isPresent());
                moved = !tip.equals(base);
            }
        } catch (Git.Failed e) {
            // the fetch and the look at main are one observation: either failing is the push's "fetch fails"
            fetchOk = false;
        } catch (Children.NotGone e) {
            fault.say(run, FaultKind.FETCH_FAILED, "the fetch after the push timed out, and " + e.getMessage());
            throw e;
        }
        switch (PushOutcome.of(pushOk, fetchOk, onMain, moved)) {
            case PushOutcome.Landed l -> out.println(named + " landed as " + candidate);
            case PushOutcome.Halt h -> {
                journal.append(new JournalRecord.Halted(run, clock.instant(), h.reason() + ": " + named));
                return;
            }
            case Faulted f -> {
                fault.say(run, f.kind(), f.detail() + (push.ok() ? "" : ": " + push.err().strip()));
                return;
            }
        }
        steps.reached(9);
        step[0] = FaultKind.REPO;
        members.forEach(deleteRefs);
        steps.reached(10);
    }
}
