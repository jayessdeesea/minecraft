package io.github.jayessdeesea.minecraft.launcher;

import io.github.jayessdeesea.minecraft.launcher.Admission.Ruling;
import io.github.jayessdeesea.minecraft.launcher.SessionRecord.Ended;
import io.github.jayessdeesea.minecraft.launcher.SessionRecord.Started;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The one cap's table (backlog/watches.md, C2's design): each row a ledger, what is asked, and the answer. */
class SessionCapTest {

    private static final Instant NOW = Instant.parse("2026-11-29T12:00:00Z");

    private static Started started(String token, Duration ago, String source) {
        return new Started(token, NOW.minus(ago), source, Severity.PAGE, List.of(), "");
    }

    private static Ended ended(String token, Duration ago) {
        return new Ended(token, NOW.minus(ago), "done", "", null);
    }

    /** {@code n} sessions started and ended in the rolling day, the newest an hour ago, an hour apart. */
    private static List<SessionRecord> closed(int n, String source) {
        List<SessionRecord> ledger = new ArrayList<>();
        for (int i = n; i >= 1; i--) {
            ledger.add(started("s" + i, Duration.ofHours(i), i == 1 ? source : Watch.SOURCE));
            ledger.add(ended("s" + i, Duration.ofHours(i).minusMinutes(20)));
        }
        return ledger;
    }

    @Test
    void anEmptyLedgerAllowsADig() {
        assertEquals(new Admission(Ruling.ALLOW, List.of()), SessionCap.admit(List.of(), Severity.DIG, NOW));
    }

    @Test
    void aSessionOpenTenMinutesHoldsAPage() {
        List<SessionRecord> ledger = List.of(started("a", Duration.ofMinutes(10), Watch.SOURCE));
        assertEquals(new Admission(Ruling.HELD, List.of()), SessionCap.admit(ledger, Severity.PAGE, NOW));
    }

    @Test
    void aSessionOpenThreeHoursAndAMinuteIsStaleAndAllows() {
        Started old = started("a", Duration.ofHours(3).plusMinutes(1), Watch.SOURCE);
        for (Severity asks : Severity.values()) {
            assertEquals(new Admission(Ruling.ALLOW, List.of(old)), SessionCap.admit(List.of(old), asks, NOW), asks.name());
        }
    }

    @Test
    void aDigTwentyMinutesAfterTheLastStartedIsSpaced() {
        List<SessionRecord> ledger = List.of(started("a", Duration.ofMinutes(20), Watch.SOURCE), ended("a", Duration.ofMinutes(5)));
        assertEquals(new Admission(Ruling.SPACING, List.of()), SessionCap.admit(ledger, Severity.DIG, NOW));
    }

    @Test
    void aPageSkipsTheSpacing() {
        List<SessionRecord> ledger = List.of(started("a", Duration.ofMinutes(20), Watch.SOURCE), ended("a", Duration.ofMinutes(5)));
        assertEquals(new Admission(Ruling.ALLOW, List.of()), SessionCap.admit(ledger, Severity.PAGE, NOW));
    }

    @Test
    void sixInTheDayHoldADigForTheReserve() {
        assertEquals(new Admission(Ruling.RESERVE, List.of()), SessionCap.admit(closed(6, Watch.SOURCE), Severity.DIG, NOW));
    }

    @Test
    void sixInTheDayAllowAPage() {
        assertEquals(new Admission(Ruling.ALLOW, List.of()), SessionCap.admit(closed(6, Watch.SOURCE), Severity.PAGE, NOW));
    }

    @Test
    void eightInTheDayCapAPage() {
        assertEquals(new Admission(Ruling.CAP, List.of()), SessionCap.admit(closed(8, Watch.SOURCE), Severity.PAGE, NOW));
    }

    @Test
    void eightWithTheOldestADayAndAMinuteAgoAllowAPage() {
        List<SessionRecord> ledger = new ArrayList<>(List.of(started("old", Duration.ofHours(24).plusMinutes(1), Watch.SOURCE),
                ended("old", Duration.ofHours(23))));
        ledger.addAll(closed(7, Watch.SOURCE));
        assertEquals(new Admission(Ruling.ALLOW, List.of()), SessionCap.admit(ledger, Severity.PAGE, NOW));
    }

    @Test
    void aDispatchersSessionIsCountedTheSame() {
        assertEquals(new Admission(Ruling.CAP, List.of()), SessionCap.admit(closed(8, "dispatcher"), Severity.PAGE, NOW));
        assertEquals(new Admission(Ruling.RESERVE, List.of()), SessionCap.admit(closed(6, "dispatcher"), Severity.DIG, NOW));
        List<SessionRecord> open = List.of(started("d", Duration.ofMinutes(10), "dispatcher"));
        assertEquals(new Admission(Ruling.HELD, List.of()), SessionCap.admit(open, Severity.PAGE, NOW));
    }

    // A PAGE preempts a DIG session's lock (operator, 2026-12-01): at most one DIG and one PAGE open at once.

    private static Started started(String token, Duration ago, Severity severity) {
        return new Started(token, NOW.minus(ago), Watch.SOURCE, severity, List.of(), "");
    }

    @Test
    void aPageWhileADigSessionIsOpenIsAdmitted() {
        List<SessionRecord> ledger = List.of(started("d", Duration.ofMinutes(10), Severity.DIG));
        assertEquals(new Admission(Ruling.ALLOW, List.of()), SessionCap.admit(ledger, Severity.PAGE, NOW));
    }

    @Test
    void aDigWhileAPageSessionOrADigSessionIsOpenIsHeld() {
        assertEquals(new Admission(Ruling.HELD, List.of()),
                SessionCap.admit(List.of(started("p", Duration.ofMinutes(10), Severity.PAGE)), Severity.DIG, NOW));
        assertEquals(new Admission(Ruling.HELD, List.of()),
                SessionCap.admit(List.of(started("d", Duration.ofMinutes(40), Severity.DIG)), Severity.DIG, NOW));
    }

    @Test
    void aPageWhileAPageSessionIsOpenIsHeld() {
        List<SessionRecord> ledger = List.of(started("d", Duration.ofMinutes(20), Severity.DIG), started("p", Duration.ofMinutes(10), Severity.PAGE));
        assertEquals(new Admission(Ruling.HELD, List.of()), SessionCap.admit(ledger, Severity.PAGE, NOW));
    }

    /** The preempting PAGE still counts in the eight a day: with them used, it is held by the cap. */
    @Test
    void aPageWhileADigIsOpenAndTheDaysEightAreUsedIsCapped() {
        List<SessionRecord> ledger = new ArrayList<>(closed(7, Watch.SOURCE));
        ledger.add(started("d", Duration.ofMinutes(10), Severity.DIG));
        assertEquals(new Admission(Ruling.CAP, List.of()), SessionCap.admit(ledger, Severity.PAGE, NOW));
    }

    /** A stale session holds nothing, whatever its severity: a DIG is admitted past a stale PAGE beside a stale DIG. */
    @Test
    void twoStaleSessionsHoldNothingAndAreBothGivenToClose() {
        Started dig = started("d", Duration.ofHours(4), Severity.DIG);
        Started page = started("p", Duration.ofHours(3).plusMinutes(10), Severity.PAGE);
        assertEquals(new Admission(Ruling.ALLOW, List.of(dig, page)), SessionCap.admit(List.of(dig, page), Severity.DIG, NOW));
    }

    // A session's end with its spend: how it ended kept, the spend beside it; a spend not read said, never holding the close.

    private static SpendReading spent(long total) {
        return new SpendReading.Read(new Spend(total, List.of()));
    }

    @Test
    void aSessionEndedUnderTheCapEndsAsItSays() {
        assertEquals(new Ended("a", NOW, "done", "found it", 1_499_999L), SessionCap.ended("a", NOW, "done", "found it", spent(1_499_999)));
        assertEquals(new Ended("a", NOW, "stale", "no done within 3 hours", 0L), SessionCap.ended("a", NOW, "stale", "no done within 3 hours", spent(0)));
    }

    /** At or past the cap, how it ended is still done or stale: the cap's stop is derived from the spend, never stored. */
    @Test
    void aSessionEndedAtOrPastTheCapKeepsHowItEnded() {
        assertEquals(new Ended("a", NOW, "done", "found it", 1_500_000L), SessionCap.ended("a", NOW, "done", "found it", spent(1_500_000)));
        assertEquals(new Ended("a", NOW, "stale", "no done within 3 hours", 2_100_000L),
                SessionCap.ended("a", NOW, "stale", "no done within 3 hours", spent(2_100_000)));
    }

    @Test
    void aSpendNotReadIsSaidAndLeftOut() {
        assertEquals(new Ended("a", NOW, "done", "found it; spend unread: no abc.jsonl", null),
                SessionCap.ended("a", NOW, "done", "found it", new SpendReading.Unread("no abc.jsonl")));
        assertEquals(new Ended("a", NOW, "done", "spend unread: no abc.jsonl", null),
                SessionCap.ended("a", NOW, "done", "", new SpendReading.Unread("no abc.jsonl")));
    }

    /** An end past the cap closes the session like any other: the one cap counts it and holds nothing after it. */
    @Test
    void anEndPastTheCapClosesTheSession() {
        Started a = started("a", Duration.ofMinutes(40), Watch.SOURCE);
        List<SessionRecord> ledger = List.of(a, SessionCap.ended("a", NOW.minus(Duration.ofMinutes(5)), "done", "", spent(1_600_000)));
        assertEquals(List.of(), SessionCap.open(ledger));
        assertEquals(new Admission(Ruling.ALLOW, List.of()), SessionCap.admit(ledger, Severity.PAGE, NOW));
    }

    /** Stale at three hours to the second; a minute short of it, open and holding. */
    @Test
    void staleIsThreeHoursOpen() {
        Started three = started("a", Duration.ofHours(3), Watch.SOURCE);
        Started two = started("b", Duration.ofHours(2).plusMinutes(59), Watch.SOURCE);
        assertEquals(List.of(three), SessionCap.stale(List.of(three, two), NOW));
        assertEquals(List.of(three, two), SessionCap.open(List.of(three, two)));
        assertEquals(List.of(two), SessionCap.open(List.of(three, two, new Ended("a", NOW, "stale", "", null))));
    }
}
