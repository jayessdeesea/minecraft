package io.github.jayessdeesea.minecraft.landing;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

/**
 * {@code landing state <id>}'s view of each batch the entry was a member of, oldest first: the batch's members and what
 * became of each, its probes in order - scope, tests, answer and the kept log's path - a flake if it was one, and, for
 * the culprit it charged, the line that reproduces it. An entry from before batches was in none, and gets no lines.
 */
public final class BatchView {

    private BatchView() {
    }

    /**
     * The lines for {@code id}; {@code kept} the path of a batch's log of a name ({@link Triage#logName}), if it is kept;
     * {@code verify} the verify's command as a reproduce line runs it.
     */
    public static List<String> lines(EntryId id, List<JournalRecord> journal, Landings landed,
                                     BiFunction<BatchId, String, Optional<String>> kept, String verify) {
        List<BatchLog> batches = Batches.of(journal);
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < batches.size(); i++) {
            BatchLog batch = batches.get(i);
            if (batch.id().isPresent() && batch.member(id).isPresent()) {
                lines.addAll(batch(batch, i + 1 < batches.size(), landed, kept, verify));
            }
        }
        return lines;
    }

    private static List<String> batch(BatchLog batch, boolean later, Landings landed,
                                      BiFunction<BatchId, String, Optional<String>> kept, String verify) {
        List<String> lines = new ArrayList<>();
        lines.add("batch " + batch.id().orElseThrow() + " on " + batch.base() + ", " + batch.size()
                + (batch.size() == 1 ? " member:" : " members:"));
        String over = over(batch, later).orElse("in the search");
        for (Member m : batch.members()) {
            lines.add("  " + m.id() + " as " + m.candidate() + ": " + fate(batch, m, landed, over));
        }
        List<JournalRecord> records = batch.records();
        int n = 0;
        for (int i = 0; i < records.size(); i++) {
            if (records.get(i) instanceof JournalRecord.Probe p) {
                n++;
                ProbeOutcome outcome = ProbeOutcome.of(i + 1 < records.size() ? Optional.of(records.get(i + 1))
                        : Optional.empty());
                Optional<String> log = kept.apply(batch.id().orElseThrow(), Triage.logName(n, p.scope()));
                lines.add("  probe " + n + " " + p.scope().word() + (p.tests().isEmpty() ? "" : " " + p.tests()) + ": "
                        + answer(outcome) + log.map(l -> " - log " + l).orElse(" - no log kept"));
            } else if (records.get(i) instanceof JournalRecord.Flake f) {
                lines.add("  a flake at " + f.candidate() + ": passed on " + f.tests() + "; no one charged");
            }
        }
        culprit(batch).ifPresent(c -> reproduction(batch, c, verify).ifPresent(r ->
                lines.add("  reproduce " + c.id() + ": " + r.command())));
        return lines;
    }

    /**
     * Why the members not landed, charged or withdrawn queued again, once the batch is over - {@code later}, another
     * formed after it; none while it is open, in the search.
     */
    static Optional<String> over(BatchLog batch, boolean later) {
        if (batch.records().stream().anyMatch(r -> r instanceof JournalRecord.Flake)) {
            return Optional.of("queued again: a flake");
        }
        if (Triage.noVerdict(batch).isPresent()) {
            return Optional.of("queued again alone: no verdict");
        }
        if (culprit(batch).isPresent()) {
            return Optional.of("queued again, uncharged");
        }
        return later ? Optional.of("queued again") : Optional.empty();
    }

    private static String fate(BatchLog batch, Member m, Landings landed, String over) {
        Optional<Sha> on = landed.of(m.id());
        if (on.filter(m.candidate()::equals).isPresent()) {
            return "landed as " + on.get();
        }
        for (JournalRecord r : batch.records()) {
            if (r instanceof JournalRecord.Failed f && f.id().equals(m.id())) {
                return f.reason() == FailReason.BUILD_FAILED ? "charged" : "failed: " + f.reason();
            }
            if (r instanceof JournalRecord.Withdrawn w && w.id().equals(m.id())) {
                return "withdrawn";
            }
        }
        boolean verified = batch.records().stream().anyMatch(r -> r instanceof JournalRecord.Verified v && v.id().equals(m.id()));
        return verified ? "verified, not on main" : over;
    }

    private static String answer(ProbeOutcome outcome) {
        return switch (outcome) {
            case ProbeOutcome.Passed p -> "passed";
            case ProbeOutcome.Red r when r.failing().isEmpty() -> "red, did not build";
            case ProbeOutcome.Red r -> "red, failing " + r.failing();
            case ProbeOutcome.Ended e -> "no answer: " + e.kind();
            case ProbeOutcome.NoOutcome none -> "no answer";
        };
    }

    /** The member the batch charged on a probe, if it charged one. */
    static Optional<Member> culprit(BatchLog batch) {
        return batch.records().stream().filter(r -> r instanceof JournalRecord.Failed f && f.reason() == FailReason.BUILD_FAILED)
                .map(r -> ((JournalRecord.Failed) r).id()).findFirst().flatMap(batch::member);
    }

    /**
     * What reproduces a culprit: the classes its last red probe failed - none when it named none - and the command that
     * checks its candidate out and verifies on those classes, or on the build alone when there are none.
     */
    public record Reproduction(List<String> failing, String command) {
        public Reproduction {
            failing = List.copyOf(failing);
        }
    }

    /**
     * The culprit's reproduction, from its last red probe in {@code batch}; none if no probe of its candidate was red.
     * The one home of the reproduce line and its failing classes: {@code state <id>} and {@code state --json} both read it.
     */
    public static Optional<Reproduction> reproduction(BatchLog batch, Member culprit, String verify) {
        List<JournalRecord> records = batch.records();
        Optional<ProbeOutcome.Red> red = Optional.empty();
        for (int i = 0; i + 1 < records.size(); i++) {
            if (records.get(i) instanceof JournalRecord.Probe p && p.candidate().equals(culprit.candidate())
                    && ProbeOutcome.of(Optional.of(records.get(i + 1))) instanceof ProbeOutcome.Red r) {
                red = Optional.of(r);
            }
        }
        return red.map(r -> {
            Map<String, String> env = r.failing().isEmpty() ? Scope.BUILD.environment(List.of())
                    : Scope.TESTS.environment(r.failing());
            String set = env.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining(" "));
            return new Reproduction(r.failing(), "git checkout " + culprit.candidate() + " && " + set + " " + verify);
        });
    }
}
