package io.github.jayessdeesea.minecraft.launcher;

import io.github.jayessdeesea.minecraft.launcher.SessionRecord.Started;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Findings.fold, due and staleClosed (backlog/watches.md, C2's design), a row each. */
class FindingsTest {

    private static final Instant AT = Instant.parse("2026-11-29T12:00:00Z");
    private static final Run RUN = new Run("field2", Instant.parse("2026-11-29T09:00:00Z"), "2222bbbb", "200");
    private static final Run EARLIER = new Run("field1", Instant.parse("2026-11-28T09:00:00Z"), "1111aaaa", "100");
    static final Fingerprint DEATH = new Fingerprint("page/death", "Alpha", "death.attack.arrow by entity.minecraft.skeleton");
    private static final Fingerprint FAULT = new Fingerprint("page/fault", "force", "NullPointerException at Digger.dig");

    private static Seen seen(Fingerprint print, long n) {
        return new Seen(print, Severity.PAGE, print.assertion(), n, "{}");
    }

    private static Finding finding(Fingerprint print, Instant lastSeen, long count, long dugAt, String session, int staleRetries) {
        return new Finding(print, Severity.PAGE, Instant.parse("2026-11-29T08:00:00Z"), EARLIER.name(), EARLIER.commit(), lastSeen,
                count, dugAt, session, staleRetries);
    }

    /** What a finding keeps of a pass that saw it: each line, its key before it. */
    private static final List<String> ONE_ROW = List.of("page/death {}");

    private static Finding fresh(long count, List<String> rows) {
        return new Finding(DEATH, Severity.PAGE, AT, "field2", "2222bbbb", AT, count, 0, null, 0, null, rows);
    }

    @Test
    void aNewFingerprintIsCountedItsRowsAndNeverDug() {
        assertEquals(List.of(fresh(2, ONE_ROW)), fold(List.of(), List.of(seen(DEATH, 2)), Set.of(), Map.of(), AT));
    }

    /** F3: seen again, a finding keeps this pass's rows, and its restart offer and session as they were. */
    @Test
    void oneSeenAgainIsCountedAndKeepsThisPasssRows() {
        Finding before = new Finding(DEATH, Severity.PAGE, Instant.parse("2026-11-29T08:00:00Z"), EARLIER.name(), EARLIER.commit(),
                AT.minus(Duration.ofMinutes(30)), 3, 3, "w-1", 0, AT.minus(Duration.ofHours(1)), List.of("page/death {old}"));
        assertEquals(List.of(new Finding(DEATH, Severity.PAGE, Instant.parse("2026-11-29T08:00:00Z"), EARLIER.name(), EARLIER.commit(), AT,
                5, 3, "w-1", 0, AT.minus(Duration.ofHours(1)), ONE_ROW)),
                fold(List.of(before), List.of(seen(DEATH, 2)), Set.of(), Map.of(), AT));
        assertEquals(List.of(before), fold(List.of(before), List.of(), Set.of(), Map.of(), AT), "unseen: its rows kept as they were");
    }

    /** F3: a finding keeps at most twelve rows. */
    @Test
    void aFindingKeepsAtMostTwelveRows() {
        List<Seen> many = IntStream.range(0, 20).mapToObj(i -> seen(DEATH, 1)).toList();
        assertEquals(Finding.ROWS, fold(List.of(), many, Set.of(), Map.of(), AT).getFirst().rows().size());
    }

    @Test
    void aStandingProbeCountsOneAPass() {
        List<Finding> now = List.of();
        for (int pass = 0; pass < 3; pass++) {
            now = fold(now, List.of(seen(Watch.GARRISON_DOWN, 1)), Set.of(), Map.of(), AT.plus(Duration.ofMinutes(30L * pass)));
        }
        assertEquals(1, now.size(), now.toString());
        assertEquals(3, now.getFirst().count());
    }

    /** Dug: its session, w-1, is not open - it ended. */
    @Test
    void aPageUnseenFourHoursIsDroppedAndNewWhenItReturns() {
        Finding fourHours = finding(DEATH, AT.minus(Findings.EXPIRY_PAGE), 4, 4, "w-1", 0);
        Finding under = finding(FAULT, AT.minus(Findings.EXPIRY_PAGE).plusSeconds(1), 1, 1, "w-1", 0);
        assertEquals(List.of(under), fold(List.of(fourHours, under), List.of(), Set.of(), Map.of(), AT));
        assertEquals(List.of(under, fresh(1, ONE_ROW)),
                fold(List.of(fourHours, under), List.of(seen(DEATH, 1)), Set.of(), Map.of(), AT));
    }

    // A PAGE no session has dug doesn't expire (operator, 2026-12-01): a dug one, or one given up, is dropped as above.

    private static final Instant FIVE_HOURS = AT.minus(Duration.ofHours(5));

    /** One pass's fold that saw nothing, {@code open} the sessions open. */
    private static List<Finding> unseen(List<Finding> prior, Set<String> open) {
        return Findings.fold(prior, List.of(), Set.of(), Map.of(), open, RUN, AT);
    }

    @Test
    void aPageNeverGivenIsKeptFiveHoursUnseenAndDue() {
        Finding held = finding(DEATH, FIVE_HOURS, 1, 0, null, 0);
        assertEquals(List.of(held), unseen(List.of(held), Set.of()));
        assertTrue(Findings.due(held));
    }

    @Test
    void aPageGivenToASessionStillOpenIsKeptFiveHoursUnseen() {
        Finding given = finding(DEATH, FIVE_HOURS, 1, 1, "w-1", 0);
        assertEquals(List.of(given), unseen(List.of(given), Set.of("w-1")));
    }

    @Test
    void aPageTakenUpAfterAStaleSessionIsKeptFiveHoursUnseenAndDue() {
        Finding retry = finding(DEATH, FIVE_HOURS, 1, 0, "w-1", 1);
        assertEquals(List.of(retry), unseen(List.of(retry), Set.of()));
        assertTrue(Findings.due(retry));
    }

    /** Given up: its second session, w-2, went stale and it wasn't taken up again. */
    @Test
    void aPageGivenUpAfterASecondStaleSessionIsDroppedFourHoursUnseen() {
        Finding abandoned = finding(DEATH, AT.minus(Findings.EXPIRY_PAGE), 1, 1, "w-2", 1);
        Finding under = finding(FAULT, AT.minus(Findings.EXPIRY_PAGE).plusSeconds(1), 1, 1, "w-2", 1);
        assertEquals(List.of(under), unseen(List.of(abandoned, under), Set.of()));
    }

    /** The review's input: dug at 1 by a session that ended done, doubled since and held 4 hours - due, so kept. */
    @Test
    void aPageDugThenDoubledIsKeptFourHoursUnseenAndDue() {
        Finding doubled = finding(DEATH, AT.minus(Findings.EXPIRY_PAGE), 2, 1, "w-1", 0);
        assertEquals(List.of(doubled), unseen(List.of(doubled), Set.of()));
        assertTrue(Findings.due(doubled));
    }

    @Test
    void aPageGivenUpThatDoublesIsKeptFourHoursUnseenAndDueOnceMore() {
        Finding doubled = finding(DEATH, AT.minus(Findings.EXPIRY_PAGE), 2, 1, "w-2", 1);
        assertEquals(List.of(doubled), unseen(List.of(doubled), Set.of()));
        assertTrue(Findings.due(doubled));
    }

    private static final Fingerprint STUCK = new Fingerprint("dig/stuck", "Bravo", "on task 600 s");

    /** dig/stuck refused: its finding is of the query refused. */
    private static final Fingerprint STUCK_REFUSED = new Fingerprint("assertion", "dig/stuck", "refused");
    private static final Set<String> STUCK_ANSWERED = Set.of("dig/stuck");
    private static final Instant T0 = Instant.parse("2026-11-29T00:00:00Z");

    private static Instant t(String hhmmss) {
        return Instant.parse("2026-11-29T" + hhmmss + "Z");
    }

    private static Finding dig(Fingerprint print, Instant lastSeen) {
        return new Finding(print, Severity.DIG, T0.minus(Duration.ofHours(1)), EARLIER.name(), EARLIER.commit(), lastSeen, 2, 2, "w-1", 0);
    }

    private static Seen sighting(Fingerprint print) {
        return new Seen(print, Severity.DIG, print.assertion(), 1, "{}");
    }

    /** One pass's fold: the queries it had answered, and their watermarks before it; no session open. */
    private static List<Finding> fold(List<Finding> prior, List<Seen> seen, Set<String> answered, Map<String, Instant> read, Instant at) {
        return Findings.fold(prior, seen, answered, read, Set.of(), RUN, at);
    }

    /** The review's input: a set a second late slips a slot, and a DIG absent from one answered set stands. */
    @Test
    void aDigAbsentFromOneAnsweredSetIsKeptHoweverLateTheNext() {
        Finding f = dig(STUCK, t("00:00:05"));
        List<Finding> now = fold(List.of(f), List.of(), STUCK_ANSWERED, Map.of("dig/stuck", t("00:00:05")), t("04:30:04"));
        assertEquals(List.of(f), now);
        now = fold(now, List.of(sighting(STUCK)), STUCK_ANSWERED, Map.of("dig/stuck", t("04:30:04")), t("09:00:06"));
        assertEquals(1, now.size(), now.toString());
        assertEquals(f.firstSeen(), now.getFirst().firstSeen(), "the same finding, not new");
        assertEquals(3, now.getFirst().count());
        assertFalse(Findings.due(now.getFirst()));
    }

    @Test
    void aDigAbsentFromTwoAnsweredSetsRunningIsDroppedAndNewWhenItReturns() {
        List<Finding> now = fold(List.of(dig(STUCK, T0)), List.of(), STUCK_ANSWERED, Map.of("dig/stuck", T0), t("04:00:00"));
        assertEquals(1, now.size(), "absent from one");
        now = fold(now, List.of(), STUCK_ANSWERED, Map.of("dig/stuck", t("04:00:00")), t("08:00:00"));
        assertEquals(List.of(), now, "absent from two");
        now = fold(now, List.of(sighting(STUCK)), STUCK_ANSWERED, Map.of("dig/stuck", t("08:00:00")), t("12:00:00"));
        assertEquals(List.of(new Finding(STUCK, Severity.DIG, t("12:00:00"), RUN.name(), RUN.commit(), t("12:00:00"), 1, 0, null, 0, null,
                List.of("dig/stuck {}"))), now);
        assertTrue(Findings.due(now.getFirst()));
    }

    /** A refused set drops nothing: what it would have found is unknown. */
    @Test
    void aDigAbsentFromOneAnsweredSetAndOneRefusedIsKept() {
        Finding f = dig(STUCK, T0);
        List<Finding> now = fold(List.of(f), List.of(), STUCK_ANSWERED, Map.of("dig/stuck", T0), t("04:00:00"));
        now = fold(now, List.of(), Set.of(), Map.of("dig/stuck", t("04:00:00")), t("10:00:00"));
        assertEquals(List.of(f), now);
    }

    @Test
    void aDigThroughTenHoursOfTheStoreDownIsKept() {
        Finding f = dig(STUCK, T0);
        assertEquals(List.of(f), fold(List.of(f), List.of(), Set.of(), Map.of("dig/stuck", T0), t("10:00:00")));
    }

    /** A query refused is found again by its refusal; answered twice running since, its finding is gone. */
    @Test
    void aRefusedDigQuerysFindingIsDroppedOnceTheQueryIsAnsweredTwice() {
        Finding f = dig(STUCK_REFUSED, T0);
        Instant pinned = T0.minus(Duration.ofHours(1));
        List<Finding> now = fold(List.of(f), List.of(), STUCK_ANSWERED, Map.of("dig/stuck", pinned), t("04:00:00"));
        assertEquals(List.of(f), now);
        assertEquals(List.of(), fold(now, List.of(), STUCK_ANSWERED, Map.of("dig/stuck", t("04:00:00")), t("08:00:00")));
    }

    /** A PAGE's expiry is by time alone: answered without it twice running, under 4 hours, it stands. */
    @Test
    void aPageAbsentFromTwoAnsweredPassesUnderFourHoursIsKept() {
        Finding death = finding(DEATH, AT.minus(Duration.ofHours(1)), 1, 1, "w-1", 0);
        assertEquals(List.of(death), fold(List.of(death), List.of(), Set.of("page/death"),
                Map.of("page/death", AT.minus(Duration.ofMinutes(30))), AT));
    }

    @Test
    void twoSightingsOfOneFingerprintInAPassAreOneFinding() {
        assertEquals(List.of(fresh(3, List.of("page/death {}", "page/death {}"))),
                fold(List.of(), List.of(seen(DEATH, 1), seen(DEATH, 2)), Set.of(), Map.of(), AT));
    }

    @Test
    void dueWhenNeverDugOrDoubledSince() {
        assertTrue(Findings.due(finding(DEATH, AT, 1, 0, null, 0)));
        assertFalse(Findings.due(finding(DEATH, AT, 3, 2, "w-1", 0)));
        assertTrue(Findings.due(finding(DEATH, AT, 4, 2, "w-1", 0)));
        assertFalse(Findings.due(finding(DEATH, AT, 1, 1, "w-1", 0)));
    }

    @Test
    void aStaleSessionsFindingsAreDueOnceMore() {
        Started dead = new Started("w-1", AT.minus(Duration.ofHours(3)), Watch.SOURCE, Severity.PAGE, List.of(DEATH), "");
        Finding given = finding(DEATH, AT, 1, 1, "w-1", 0);
        Finding other = finding(FAULT, AT, 1, 1, "w-0", 0);
        List<Finding> after = Findings.staleClosed(List.of(given, other), List.of(dead));
        assertEquals(List.of(finding(DEATH, AT, 1, 0, "w-1", 1), other), after);
        assertTrue(Findings.due(after.getFirst()));
    }

    @Test
    void aSecondStaleSessionMakesNothingDueAgain() {
        Started dead = new Started("w-2", AT.minus(Duration.ofHours(3)), Watch.SOURCE, Severity.PAGE, List.of(DEATH), "");
        Finding retried = finding(DEATH, AT, 1, 1, "w-2", 1);
        assertEquals(List.of(retried), Findings.staleClosed(List.of(retried), List.of(dead)));
    }

    /** A finding given since to another session isn't the stale one's to make due. */
    @Test
    void aStaleSessionLeavesAFindingGivenSinceToAnother() {
        Started dead = new Started("w-1", AT.minus(Duration.ofHours(3)), Watch.SOURCE, Severity.PAGE, List.of(DEATH), "");
        Finding regiven = finding(DEATH, AT, 2, 2, "w-3", 0);
        assertEquals(List.of(regiven), Findings.staleClosed(List.of(regiven), List.of(dead)));
    }
}
