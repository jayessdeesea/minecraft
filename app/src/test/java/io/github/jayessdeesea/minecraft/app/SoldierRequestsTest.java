package io.github.jayessdeesea.minecraft.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.jayessdeesea.minecraft.command.Box;
import io.github.jayessdeesea.minecraft.command.Order;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.Report;
import io.github.jayessdeesea.minecraft.command.Risk;
import io.github.jayessdeesea.minecraft.command.SoldierStatus;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** A soldier's CANTCO to its squad leader, raised, answered or settled from the SITREPs (backlog/cantco-register.md 4d). */
class SoldierRequestsTest {

    private static final Order A = new Order.MoveTo(0, 64, 0, 1, 1, Risk.LOW);
    private static final Order FAR_B = new Order.MoveTo(20, 64, 0, 1, 1, Risk.LOW);
    private static final Order DIG = new Order.Dig(new Box(0, 64, 0, 0, 64, 0), Set.of());
    private static final Report CANTCO = new Report.Cantco("no route");

    private final SoldierRequests requests = new SoldierRequests();
    private final RequestLedger ledger = new RequestLedger();

    private void sitrep(Order order, Report report, long now) {
        SoldierStatus ivy = new SoldierStatus("Ivy", new Position(0, 64, 0), order, report, Optional.empty());
        requests.track(new ChainOfCommand.Sitrep("Charlie", List.of(ivy), () -> null, Optional.empty(), List::of, false,
                OptionalInt.empty(), Optional.empty()), ledger, now);
    }

    private String squadLeaderLine() {
        return ledger.review(10_000).stream().filter(l -> l.startsWith("  squad leader:")).findFirst().orElse("none");
    }

    /**
     * Not fixed yet: an order that changes while the same CANTCO stands is taken for its answer, and the CANTCO raised
     * again with a fresh deadline - "answered in 1 s" at each move, and no alarm at 60 s from the first raise. Flipped
     * by commit 3 of backlog/cantco-register.md (R-answer); delete with it.
     */
    private static final boolean ANSWERED_WHILE_IT_STANDS_KNOWN = true;

    /** An order changed while the same CANTCO stands answers nothing: raised once, still open, its alarm at 60 s. */
    @Test
    void anOrderChangedWhileTheSameCantcoStandsAnswersNothing() {
        sitrep(A, CANTCO, 0);
        sitrep(FAR_B, CANTCO, 1_000);
        sitrep(A, CANTCO, 2_000);

        boolean open = ledger.isOpen("soldier:Ivy");
        int alarms = ledger.alarms(61_000).size();
        String review = squadLeaderLine();
        KnownFailure.check("requests/answered-while-it-stands", open && alarms == 1 && review.startsWith("  squad leader: 0 answered"),
                ANSWERED_WHILE_IT_STANDS_KNOWN, "open " + open + ", " + alarms + " alarm(s) at 61 s, " + review.trim());
    }

    /**
     * Not fixed yet: the order held is the last one the CANTCO stood under, not the one at the raise - so a CANTCO raised
     * under A and cleared under far B settles by itself (after a spurious answer in 1 s at the move). Flipped by commit 3
     * of backlog/cantco-register.md (R-answer); delete with it.
     */
    private static final boolean HELD_ORDER_IS_THE_LAST_KNOWN = true;

    /** The order held is the one at the raise: cleared under another, far off, the CANTCO was answered - once, in 5 s. */
    @Test
    void theOrderHeldIsTheOneTheCantcoWasRaisedUnder() {
        sitrep(A, CANTCO, 0);
        sitrep(FAR_B, CANTCO, 1_000);
        sitrep(FAR_B, new Report.Idle(), 5_000);

        String review = squadLeaderLine();
        KnownFailure.check("requests/held-order-is-the-raise", review.equals(
                "  squad leader: 1 answered (median 5 s, longest 5 s), 0 settled by themselves, 0 alarms, 0 open"),
                HELD_ORDER_IS_THE_LAST_KNOWN, review.trim());
    }

    @Test
    void aCantcoClearedUnderAnotherKindOfOrderIsAnswered() {
        sitrep(A, CANTCO, 0);
        sitrep(DIG, new Report.Idle(), 5_000);

        assertEquals("  squad leader: 1 answered (median 5 s, longest 5 s), 0 settled by themselves, 0 alarms, 0 open",
                squadLeaderLine());
    }

    @Test
    void aCantcoClearedUnderTheSameOrderSettlesByItself() {
        sitrep(A, CANTCO, 0);
        sitrep(A, new Report.Idle(), 5_000);

        assertEquals("  squad leader: 0 answered, 1 settled by themselves, 0 alarms, 0 open", squadLeaderLine());
    }
}
