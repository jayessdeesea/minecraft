package io.github.jayessdeesea.minecraft.command;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** The stamp a report sent carries, a row each ({@link Reported.Kept#next}; backlog/cantco-register.md, Fix 1). */
class ReportedTest {

    private static final Optional<String> S1 = Optional.of("S-1");
    private static final Optional<String> S2 = Optional.of("S-2");
    private static final Report NOTHING = new Report.Cantco("nothing left to gather");
    private static final Report CONTACT = new Report.InContact(1);

    @Test
    void theFirstReportSentTakesTheTaskingItsSentUnder() {
        assertEquals(S1, Reported.Kept.NONE_SENT.next(NOTHING, S1).under());
    }

    @Test
    void theSameReportKeepsItsStamp() {
        assertEquals(S1, Reported.Kept.NONE_SENT.next(NOTHING, S1).next(NOTHING, S2).under());
    }

    @Test
    void aChangedReportTakesTheTaskingItsSentUnder() {
        assertEquals(S2, Reported.Kept.NONE_SENT.next(NOTHING, S1).next(new Report.Cantco("no stone in reach"), S2).under());
    }

    @Test
    void aReportKeptUnderNoneStaysNone() {
        assertEquals(Optional.empty(), Reported.Kept.NONE_SENT.next(NOTHING, Optional.empty()).next(NOTHING, S1).under());
    }

    @Test
    void aContactLeavesTheStampAsItIs() {
        Reported.Kept kept = Reported.Kept.NONE_SENT.next(NOTHING, S1);

        assertSame(kept, kept.next(CONTACT, S2));
    }

    @Test
    void afterAContactTheSameReportKeepsItsStamp() {
        assertEquals(S1, Reported.Kept.NONE_SENT.next(NOTHING, S1).next(CONTACT, S2).next(NOTHING, S2).under());
    }

    @Test
    void aContactWithNothingSentLeavesNothingSent() {
        assertSame(Reported.Kept.NONE_SENT, Reported.Kept.NONE_SENT.next(CONTACT, S1));
    }
}
