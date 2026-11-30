package io.github.jayessdeesea.minecraft.launcher;

import io.github.jayessdeesea.minecraft.launcher.SessionRecord.Started;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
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
        assertEquals(List.of(fresh(2, ONE_ROW)), Findings.fold(List.of(), List.of(seen(DEATH, 2)), RUN, AT));
    }

    /** F3: seen again, a finding keeps this pass's rows, and its restart offer and session as they were. */
    @Test
    void oneSeenAgainIsCountedAndKeepsThisPasssRows() {
        Finding before = new Finding(DEATH, Severity.PAGE, Instant.parse("2026-11-29T08:00:00Z"), EARLIER.name(), EARLIER.commit(),
                AT.minus(Duration.ofMinutes(30)), 3, 3, "w-1", 0, AT.minus(Duration.ofHours(1)), List.of("page/death {old}"));
        assertEquals(List.of(new Finding(DEATH, Severity.PAGE, Instant.parse("2026-11-29T08:00:00Z"), EARLIER.name(), EARLIER.commit(), AT,
                5, 3, "w-1", 0, AT.minus(Duration.ofHours(1)), ONE_ROW)), Findings.fold(List.of(before), List.of(seen(DEATH, 2)), RUN, AT));
        assertEquals(List.of(before), Findings.fold(List.of(before), List.of(), RUN, AT), "unseen: its rows kept as they were");
    }

    /** F3: a finding keeps at most twelve rows. */
    @Test
    void aFindingKeepsAtMostTwelveRows() {
        List<Seen> many = IntStream.range(0, 20).mapToObj(i -> seen(DEATH, 1)).toList();
        assertEquals(Finding.ROWS, Findings.fold(List.of(), many, RUN, AT).getFirst().rows().size());
    }

    @Test
    void aStandingProbeCountsOneAPass() {
        List<Finding> now = List.of();
        for (int pass = 0; pass < 3; pass++) {
            now = Findings.fold(now, List.of(seen(Watch.GARRISON_DOWN, 1)), RUN, AT.plus(Duration.ofMinutes(30L * pass)));
        }
        assertEquals(1, now.size(), now.toString());
        assertEquals(3, now.getFirst().count());
    }

    @Test
    void aPageUnseenFourHoursIsDroppedAndNewWhenItReturns() {
        Finding fourHours = finding(DEATH, AT.minus(Findings.EXPIRY_PAGE), 4, 4, "w-1", 0);
        Finding under = finding(FAULT, AT.minus(Findings.EXPIRY_PAGE).plusSeconds(1), 1, 1, "w-1", 0);
        assertEquals(List.of(under), Findings.fold(List.of(fourHours, under), List.of(), RUN, AT));
        assertEquals(List.of(under, fresh(1, ONE_ROW)), Findings.fold(List.of(fourHours, under), List.of(seen(DEATH, 1)), RUN, AT));
    }

    @Test
    void twoSightingsOfOneFingerprintInAPassAreOneFinding() {
        assertEquals(List.of(fresh(3, List.of("page/death {}", "page/death {}"))),
                Findings.fold(List.of(), List.of(seen(DEATH, 1), seen(DEATH, 2)), RUN, AT));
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
        Started dead = new Started("w-1", AT.minus(Duration.ofHours(3)), Watch.SOURCE, Severity.PAGE, List.of(DEATH));
        Finding given = finding(DEATH, AT, 1, 1, "w-1", 0);
        Finding other = finding(FAULT, AT, 1, 1, "w-0", 0);
        List<Finding> after = Findings.staleClosed(List.of(given, other), List.of(dead));
        assertEquals(List.of(finding(DEATH, AT, 1, 0, "w-1", 1), other), after);
        assertTrue(Findings.due(after.getFirst()));
    }

    @Test
    void aSecondStaleSessionMakesNothingDueAgain() {
        Started dead = new Started("w-2", AT.minus(Duration.ofHours(3)), Watch.SOURCE, Severity.PAGE, List.of(DEATH));
        Finding retried = finding(DEATH, AT, 1, 1, "w-2", 1);
        assertEquals(List.of(retried), Findings.staleClosed(List.of(retried), List.of(dead)));
    }

    /** A finding given since to another session isn't the stale one's to make due. */
    @Test
    void aStaleSessionLeavesAFindingGivenSinceToAnother() {
        Started dead = new Started("w-1", AT.minus(Duration.ofHours(3)), Watch.SOURCE, Severity.PAGE, List.of(DEATH));
        Finding regiven = finding(DEATH, AT, 2, 2, "w-3", 0);
        assertEquals(List.of(regiven), Findings.staleClosed(List.of(regiven), List.of(dead)));
    }
}
