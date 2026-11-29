package io.github.jayessdeesea.minecraft.command.telemetry;

import org.junit.jupiter.api.Test;

import static io.github.jayessdeesea.minecraft.command.telemetry.Decision.Outcome.DISCARDED;
import static io.github.jayessdeesea.minecraft.command.telemetry.Decision.Outcome.HOLDS;
import static io.github.jayessdeesea.minecraft.command.telemetry.Decision.Outcome.ISSUED;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** What a decision came to (Decision.outcome): a row each. */
class DecisionTest {

    @Test
    void aDecisionMadeUnderSupersededOrdersIsDiscardedWhateverItIssued() {
        assertEquals(DISCARDED, Decision.outcome(true, 0));
        assertEquals(DISCARDED, Decision.outcome(true, 2));
    }

    @Test
    void oneThatIssuedAnOrderIssued() {
        assertEquals(ISSUED, Decision.outcome(false, 1));
        assertEquals(ISSUED, Decision.outcome(false, 3));
    }

    @Test
    void oneThatIssuedNothingHolds() {
        assertEquals(HOLDS, Decision.outcome(false, 0));
    }
}
