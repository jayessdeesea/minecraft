package io.github.jayessdeesea.minecraft.landing;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What a batch does next, from its own records, where entries landed, main's tip and the operator's policy
 * (backlog/landing-batches.md, recommendations 2 to 4 and 10). Its tip is verified with the whole suite; a pass lands
 * every member, and a batch whose every member is exempt lands with no probe. A red naming failing classes is rerun on
 * them when the policy confirms: a pass then is a flake, and the batch is over, its members queued again. A red that
 * stands is bisected over the members' prefixes on those classes - on a build when the red named none, once the tip
 * is shown not to build - and the first red prefix's last member is the culprit, charged alone: a red there on other
 * classes is red all the same. A batch of one has nothing to bisect, so a red is charged at once, as an entry alone
 * always was, but for the confirm. Whether the run that took a batch past its whole red confirmed is read from the probe
 * after it - the tip rerun on the failing classes is the confirm, which no bisect probes - so a batch formed under
 * either setting reads under the other; with nothing after the red, the setting now decides.
 *
 * <p>A batch's records are read in order and the first that ends it stands: a charge, a withdrawal, a flake, or a probe
 * with no verdict - the watchdog's end, a run that died mid-probe, a red tip that builds. A record after that, such as a
 * member withdrawn once the batch was over, is not read as part of the search. With no verdict a batch of more than one
 * charges no one, and its members go next alone, where red is final; a batch of one queues again, keeping today's
 * strikes and tries. An integrator's fault on a probe asks the same probe again: the back-off and the halt at three are
 * the integrator's. Main moved under a batch none of whose members is on it ends the batch too, charging no one.
 */
public final class Culprit {

    private Culprit() {
    }

    /** Why a batch is over: what its next forming makes of its members. */
    public enum Ending {
        /** Every member on main. */
        LANDED,
        /** Its culprit's charge is written; the rest queue again. */
        CHARGED,
        /** A member bounced: an entry alone written before batches. */
        BOUNCED,
        /** A member withdrawn mid-search; the rest queue again. */
        WITHDRAWN,
        /** Its flake is written; its members queue again. */
        FLAKE,
        /** No verdict in a batch of more than one: its members go next alone. */
        ALONE,
        /** No verdict in a batch of one: its entry queues again, as an attempt with no outcome always did. */
        AGAIN,
        /** Main moved and none of its members is on it: re-formed on the new main. */
        MAIN_MOVED
    }

    /** The batch's next step: one for the shell to carry out and journal, or that it is over. */
    public sealed interface Next {
        /** Write a {@code Probe} and verify {@code candidate} on {@code scope}, the {@code tests} named for TESTS. */
        record Probe(Sha candidate, Scope scope, List<String> tests) implements Next {
            public Probe {
                tests = List.copyOf(tests);
            }
        }

        /** Write each member's {@code Verified}, oldest first, and push the last onto the base. */
        record Land(List<Member> members) implements Next {
            public Land {
                members = List.copyOf(members);
            }
        }

        /** Write {@code culprit}'s {@code Failed} with {@code detail}, and with {@code fault}, a {@code [Fault]}. */
        record Charge(Member culprit, String detail, Optional<String> fault) implements Next {
        }

        /** Write the {@code Flake}: {@code candidate} red whole, passed on {@code tests}. */
        record Flake(Sha candidate, List<String> tests) implements Next {
            public Flake {
                tests = List.copyOf(tests);
            }
        }

        /** Nothing to write: the batch is over. */
        record Over(Ending ending, String why) implements Next {
        }
    }

    /**
     * Refuses, loud, a batch some but not all of whose members are on main, and a probe the search would not have
     * asked: records it cannot have written, so nothing it decides from them can be trusted.
     */
    public static Next next(BatchLog batch, Landings landed, Sha mainTip, Policy policy) {
        List<Member> members = batch.members();
        long on = members.stream().filter(m -> landed.of(m.id()).filter(m.candidate()::equals).isPresent()).count();
        if (on == members.size()) {
            return new Next.Over(Ending.LANDED, "every member on main");
        }
        if (on > 0) {
            throw new IllegalStateException("batch " + batch.id() + " has " + on + " of its " + members.size()
                    + " members on main: a batch lands whole");
        }
        Search search = new Search(batch, policy);
        List<JournalRecord> records = batch.records();
        for (int i = 0; i < records.size(); i++) {
            Optional<Next.Over> over = switch (records.get(i)) {
                case JournalRecord.Failed f -> Optional.of(new Next.Over(Ending.CHARGED, f.id() + " charged: " + f.detail()));
                case JournalRecord.Bounced b -> Optional.of(new Next.Over(Ending.BOUNCED, b.id() + " bounced: " + b.reason()));
                case JournalRecord.Withdrawn w -> Optional.of(new Next.Over(Ending.WITHDRAWN, w.id() + " withdrawn"));
                case JournalRecord.Flake f -> Optional.of(new Next.Over(Ending.FLAKE, "a flake at " + f.candidate()));
                case JournalRecord.Probe p -> {
                    ProbeOutcome outcome = ProbeOutcome.of(i + 1 < records.size() ? Optional.of(records.get(i + 1))
                            : Optional.empty());
                    if (outcome.answered()) {
                        i++;
                    }
                    yield search.answer(p, outcome);
                }
                default -> Optional.empty();
            };
            if (over.isPresent()) {
                return over.get();
            }
        }
        if (!mainTip.equals(batch.base())) {
            return new Next.Over(Ending.MAIN_MOVED, "main at " + mainTip + ", not the base " + batch.base());
        }
        return search.due;
    }

    /**
     * The search as its probes have taken it: the step {@code due}, and in a bisect the prefixes known to pass
     * ({@code good}, 0 for the base) and to be red ({@code bad}), on {@code scope} and {@code tests}.
     */
    private static final class Search {
        final List<Member> members;
        final boolean alone;
        final Policy policy;
        final Map<Sha, String> reds = new HashMap<>();
        Next due;
        Phase phase = Phase.WHOLE;
        /** The tip's whole red while the probe after it is unread, when either setting of the confirm asks one. */
        ProbeOutcome.Red confirmable;
        Scope scope;
        List<String> tests = List.of();
        int good;
        int bad;

        private enum Phase { WHOLE, CONFIRM, BUILD, BISECT }

        Search(BatchLog batch, Policy policy) {
            this.members = batch.members();
            this.alone = !batch.records().isEmpty() && batch.records().getFirst() instanceof JournalRecord.Batch b
                    && b.alone() != null;
            this.policy = policy;
            this.due = members.stream().allMatch(m -> m.exemption().isPresent()) ? new Next.Land(members)
                    : probe(tip(), Scope.WHOLE, List.of());
        }

        /** The search after probe {@code p} came to {@code outcome}; the over it comes to, if it ends the batch. */
        Optional<Next.Over> answer(JournalRecord.Probe p, ProbeOutcome outcome) {
            if (!asked(p) && confirmable != null) {
                // the step after a whole red is the confirm's setting when the batch ran it, which may not be today's:
                // read as the other setting would have it, so turning the confirm on or off strands no batch
                whole(confirmable, !policy.confirm());
            }
            confirmable = null;
            if (!asked(p)) {
                throw new IllegalStateException("a probe of " + p.candidate() + " on " + p.scope() + " " + p.tests()
                        + " where " + due + " was due");
            }
            switch (outcome) {
                case ProbeOutcome.Passed passed -> passed();
                case ProbeOutcome.Red red -> {
                    reds.put(p.candidate(), "red at " + p.candidate() + " on " + p.scope()
                            + (p.tests().isEmpty() ? "" : " " + p.tests()) + ", failing " + red.failing() + ": "
                            + String.join("; ", red.errors()));
                    red(red);
                }
                case ProbeOutcome.Ended ended when ended.kind().blame() != FaultKind.Blame.ENTRY -> {
                }
                case ProbeOutcome.Ended ended -> {
                    return Optional.of(noVerdict("the probe of " + p.candidate() + " ended " + ended.kind()));
                }
                case ProbeOutcome.NoOutcome none -> {
                    return Optional.of(noVerdict("the run ended mid-probe of " + p.candidate()));
                }
            }
            return due instanceof Next.Over o ? Optional.of(o) : Optional.empty();
        }

        private void passed() {
            switch (phase) {
                case WHOLE -> due = new Next.Land(members);
                case CONFIRM -> due = new Next.Flake(tip(), tests);
                case BUILD -> due = new Next.Over(Ending.ALONE, "the tip, red naming no failing class, builds: no verdict");
                case BISECT -> {
                    good = (good + bad) >>> 1;
                    step();
                }
            }
        }

        private boolean asked(JournalRecord.Probe p) {
            return due instanceof Next.Probe want && want.equals(new Next.Probe(p.candidate(), p.scope(), p.tests()));
        }

        private void red(ProbeOutcome.Red red) {
            switch (phase) {
                case WHOLE -> {
                    whole(red, policy.confirm());
                    // a red the confirm would rerun, or the setting off would not: what follows says which ran
                    confirmable = alone || red.failing().isEmpty() ? null : red;
                }
                case CONFIRM -> bisect(Scope.TESTS, tests);
                case BUILD -> bisect(Scope.BUILD, List.of());
                case BISECT -> {
                    bad = (good + bad) >>> 1;
                    step();
                }
            }
        }

        /** The step after the tip's whole red, {@code confirm} whether a red naming failing classes is rerun on them. */
        private void whole(ProbeOutcome.Red red, boolean confirm) {
            if (members.size() == 1 && (alone || !confirm || red.failing().isEmpty())) {
                charge(0);
            } else if (red.failing().isEmpty()) {
                phase = Phase.BUILD;
                due = probe(tip(), Scope.BUILD, List.of());
            } else if (confirm) {
                phase = Phase.CONFIRM;
                tests = red.failing();
                due = probe(tip(), Scope.TESTS, tests);
            } else {
                bisect(Scope.TESTS, red.failing());
            }
        }

        private void bisect(Scope on, List<String> classes) {
            phase = Phase.BISECT;
            scope = on;
            tests = classes;
            good = 0;
            bad = members.size();
            step();
        }

        /** The middle prefix next, or, when the first red one is found, its last member charged. */
        private void step() {
            if (bad == good + 1) {
                charge(bad - 1);
            } else {
                due = probe(members.get(((good + bad) >>> 1) - 1).candidate(), scope, tests);
            }
        }

        private void charge(int k) {
            Member culprit = members.get(k);
            String why = reds.getOrDefault(culprit.candidate(), reds.get(tip()));
            due = new Next.Charge(culprit, why, culprit.exemption().map(e -> "[Fault] " + culprit.id() + " charged, yet "
                    + "exempt (" + e + "): the exemption's list is wrong"));
        }

        private Next.Over noVerdict(String why) {
            return members.size() > 1 ? new Next.Over(Ending.ALONE, why) : new Next.Over(Ending.AGAIN, why);
        }

        private Sha tip() {
            return members.getLast().candidate();
        }

        private static Next.Probe probe(Sha candidate, Scope scope, List<String> tests) {
            return new Next.Probe(candidate, scope, tests);
        }
    }
}
