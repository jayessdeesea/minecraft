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

    /** An order changed while the same CANTCO stands answers nothing: raised once, still open, its alarm at 60 s. */
    @Test
    void anOrderChangedWhileTheSameCantcoStandsAnswersNothing() {
        sitrep(A, CANTCO, 0);
        sitrep(FAR_B, CANTCO, 1_000);
        sitrep(A, CANTCO, 2_000);

        assertTrue(ledger.isOpen("soldier:Ivy"));
        assertEquals(1, ledger.alarms(61_000).size());
        assertEquals("  squad leader: 0 answered, 0 settled by themselves, 1 alarms, 1 open", squadLeaderLine());
    }

    /** The order held is the one at the raise: cleared under another, far off, the CANTCO was answered - once, in 5 s. */
    @Test
    void theOrderHeldIsTheOneTheCantcoWasRaisedUnder() {
        sitrep(A, CANTCO, 0);
        sitrep(FAR_B, CANTCO, 1_000);
        sitrep(FAR_B, new Report.Idle(), 5_000);

        assertEquals("  squad leader: 1 answered (median 5 s, longest 5 s), 0 settled by themselves, 0 alarms, 0 open",
                squadLeaderLine());
    }

    /** A contact report between two CANTCOs of one reason answers nothing: open from the first raise, its alarm at 60 s. */
    @Test
    void aContactReportBetweenTwoCantcosOfOneReasonIsNoAnswer() {
        sitrep(A, CANTCO, 0);
        sitrep(FAR_B, new Report.InContact(1), 1_000);
        sitrep(A, CANTCO, 2_000);

        assertTrue(ledger.isOpen("soldier:Ivy"));
        assertEquals(1, ledger.alarms(61_000).size());
        assertEquals("  squad leader: 0 answered, 0 settled by themselves, 1 alarms, 1 open", squadLeaderLine());
    }

    /** A contact, then the CANTCO gone under another kind of order: answered once, timed from the first raise. */
    @Test
    void aCantcoClearedAfterAContactIsAnsweredFromItsFirstRaise() {
        sitrep(A, CANTCO, 0);
        sitrep(FAR_B, new Report.InContact(1), 1_000);
        sitrep(DIG, new Report.Idle(), 5_000);

        assertEquals("  squad leader: 1 answered (median 5 s, longest 5 s), 0 settled by themselves, 0 alarms, 0 open",
                squadLeaderLine());
    }

    /**
     * A contact, then a CANTCO of another reason: the soldier's one request, still open from the first raise and saying
     * its first reason - the ledger holds a request a soldier, not one a reason.
     */
    @Test
    void aCantcoOfAnotherReasonAfterAContactIsTheSameRequest() {
        sitrep(A, CANTCO, 0);
        sitrep(FAR_B, new Report.InContact(1), 1_000);
        sitrep(A, new Report.Cantco("no tool"), 2_000);

        assertEquals(1, ledger.alarms(61_000).size());
        assertEquals(List.of("  squad leader: 0 answered, 0 settled by themselves, 1 alarms, 1 open",
                "    open 61 s: Ivy of Charlie - CANTCO: no route"),
                ledger.review(61_000).stream().filter(l -> l.startsWith("  ")).toList());
    }

    @Test
    void aContactWithNoCantcoBeforeItRaisesNothing() {
        sitrep(A, new Report.InContact(1), 0);
        sitrep(FAR_B, new Report.Idle(), 1_000);

        assertEquals("none", squadLeaderLine());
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
