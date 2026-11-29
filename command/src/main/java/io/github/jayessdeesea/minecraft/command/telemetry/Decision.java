package io.github.jayessdeesea.minecraft.command.telemetry;

import java.util.List;
import java.util.Map;

/**
 * One echelon's decision: what woke it, what it was shown, what it chose and the orders it issued. The stamp's unit is
 * the leader who decided, its {@code orderId} the order it decided under. A platoon leader's is a row each time it is
 * asked; a squad leader's when it gives an order, or its CANTCO comes or goes under an order that stands - never for an
 * order that stands with nothing changed.
 *
 * @param decider   what decided: a standing rule or a model
 * @param trigger   what it was asked for - the platoon leader's wake causes, a squad leader's reason to look
 * @param tookMillis how long the decision took
 * @param outcome   whether it issued, held or was discarded ({@link #outcome})
 * @param rule      the rule that fired; empty until the deciders name it
 * @param shown     what it was shown, scalars and lists by name
 * @param chose     what it chose, and why: what differs from what stood
 * @param issued    the ids of the orders it issued, in the order issued
 */
public record Decision(Stamp stamp, Decider decider, String trigger, long tookMillis, Outcome outcome, String rule,
                       Map<String, Object> shown, Map<String, Object> chose, List<String> issued) implements ForceEvent {

    /** What decided. */
    public enum Decider {
        RULES, MODEL
    }

    /** What a decision came to. */
    public enum Outcome {
        ISSUED, HOLDS, DISCARDED
    }

    public Decision {
        shown = Map.copyOf(shown);
        chose = Map.copyOf(chose);
        issued = List.copyOf(issued);
    }

    /**
     * What a decision came to: discarded, made under orders superseded while it was made, whatever it would have
     * issued; else issued, if it issued any order; else it holds.
     */
    public static Outcome outcome(boolean discarded, int issued) {
        return discarded ? Outcome.DISCARDED : issued > 0 ? Outcome.ISSUED : Outcome.HOLDS;
    }
}
