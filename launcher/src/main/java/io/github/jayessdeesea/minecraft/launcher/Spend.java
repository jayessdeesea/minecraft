package io.github.jayessdeesea.minecraft.launcher;

import java.util.List;
import java.util.Map;

/**
 * A session's spend against the token cap (backlog/watches.md, Questions 19 to 21): its own context at its last turn
 * plus each of its agents' at theirs - the measure an agent's completion reports, so the cap and the agent ledger are in
 * one unit. A resumed agent is one transcript, so it is counted once, at its last turn.
 */
public record Spend(long own, List<AgentSpend> agents) {

    /** The token cap on a session: one whole re-design's agents fit under it, a second doesn't (Question 3). */
    public static final long CAP = 1_500_000;

    public enum Verdict {
        GO("go"),
        STOP("stop");

        private final String word;

        Verdict(String word) {
            this.word = word;
        }

        public String word() {
            return word;
        }
    }

    public Spend {
        agents = List.copyOf(agents);
    }

    /**
     * The spend of a session whose transcript gave {@code session} and whose agents' gave {@code agents}, each by its
     * name: each its last entry's context - which is the last turn's, whatever ids came before - a transcript with no
     * turn none.
     */
    public static Spend of(List<Turn> session, Map<String, List<Turn>> agents) {
        return new Spend(last(session), agents.entrySet().stream().map(e -> new AgentSpend(e.getKey(), last(e.getValue()))).toList());
    }

    private static long last(List<Turn> turns) {
        return turns.isEmpty() ? 0 : turns.getLast().context();
    }

    public long agentsTotal() {
        return agents.stream().mapToLong(AgentSpend::tokens).sum();
    }

    public long total() {
        return own + agentsTotal();
    }

    /** What is left under {@code cap}: negative once a session has overrun it, as it may by the one agent it started. */
    public long left(long cap) {
        return cap - total();
    }

    /** Go while the total is under {@code cap}; at or past it, stop: no agent is started. */
    public Verdict verdict(long cap) {
        return total() < cap ? Verdict.GO : Verdict.STOP;
    }

    /** {@code go: spent N of CAP - own X, agents Y (n)}: what {@code launch.sh spend} prints. */
    public String line(long cap) {
        return verdict(cap).word() + ": spent " + total() + " of " + cap + " - own " + own + ", agents " + agentsTotal() + " (" + agents.size() + ")";
    }
}
