package io.github.jayessdeesea.minecraft.launcher;

import io.github.jayessdeesea.minecraft.launcher.Answer.Outcome;
import io.github.jayessdeesea.minecraft.launcher.SessionRecord.Ended;
import io.github.jayessdeesea.minecraft.launcher.SessionRecord.Started;
import io.github.jayessdeesea.minecraft.launcher.Verdict.Kind;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Watch's window, what a pass found, the restart and the verdict that composes the cap and the findings, a row each. */
class WatchTest {

    static final Instant AT = Instant.parse("2026-11-29T12:00:00Z");
    static final Run RUN = new Run("field2", Instant.parse("2026-11-29T09:00:00Z"), "2222bbbb", "200");
    static final Setting SETTING = new Setting("C:/mc-worktrees/launcher", "C:/the/main/checkout", "http://127.0.0.1:8125/status", "", "");
    static final Instant HALF = AT.minus(Duration.ofMinutes(30));
    static final Window WINDOW = new Window(HALF, Map.of(), fresh(HALF), AT, false);
    static final PassRecord LAST = new PassRecord(HALF, Map.of(), "field2", AT.minus(Duration.ofHours(1)), "quiet");
    static final Fingerprint DEATH = FindingsTest.DEATH;
    static final Fingerprint FAULT = new Fingerprint("page/fault", "force", "NullPointerException at Digger.dig");
    static final String TOKEN = "w-20261129T120000Z";
    /** What a finding keeps of the pass that saw {@code row(DEATH, n)}. */
    static final List<String> DEATH_ROW = List.of("page/death {\"f_unit\":\"Alpha\"}");

    static Row row(Fingerprint print, long n) {
        return new Row(print.unit(), print.cause(), n, AT, AT, Map.of(), "{\"f_unit\":\"" + print.unit() + "\"}");
    }

    static Answer rows(String assertion, Row... rows) {
        return new Answer(assertion, Severity.PAGE, Outcome.ROWS, List.of(rows), "");
    }

    static Answer live(long statusRows) {
        return new Answer("live", Severity.PAGE, Outcome.ROWS, List.of(), "{\"status_rows\":" + statusRows + "}");
    }

    /** Every condition of a quiet pass met, but what {@code answers} say. */
    static Observed observed(Run run, Answer... answers) {
        return new Observed(AT, run, Optional.of(2), "", live(12), Optional.of(12L), List.of(answers), Map.of());
    }

    static Observed observed(Answer... answers) {
        return observed(RUN, answers);
    }

    /** A session gone stale is read as having spent this, under the cap. */
    static final Spend SPENT = new Spend(400_000, List.of());

    private static Verdict decide(Observed observed, List<Finding> findings, List<SessionRecord> ledger) {
        Map<String, SpendReading> spent = new HashMap<>();
        SessionCap.stale(ledger, observed.at()).forEach(s -> spent.put(s.token(), new SpendReading.Read(SPENT)));
        return Watch.decide(observed, WINDOW, Optional.of(LAST), findings, ledger, spent, SETTING);
    }

    private static Finding dug(Fingerprint print, long count, long dugAt, String session, int staleRetries) {
        return new Finding(print, Severity.PAGE, AT.minus(Duration.ofHours(1)), "field2", "2222bbbb", AT.minus(Duration.ofMinutes(30)),
                count, dugAt, session, staleRetries);
    }

    // The window.

    private static PassRecord last(Map<String, Instant> read, Instant fullSetAt) {
        return new PassRecord(RUN.started(), read, "field2", fullSetAt, "quiet");
    }

    /** Both sets' fresh start at {@code at}. */
    static Map<Severity, Instant> fresh(Instant at) {
        return Map.of(Severity.PAGE, at, Severity.DIG, at);
    }

    @Test
    void withNoPassBeforeTheWindowIsTheRunsOrTheSeedsAndTheWholeSet() {
        assertEquals(new Window(RUN.started(), Map.of(), fresh(RUN.started()), AT, true),
                Watch.window(Optional.empty(), Optional.empty(), RUN, AT));
        assertEquals(new Window(HALF, Map.of(), fresh(HALF), AT, true), Watch.window(Optional.empty(), Optional.of(HALF), RUN, AT));
    }

    @Test
    void aWindowWithoutAFreshStartForEverySeverityIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new Window(HALF, Map.of(), Map.of(Severity.PAGE, HALF), AT, false));
    }

    /** Each query from its own watermark, however long ago; one with none from the first pass's start. */
    @Test
    void eachQueryReadsFromItsOwnLastAnswerHoweverLongAgo() {
        Instant eightDays = AT.minus(Duration.ofDays(8));
        Window window = Watch.window(Optional.of(last(Map.of("page/death", eightDays, "page/fault", HALF), AT.minus(Duration.ofHours(1)))),
                Optional.of(AT), RUN, AT);
        assertEquals(eightDays, window.since("page/death", Severity.PAGE));
        assertEquals(HALF, window.since("page/fault", Severity.PAGE));
        assertEquals(RUN.started(), window.since("page/sink-stopped", Severity.PAGE),
                "never answered, and no control's read: from the first pass's start, the seed unused");
        assertFalse(window.fullSet());
    }

    @Test
    void theWholeSetRunsFourHoursAfterItLastDidOrWhenItNeverHas() {
        assertTrue(Watch.window(Optional.of(last(Map.of(), AT.minus(Watch.FULL_SET))), Optional.empty(), RUN, AT).fullSet());
        assertFalse(Watch.window(Optional.of(last(Map.of(), AT.minus(Watch.FULL_SET).plusSeconds(1))), Optional.empty(), RUN, AT).fullSet());
        assertTrue(Watch.window(Optional.of(last(Map.of(), null)), Optional.empty(), RUN, AT).fullSet());
    }

    // A query's first read (backlog/watches.md, L2's design): with no watermark, the window its set last read.

    private static final String NEW_DIG = "dig/new";
    private static final String NEW_PAGE = "page/new";

    private static void firstRead(Window window, Instant dig, Instant page) {
        assertEquals(dig, window.since(NEW_DIG, Severity.DIG), "a DIG with no watermark");
        assertEquals(page, window.since(NEW_PAGE, Severity.PAGE), "a PAGE with no watermark");
    }

    @Test
    void withNoPassBeforeANewDigReadsTheRunsStartAtMostTheWholeSetBack() {
        firstRead(Watch.window(Optional.empty(), Optional.empty(), RUN, AT), RUN.started(), RUN.started());
        Run old = new Run("field2", AT.minus(Duration.ofHours(6)), "2222bbbb", "200");
        firstRead(Watch.window(Optional.empty(), Optional.empty(), old, AT), AT.minus(Watch.FULL_SET), old.started());
    }

    @Test
    void withNoPassBeforeASeedTwoDaysBackIsAPagesAndTheWholeSetBackADigs() {
        Instant seed = AT.minus(Duration.ofDays(2));
        firstRead(Watch.window(Optional.empty(), Optional.of(seed), RUN, AT), AT.minus(Watch.FULL_SET), seed);
    }

    @Test
    void aNewDigReadsFromTheLastWholeSetAndANewPageFromTheFirstPassWithNoLiveRead() {
        firstRead(Watch.window(Optional.of(last(Map.of(), AT.minus(Watch.FULL_SET))), Optional.empty(), RUN, AT),
                AT.minus(Watch.FULL_SET), RUN.started());
    }

    /** An outage: the whole set last ran with the store answering 30 hours back, the control answered 30 minutes back. */
    @Test
    void afterAnOutageANewDigReadsFromTheLastWholeSetAndANewPageFromTheLastLiveRead() {
        Instant live = AT.minus(Duration.ofMinutes(30));
        firstRead(Watch.window(Optional.of(last(Map.of("live", live), AT.minus(Duration.ofHours(30)))), Optional.empty(), RUN, AT),
                AT.minus(Duration.ofHours(30)), live);
    }

    @Test
    void withNoWholeSetYetBothReadFromTheFirstPassWithinTheWholeSet() {
        Instant hour = AT.minus(Duration.ofHours(1));
        PassRecord last = new PassRecord(hour, Map.of(), "field2", null, "quiet");
        firstRead(Watch.window(Optional.of(last), Optional.empty(), RUN, AT), hour, hour);
    }

    /** Pass.json's first {@code from} a day back and no whole set yet: a new DIG reads the whole set back, no further. */
    @Test
    void withNoWholeSetYetANewDigReadsAtMostTheWholeSetBack() {
        PassRecord last = new PassRecord(AT.minus(Duration.ofDays(1)), Map.of(), "field2", null, "quiet");
        firstRead(Watch.window(Optional.of(last), Optional.empty(), RUN, AT), AT.minus(Watch.FULL_SET), AT.minus(Duration.ofDays(1)));
    }

    @Test
    void aQueryWithItsOwnWatermarkReadsFromItWhateverItsSet() {
        Instant own = AT.minus(Duration.ofDays(3));
        PassRecord last = last(Map.of("live", HALF, NEW_DIG, own, NEW_PAGE, own), AT.minus(Watch.FULL_SET));
        firstRead(Watch.window(Optional.of(last), Optional.empty(), RUN, AT), own, own);
    }

    /**
     * A build started inside the minute before the pass: its first pass's start lies after {@code at}, and a pin there
     * would drop a finding after one answered pass. A fresh start is never after {@code at}.
     */
    @Test
    void aFreshStartAfterAtIsAtSoARefusalIsDroppedOnlyAfterTwoAnsweredSets() {
        Run late = new Run("field3", AT.plusSeconds(30), "3333cccc", "300");
        Answer refused = new Answer("dig/x", Severity.DIG, Outcome.REFUSED, List.of(), "refused, Code: 47: x");
        Answer answered = new Answer("dig/x", Severity.DIG, Outcome.ROWS, List.of(), "");
        Optional<PassRecord> last = Optional.empty();
        List<Finding> findings = List.of();
        List<List<Finding>> after = new ArrayList<>();
        for (int set = 0; set < 3; set++) {
            Instant at = AT.plus(Watch.FULL_SET.multipliedBy(set));
            Window window = Watch.window(last, Optional.empty(), late, at);
            Observed observed = new Observed(at, late, Optional.of(2), "", live(12), Optional.of(12L), List.of(set == 0 ? refused : answered),
                    Map.of());
            Verdict verdict = Watch.decide(observed, window, last, findings, List.of(), Map.of(), SETTING);
            last = Optional.of(verdict.pass());
            findings = verdict.findings();
            after.add(findings);
        }
        assertEquals(List.of(Fingerprint.refused("dig/x")), after.get(1).stream().map(Finding::print).toList(), "answered once since");
        assertEquals(List.of(), after.get(2), "answered twice since");
    }

    /** The seed: the last C1 line that read the whole store, within 7 days and before {@code at}. */
    @Test
    void theSeedIsTheLastWholePassWithinSevenDays() {
        List<String> passes = List.of("2026-11-20T10:00:00Z f1 c quiet soldiers=2 status_rows=9",
                "2026-11-29T10:00:00Z f2 c young soldiers=0 status_rows=0",
                "2026-11-29T10:30:00Z f2 c page soldiers=2 status_rows=12 page/death=1",
                "2026-11-29T11:00:00Z f2 c page soldiers=2 status_rows=12 assertion/page/fault=1",
                "2026-11-29T11:10:00Z f2 c page soldiers=2 status_rows=unread store/clickhouse=1",
                "2026-11-29T11:20:00Z f2 c error /status unreadable",
                "2026-11-29T13:00:00Z f2 c quiet soldiers=2 status_rows=12");
        assertEquals(Optional.of(Instant.parse("2026-11-29T10:30:00Z")), Watch.seed(passes, AT));
        assertEquals(Optional.empty(), Watch.seed(passes.subList(0, 1), AT));
        assertEquals(Optional.empty(), Watch.seed(List.of("not a line", ""), AT));
    }

    @Test
    void youngIsUnderThreeMinutes() {
        assertTrue(Watch.young(new Run("r", AT.minus(Duration.ofSeconds(179)), "c", ""), AT));
        assertFalse(Watch.young(new Run("r", AT.minus(Watch.YOUNG), "c", ""), AT));
    }

    @Test
    void theTokenIsThePassesTimeCompact() {
        assertEquals(TOKEN, Watch.token(AT));
    }

    // What a pass found.

    @Test
    void eachRowIsAFindingKeyedByItsAssertion() {
        List<Seen> seen = Watch.seen(observed(rows("page/death", row(DEATH, 2)), rows("page/fault")));
        assertEquals(List.of(new Seen(DEATH, Severity.PAGE, "page/death", 2, "{\"f_unit\":\"Alpha\"}")), seen);
    }

    @Test
    void aGarrisonNotAnsweringIsAFindingUnlessTheBuildIsYoung() {
        Observed down = new Observed(AT, RUN, Optional.empty(), "no answer from it twice", live(12), Optional.of(12L), List.of(), Map.of());
        assertEquals(List.of(new Seen(Watch.GARRISON_DOWN, Severity.PAGE, "garrison/jvm", 1, "no answer from it twice")), Watch.seen(down));
        Run young = new Run("field3", AT.minusSeconds(60), "3333cccc", "300");
        assertEquals(List.of(), Watch.seen(new Observed(AT, young, Optional.empty(), "no answer", live(0), Optional.of(0L), List.of(),
                Map.of())));
    }

    @Test
    void aGarrisonListingNoSoldierIsAFindingUnlessTheBuildIsYoung() {
        Observed none = new Observed(AT, RUN, Optional.of(0), "", live(12), Optional.of(12L), List.of(), Map.of());
        assertEquals(List.of(Watch.NO_SOLDIERS), Watch.seen(none).stream().map(Seen::print).toList());
        Run young = new Run("field3", AT.minusSeconds(60), "3333cccc", "300");
        assertEquals(List.of(), Watch.seen(new Observed(AT, young, Optional.of(0), "", live(0), Optional.of(0L), List.of(), Map.of())));
    }

    @Test
    void theStoreNotAnsweringIsOneFinding() {
        Answer gone = new Answer("page/death", Severity.PAGE, Outcome.NO_ANSWER, List.of(), "no answer (exit 7): refused");
        List<Seen> fromAnAssertion = Watch.seen(observed(gone));
        assertEquals(List.of(new Seen(Watch.STORE_DOWN, Severity.PAGE, "store/clickhouse", 1, "no answer (exit 7): refused")), fromAnAssertion);
        Answer control = new Answer("live", Severity.PAGE, Outcome.NO_ANSWER, List.of(), "no answer (exit 7): refused");
        Observed fromTheControl = new Observed(AT, RUN, Optional.of(2), "", control, Optional.empty(), List.of(), Map.of());
        assertEquals(List.of(Watch.STORE_DOWN), Watch.seen(fromTheControl).stream().map(Seen::print).toList());
    }

    @Test
    void aRefusedQueryIsAFindingNamingIt() {
        Answer refused = new Answer("page/fault", Severity.PAGE, Outcome.REFUSED, List.of(), "refused, Code: 47: Unknown identifier");
        assertEquals(List.of(new Seen(new Fingerprint("assertion", "page/fault", "refused"), Severity.PAGE, "assertion/page/fault", 1,
                "refused, Code: 47: Unknown identifier")), Watch.seen(observed(refused)));
    }

    @Test
    void aControlWithNoCountIsAFindingWhenNothingElseIs() {
        Answer said = new Answer("live", Severity.PAGE, Outcome.ROWS, List.of(), "{\"status_rows\":null}");
        Observed none = new Observed(AT, RUN, Optional.of(2), "", said, Optional.empty(), List.of(), Map.of());
        assertEquals(List.of(new Seen(Watch.NO_COUNT, Severity.PAGE, "status/live", 1,
                "the control's answer has no count of rows: {\"status_rows\":null}")), Watch.seen(none));
        Observed withADeath = new Observed(AT, RUN, Optional.of(2), "", said, Optional.empty(), List.of(rows("page/death", row(DEATH, 1))),
                Map.of());
        assertEquals(List.of(DEATH), Watch.seen(withADeath).stream().map(Seen::print).toList());
    }

    @Test
    void noRowsOfABuildPastYoungIsAFinding() {
        Observed none = new Observed(AT, RUN, Optional.of(2), "", live(0), Optional.of(0L), List.of(), Map.of());
        assertEquals(List.of(new Seen(Watch.NO_ROWS, Severity.PAGE, "status/live", 1, "no status rows of field2 in the 5 minutes to "
                + "2026-11-29 12:00:00.000")), Watch.seen(none));
    }

    // The restart.

    /** The garrison down as this pass saw it, {@code count} in all, dug at {@code dugAt}, its restart offered at {@code offered}. */
    private static Finding down(long count, long dugAt, Instant offered) {
        return new Finding(Watch.GARRISON_DOWN, Severity.PAGE, AT.minus(Duration.ofHours(1)), "field2", "2222bbbb", AT, count, dugAt,
                dugAt == 0 ? null : "w-1", 0, offered, List.of());
    }

    @Test
    void theRestartIsOfferedOnceAFindingOfABuildOldEnough() {
        Run old = new Run("field2", AT.minus(Watch.RESTART_SPACING), "2222bbbb", "200");
        Run recent = new Run("field2", AT.minus(Watch.RESTART_SPACING).plusSeconds(1), "2222bbbb", "200");
        assertEquals(Restart.OFFER, Watch.restart(List.of(down(1, 0, null)), old, AT));
        assertEquals(Restart.TOO_SOON, Watch.restart(List.of(down(1, 0, null)), recent, AT));
        assertEquals(Restart.OFFER, Watch.restart(List.of(down(2, 1, null)), old, AT), "doubled, and never offered: a too-soon offered nothing");
        assertEquals(Restart.GIVEN, Watch.restart(List.of(down(2, 1, HALF)), old, AT));
        assertEquals(Restart.NONE, Watch.restart(List.of(dug(DEATH, 1, 0, null, 0)), old, AT));
        assertEquals(Restart.NONE, Watch.restart(List.of(dug(Watch.GARRISON_DOWN, 2, 0, null, 0)), old, AT),
                "not seen this pass: the garrison answers again");
    }

    /** F1: the garrison down never offered its restart is due once its build is old enough, doubled or not. */
    @Test
    void aGarrisonDownNeverOfferedItsRestartIsDueOnceItsBuildIsOldEnough() {
        Observed observed = new Observed(AT, RUN, Optional.empty(), "no answer", live(12), Optional.of(12L), List.of(), Map.of());
        Finding known = new Finding(Watch.GARRISON_DOWN, Severity.PAGE, AT.minus(Duration.ofHours(1)), "field2", "2222bbbb", HALF, 2, 2, "w-1",
                0, null, List.of());
        Verdict verdict = decide(observed, List.of(known), List.of());
        assertEquals(Kind.BRIEF, verdict.kind());
        assertTrue(verdict.brief().orElseThrow().contains("deploy.sh"), verdict.brief().orElseThrow());
        assertEquals(AT, verdict.findings().getFirst().restartOfferedAt());
        Finding offered = verdict.findings().getFirst();
        Observed again = new Observed(AT.plus(Duration.ofMinutes(30)), RUN, Optional.empty(), "no answer", live(12), Optional.of(12L),
                List.of(), Map.of());
        assertEquals(Kind.KNOWN, Watch.decide(again, WINDOW, Optional.of(LAST), List.of(offered),
                List.of(new Ended(TOKEN, AT, "done", "", null)), Map.of(), SETTING).kind());
    }

    @Test
    void aStaleSessionsRestartIsOfferedAgain() {
        Started dead = new Started("w-1", AT.minus(SessionCap.STALE), Watch.SOURCE, Severity.PAGE, List.of(Watch.GARRISON_DOWN), "");
        Finding offered = new Finding(Watch.GARRISON_DOWN, Severity.PAGE, AT.minus(Duration.ofHours(4)), "field2", "2222bbbb", AT, 1, 1, "w-1",
                0, AT.minus(SessionCap.STALE), List.of());
        assertNull(Findings.staleClosed(List.of(offered), List.of(dead)).getFirst().restartOfferedAt());
    }

    // The verdict.

    @Test
    void nothingFoundWithLiveRowsIsQuietAndAppendsNothing() {
        Verdict verdict = decide(observed(rows("page/death")), List.of(), List.of());
        assertEquals(Kind.QUIET, verdict.kind());
        assertEquals("2026-11-29T12:00:00Z field2 2222bbbb quiet soldiers=2 status_rows=12", verdict.line());
        assertEquals(List.of(), verdict.append());
        assertEquals(Optional.empty(), verdict.brief());
        assertEquals(new PassRecord(HALF, Map.of("live", AT, "page/death", AT), "field2", AT.minus(Duration.ofHours(1)), "quiet"),
                verdict.pass());
    }

    @Test
    void nothingFoundOfAYoungBuildIsUnproven() {
        Run young = new Run("field3", AT.minusSeconds(60), "3333cccc", "300");
        Observed observed = new Observed(AT, young, Optional.of(0), "", live(0), Optional.of(0L), List.of(), Map.of());
        Verdict verdict = decide(observed, List.of(), List.of());
        assertEquals(Kind.UNPROVEN, verdict.kind());
        assertEquals("2026-11-29T12:00:00Z field3 3333cccc young soldiers=0 status_rows=0", verdict.line());
    }

    @Test
    void aNewDeathIsABriefThatStartsASession() {
        Verdict verdict = decide(observed(rows("page/death", row(DEATH, 1))), List.of(), List.of());
        assertEquals(Kind.BRIEF, verdict.kind());
        assertEquals(List.of(new Started(TOKEN, AT, Watch.SOURCE, Severity.PAGE, List.of(DEATH), "")), verdict.append());
        assertEquals(List.of(new Finding(DEATH, Severity.PAGE, AT, "field2", "2222bbbb", AT, 1, 1, TOKEN, 0, null, DEATH_ROW)), verdict.findings());
        assertEquals("2026-11-29T12:00:00Z field2 2222bbbb page soldiers=2 status_rows=12 page/death=1 brief=" + TOKEN, verdict.line());
        assertTrue(verdict.brief().orElseThrow().contains(DEATH.said()), verdict.brief().orElseThrow());
    }

    @Test
    void aDugFindingNotDoubledIsKnown() {
        Verdict verdict = decide(observed(rows("page/death", row(DEATH, 1))), List.of(dug(DEATH, 2, 2, "w-1", 0)), List.of());
        assertEquals(Kind.KNOWN, verdict.kind());
        assertEquals(List.of(), verdict.append());
        assertEquals(3, verdict.findings().getFirst().count());
        assertTrue(verdict.line().endsWith(" known soldiers=2 status_rows=12 page/death=1"), verdict.line());
    }

    @Test
    void aDugFindingDoubledIsABriefAgain() {
        Verdict verdict = decide(observed(rows("page/death", row(DEATH, 1))), List.of(dug(DEATH, 1, 1, "w-1", 0)),
                List.of(new Started("w-1", AT.minus(Duration.ofHours(1)), Watch.SOURCE, Severity.PAGE, List.of(DEATH), ""),
                        new Ended("w-1", AT.minus(Duration.ofMinutes(40)), "done", "found it", null)));
        assertEquals(Kind.BRIEF, verdict.kind());
        assertEquals(2, verdict.findings().getFirst().dugAtCount());
    }

    @Test
    void aDueFindingWhileASessionIsOpenIsHeldCountedAndNotMarkedDug() {
        List<SessionRecord> open = List.of(new Started("w-1", AT.minus(Duration.ofMinutes(10)), Watch.SOURCE, Severity.PAGE, List.of(FAULT), ""));
        Verdict verdict = decide(observed(rows("page/death", row(DEATH, 1))), List.of(), open);
        assertEquals(Kind.HELD, verdict.kind());
        assertEquals(List.of(), verdict.append());
        assertEquals(Optional.empty(), verdict.brief());
        assertEquals(List.of(new Finding(DEATH, Severity.PAGE, AT, "field2", "2222bbbb", AT, 1, 0, null, 0, null, DEATH_ROW)), verdict.findings());
        assertTrue(verdict.line().endsWith(" held soldiers=2 status_rows=12 page/death=1 held=one-at-a-time"), verdict.line());
    }

    @Test
    void aDueFindingPastTheCapIsHeld() {
        List<SessionRecord> eight = new ArrayList<>();
        for (int i = 1; i <= SessionCap.MOST; i++) {
            eight.add(new Started("s" + i, AT.minus(Duration.ofHours(i)), Watch.SOURCE, Severity.PAGE, List.of(), ""));
            eight.add(new Ended("s" + i, AT.minus(Duration.ofHours(i)).plusSeconds(60), "done", "", null));
        }
        Verdict verdict = decide(observed(rows("page/death", row(DEATH, 1))), List.of(), eight);
        assertEquals(Kind.HELD, verdict.kind());
        assertTrue(verdict.line().endsWith(" held=cap"), verdict.line());
    }

    @Test
    void aDigDueWithinTheSpacingIsHeld() {
        Fingerprint stuck = new Fingerprint("dig/stuck", "Alice", "held");
        Answer dig = new Answer("dig/stuck", Severity.DIG, Outcome.ROWS, List.of(row(stuck, 1)), "");
        List<SessionRecord> recent = List.of(new Started("w-1", AT.minus(Duration.ofMinutes(20)), Watch.SOURCE, Severity.PAGE, List.of(), ""),
                new Ended("w-1", AT.minus(Duration.ofMinutes(10)), "done", "", null));
        Verdict verdict = decide(observed(dig), List.of(), recent);
        assertEquals(Kind.HELD, verdict.kind());
        assertTrue(verdict.line().endsWith(" held=spacing"), verdict.line());
    }

    @Test
    void twoDueInOnePassAreOneBrief() {
        Verdict verdict = decide(observed(rows("page/death", row(DEATH, 1)), rows("page/fault", row(FAULT, 1))), List.of(), List.of());
        assertEquals(Kind.BRIEF, verdict.kind());
        assertEquals(List.of(new Started(TOKEN, AT, Watch.SOURCE, Severity.PAGE, List.of(DEATH, FAULT), "")), verdict.append());
        assertEquals(List.of(1L, 1L), verdict.findings().stream().map(Finding::dugAtCount).toList());
        String brief = verdict.brief().orElseThrow();
        assertTrue(brief.contains(DEATH.said()) && brief.contains(FAULT.said()), brief);
    }

    /** A finding held while a session was open is briefed once the session has ended, though the pass sees it no more. */
    @Test
    void aHeldFindingIsBriefedWhenTheSessionEnds() {
        List<SessionRecord> ended = List.of(new Started("w-1", AT.minus(Duration.ofMinutes(40)), Watch.SOURCE, Severity.PAGE, List.of(FAULT), ""),
                new Ended("w-1", AT.minus(Duration.ofMinutes(5)), "done", "the fault traced", null));
        Verdict verdict = decide(observed(), List.of(dug(DEATH, 1, 0, null, 0)), ended);
        assertEquals(Kind.BRIEF, verdict.kind());
        assertTrue(verdict.line().endsWith(" page soldiers=2 status_rows=12 brief=" + TOKEN), verdict.line());
    }

    @Test
    void aStaleSessionIsClosedAndItsFindingsBriefedOnceMore() {
        Started dead = new Started("w-1", AT.minus(SessionCap.STALE).minusSeconds(60), Watch.SOURCE, Severity.PAGE, List.of(DEATH), "");
        Verdict verdict = decide(observed(), List.of(dug(DEATH, 1, 1, "w-1", 0)), List.of(dead));
        assertEquals(Kind.BRIEF, verdict.kind());
        assertEquals(List.of(new Ended("w-1", AT, "stale", "no done within 3 hours", SPENT.total()),
                new Started(TOKEN, AT, Watch.SOURCE, Severity.PAGE, List.of(DEATH), "")), verdict.append());
        assertEquals(List.of(new Finding(DEATH, Severity.PAGE, AT.minus(Duration.ofHours(1)), "field2", "2222bbbb", AT.minus(Duration.ofMinutes(30)),
                1, 1, TOKEN, 1)), verdict.findings());
        assertTrue(verdict.brief().orElseThrow().contains("w-1 went stale"), verdict.brief().orElseThrow());
    }

    @Test
    void aSecondStaleSessionIsClosedAndNothingBriefed() {
        Started dead = new Started("w-2", AT.minus(SessionCap.STALE).minusSeconds(60), Watch.SOURCE, Severity.PAGE, List.of(DEATH), "");
        Verdict verdict = decide(observed(), List.of(dug(DEATH, 1, 1, "w-2", 1)), List.of(dead));
        assertEquals(Kind.QUIET, verdict.kind());
        assertEquals(List.of(new Ended("w-2", AT, "stale", "no done within 3 hours", SPENT.total())), verdict.append());
        assertTrue(verdict.line().endsWith(" quiet soldiers=2 status_rows=12 stale=w-2"), verdict.line());
    }

    // A PAGE no session has dug doesn't expire (operator, 2026-12-01).

    /** The death, last seen at {@code lastSeen} and not since, dug at {@code dugAt}. */
    private static Finding deathSeen(Instant lastSeen, long dugAt, String session, int staleRetries) {
        return new Finding(DEATH, Severity.PAGE, lastSeen, "field2", "2222bbbb", lastSeen, 1, dugAt, session, staleRetries);
    }

    private static final Instant FIVE_HOURS = AT.minus(Duration.ofHours(5));

    @Test
    void aDeathHeldFiveHoursBehindASessionIsStillThereAndDue() {
        Finding held = deathSeen(FIVE_HOURS, 0, null, 0);
        Verdict verdict = decide(observed(), List.of(held), List.of(open("w-1", Severity.PAGE, FAULT)));
        assertEquals(Kind.HELD, verdict.kind());
        assertEquals(List.of(held), verdict.findings());
    }

    /** The session may yet dig it: kept, not due. */
    @Test
    void aDeathGivenToASessionStillOpenIsKeptFiveHoursUnseen() {
        Finding given = deathSeen(FIVE_HOURS, 1, "w-1", 0);
        Verdict verdict = decide(observed(), List.of(given), List.of(open("w-1", Severity.PAGE, DEATH)));
        assertEquals(Kind.QUIET, verdict.kind());
        assertEquals(List.of(given), verdict.findings());
    }

    @Test
    void aDeathGivenToASessionGoneStaleFiveHoursUnseenIsBriefedOnceMore() {
        Started dead = new Started("w-1", AT.minus(SessionCap.STALE).minusSeconds(60), Watch.SOURCE, Severity.PAGE, List.of(DEATH), "");
        Verdict verdict = decide(observed(), List.of(deathSeen(FIVE_HOURS, 1, "w-1", 0)), List.of(dead));
        assertEquals(Kind.BRIEF, verdict.kind());
        assertTrue(verdict.brief().orElseThrow().contains("w-1 went stale"), verdict.brief().orElseThrow());
    }

    @Test
    void aDeathGivenUpAtASecondStaleSessionIsDroppedFourHoursUnseen() {
        Started dead = new Started("w-2", AT.minus(SessionCap.STALE).minusSeconds(60), Watch.SOURCE, Severity.PAGE, List.of(DEATH), "");
        Verdict verdict = decide(observed(), List.of(deathSeen(AT.minus(Findings.EXPIRY_PAGE), 1, "w-2", 1)), List.of(dead));
        assertEquals(Kind.QUIET, verdict.kind());
        assertEquals(List.of(), verdict.findings());
    }

    /** The review's input: dug at 1 by a session that ended done, a second death since, held 4 hours by the cap. */
    @Test
    void aDeathDugThenDoubledAndHeldFourHoursIsStillThereAndDue() {
        List<SessionRecord> ledger = new ArrayList<>();
        for (int i = 1; i <= SessionCap.MOST; i++) {
            ledger.add(new Started("s" + i, AT.minus(Duration.ofHours(i)), Watch.SOURCE, Severity.PAGE, List.of(DEATH), ""));
            ledger.add(new Ended("s" + i, AT.minus(Duration.ofHours(i)).plusSeconds(60), "done", "", null));
        }
        Finding doubled = new Finding(DEATH, Severity.PAGE, FIVE_HOURS, "field2", "2222bbbb", AT.minus(Findings.EXPIRY_PAGE), 2, 1, "s8", 0);
        Verdict verdict = decide(observed(), List.of(doubled), ledger);
        assertEquals(Kind.HELD, verdict.kind());
        assertEquals(List.of(doubled), verdict.findings());
    }

    @Test
    void aDeathDugByADoneSessionIsDroppedFourHoursUnseenAndNewWhenItReturns() {
        List<SessionRecord> ledger = List.of(new Started("w-1", AT.minus(Duration.ofHours(4)), Watch.SOURCE, Severity.PAGE, List.of(DEATH), ""),
                new Ended("w-1", AT.minus(Duration.ofHours(3)), "done", "found it", null));
        Finding dug = deathSeen(AT.minus(Findings.EXPIRY_PAGE), 1, "w-1", 0);
        assertEquals(List.of(), decide(observed(), List.of(dug), ledger).findings());
        Verdict back = decide(observed(rows("page/death", row(DEATH, 1))), List.of(dug), ledger);
        assertEquals(Kind.BRIEF, back.kind());
        assertEquals(AT, back.findings().getFirst().firstSeen(), "new");
    }

    // The token cap at a stale close.

    /** A stale session at the cap is closed stale with its spend: that it was capped is derived from the number. */
    @Test
    void aStaleSessionAtTheCapIsClosedStaleWithItsSpend() {
        Started dead = new Started("w-1", AT.minus(SessionCap.STALE).minusSeconds(60), Watch.SOURCE, Severity.PAGE, List.of(DEATH), "abc");
        Verdict verdict = Watch.decide(observed(), WINDOW, Optional.of(LAST), List.of(dug(DEATH, 1, 1, "w-1", 0)), List.of(dead),
                Map.of("w-1", new SpendReading.Read(new Spend(1_000_000, List.of(new AgentSpend("a1", 500_000))))), SETTING);
        assertEquals(new Ended("w-1", AT, "stale", "no done within 3 hours", 1_500_000L), verdict.append().getFirst());
        assertTrue(verdict.line().contains(" stale=w-1"), verdict.line());
    }

    // A PAGE preempts a DIG session's lock (operator, 2026-12-01).

    private static final Fingerprint STUCK = new Fingerprint("dig/stuck", "Alice", "held");

    private static Answer stuck() {
        return new Answer("dig/stuck", Severity.DIG, Outcome.ROWS, List.of(row(STUCK, 1)), "");
    }

    private static Started open(String token, Severity severity, Fingerprint print) {
        return new Started(token, AT.minus(Duration.ofMinutes(40)), Watch.SOURCE, severity, List.of(print), "");
    }

    @Test
    void aDeathWhileADigSessionIsOpenIsBriefedAndBothAreOpen() {
        List<SessionRecord> ledger = List.of(open("w-1", Severity.DIG, STUCK));
        Verdict verdict = decide(observed(rows("page/death", row(DEATH, 1))), List.of(), ledger);
        assertEquals(Kind.BRIEF, verdict.kind());
        assertEquals(List.of(new Started(TOKEN, AT, Watch.SOURCE, Severity.PAGE, List.of(DEATH), "")), verdict.append());
        List<SessionRecord> after = new ArrayList<>(ledger);
        after.addAll(verdict.append());
        assertEquals(List.of("w-1", TOKEN), SessionCap.open(after).stream().map(Started::token).toList());
    }

    /**
     * The PAGE that preempts a DIG session is given the PAGEs alone: a DIG due waits, undug, until no session is open,
     * and the brief names it as waiting - neither known nor another session's.
     */
    @Test
    void aPageBriefedWhileADigIsOpenCarriesThePagesAlone() {
        List<SessionRecord> ledger = List.of(open("w-1", Severity.DIG, FAULT));
        Verdict verdict = decide(observed(rows("page/death", row(DEATH, 1)), stuck()), List.of(), ledger);
        assertEquals(List.of(new Started(TOKEN, AT, Watch.SOURCE, Severity.PAGE, List.of(DEATH), "")), verdict.append());
        String brief = verdict.brief().orElseThrow();
        String yours = brief.substring(brief.indexOf("Yours, by fingerprint"), brief.indexOf("Due, waiting for the sessions open to end:"));
        assertTrue(yours.contains(DEATH.said()) && !yours.contains(STUCK.said()), brief);
        String waiting = brief.substring(brief.indexOf("Due, waiting for the sessions open to end:"), brief.indexOf("Other open findings"));
        assertTrue(waiting.contains("- " + STUCK.said() + ": 1 in all"), brief);
        assertFalse(brief.substring(brief.indexOf("Other open findings")).contains(STUCK.said()), brief);
        Finding left = verdict.findings().stream().filter(f -> f.print().equals(STUCK)).findFirst().orElseThrow();
        assertEquals(0, left.dugAtCount());
        assertNull(left.session());
    }

    @Test
    void aDigWhileAPageSessionIsOpenIsHeld() {
        Verdict verdict = decide(observed(stuck()), List.of(), List.of(open("w-1", Severity.PAGE, DEATH)));
        assertEquals(Kind.HELD, verdict.kind());
        assertTrue(verdict.line().endsWith(" held=one-at-a-time"), verdict.line());
    }

    @Test
    void twoStaleSessionsAreBothClosedInOnePass() {
        Started dig = new Started("w-1", AT.minus(Duration.ofHours(4)), Watch.SOURCE, Severity.DIG, List.of(STUCK), "");
        Started page = new Started("w-2", AT.minus(Duration.ofHours(3).plusMinutes(5)), Watch.SOURCE, Severity.PAGE, List.of(DEATH), "");
        Verdict verdict = decide(observed(), List.of(), List.of(dig, page));
        assertEquals(List.of(new Ended("w-1", AT, "stale", "no done within 3 hours", SPENT.total()),
                new Ended("w-2", AT, "stale", "no done within 3 hours", SPENT.total())), verdict.append());
        assertTrue(verdict.line().endsWith(" stale=w-1,w-2"), verdict.line());
    }

    /** A spend that couldn't be read never holds the close: it is said, and the findings are taken up as before. */
    @Test
    void aStaleSessionWhoseSpendWasntReadIsClosedSayingWhy() {
        Started dead = new Started("w-1", AT.minus(SessionCap.STALE).minusSeconds(60), Watch.SOURCE, Severity.PAGE, List.of(DEATH), "abc");
        Verdict verdict = Watch.decide(observed(), WINDOW, Optional.of(LAST), List.of(dug(DEATH, 1, 1, "w-1", 0)), List.of(dead),
                Map.of("w-1", new SpendReading.Unread("no abc.jsonl")), SETTING);
        assertEquals(new Ended("w-1", AT, "stale", "no done within 3 hours; spend unread: no abc.jsonl", null), verdict.append().getFirst());
        assertEquals(Kind.BRIEF, verdict.kind());
    }

    @Test
    void aStaleSessionWithNoSpendReadIsTheShellsFaultNamed() {
        Started dead = new Started("w-1", AT.minus(SessionCap.STALE).minusSeconds(60), Watch.SOURCE, Severity.PAGE, List.of(DEATH), "abc");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> Watch.decide(observed(), WINDOW, Optional.of(LAST), List.of(), List.of(dead), Map.of(), SETTING));
        assertTrue(e.getMessage().contains("w-1"), e.getMessage());
    }

    /** A brief's session is started naming the Claude Code session the pass runs in, so its spend can be read. */
    @Test
    void aBriefsSessionNamesTheClaudeCodeSessionItRunsIn() {
        Setting in = new Setting(SETTING.launcher(), SETTING.mainCheckout(), SETTING.statusUrl(), "", "abc");
        Verdict verdict = Watch.decide(observed(rows("page/death", row(DEATH, 1))), WINDOW, Optional.of(LAST), List.of(), List.of(), Map.of(), in);
        assertEquals(List.of(new Started(TOKEN, AT, Watch.SOURCE, Severity.PAGE, List.of(DEATH), "abc")), verdict.append());
    }

    /** The store not answering is a brief at PAGE, never quiet, and the window isn't moved on: the next pass reads it. */
    @Test
    void theStoreDownIsABriefAndTheWindowStays() {
        Answer control = new Answer("live", Severity.PAGE, Outcome.NO_ANSWER, List.of(), "no answer (exit 7): refused");
        Observed observed = new Observed(AT, RUN, Optional.of(2), "", control, Optional.empty(), List.of(), Map.of());
        Verdict verdict = decide(observed, List.of(), List.of());
        assertEquals(Kind.BRIEF, verdict.kind());
        assertEquals(new PassRecord(HALF, Map.of(), "field2", AT.minus(Duration.ofHours(1)), "page"), verdict.pass());
        assertTrue(verdict.line().contains(" page soldiers=2 status_rows=unread store/clickhouse=1 brief="), verdict.line());
    }

    /**
     * F2: each query's watermark moves by its own answer: answered on, refused, unanswered or not asked kept - one with
     * none yet kept at the {@code since} it was, or would have been, asked with.
     */
    @Test
    void eachQueryMovesItsOwnWatermark() {
        Answer refused = new Answer("page/fault", Severity.PAGE, Outcome.REFUSED, List.of(), "refused, Code: 47: x");
        Answer gone = new Answer("page/sink-stopped", Severity.PAGE, Outcome.NO_ANSWER, List.of(), "no answer (exit 52)");
        Instant fresh = HALF.minusSeconds(1200);
        Window window = new Window(HALF, Map.of("page/fault", HALF.minusSeconds(600), "dig/stuck", HALF.minusSeconds(900)),
                Map.of(Severity.PAGE, fresh, Severity.DIG, HALF), AT, false);
        Observed observed = new Observed(AT, RUN, Optional.of(2), "", live(12), Optional.of(12L), List.of(rows("page/death"), refused, gone),
                Map.of("page/later", Severity.PAGE, "dig/stuck", Severity.DIG, "dig/new", Severity.DIG));
        Verdict verdict = Watch.decide(observed, window, Optional.of(LAST), List.of(), List.of(), Map.of(), SETTING);
        assertEquals(Map.of("live", AT, "page/death", AT, "page/fault", HALF.minusSeconds(600), "dig/stuck", HALF.minusSeconds(900),
                "page/sink-stopped", fresh, "page/later", fresh, "dig/new", HALF), verdict.pass().read());
    }

    @Test
    void theWholeSetAnsweredMovesItsTimeOn() {
        Window full = new Window(HALF, Map.of(), fresh(HALF), AT, true);
        Verdict verdict = Watch.decide(observed(), full, Optional.empty(), List.of(), List.of(), Map.of(), SETTING);
        assertEquals(new PassRecord(HALF, Map.of("live", AT), "field2", AT, "quiet"), verdict.pass());
    }

    @Test
    void theFetchsStalenessIsSaidInTheLine() {
        Setting stale = new Setting(SETTING.launcher(), SETTING.mainCheckout(), SETTING.statusUrl(), "fetch failed", "");
        Verdict verdict = Watch.decide(observed(), WINDOW, Optional.empty(), List.of(), List.of(), Map.of(), stale);
        assertTrue(verdict.line().endsWith(" quiet soldiers=2 status_rows=12; stale: fetch failed"), verdict.line());
    }

    @Test
    void theGarrisonDownDoubledIsBriefedWithItsRestartGiven() {
        Observed down = new Observed(AT, RUN, Optional.empty(), "no answer", live(12), Optional.of(12L), List.of(), Map.of());
        Finding offered = new Finding(Watch.GARRISON_DOWN, Severity.PAGE, AT.minus(Duration.ofHours(1)), "field2", "2222bbbb", HALF, 1, 1,
                "w-1", 0, AT.minus(Duration.ofMinutes(30)), List.of());
        Verdict verdict = decide(down, List.of(offered),
                List.of(new Started("w-1", AT.minus(Duration.ofMinutes(30)), Watch.SOURCE, Severity.PAGE, List.of(Watch.GARRISON_DOWN), ""),
                        new Ended("w-1", AT.minus(Duration.ofMinutes(20)), "done", "restarted; still down", null)));
        assertEquals(Kind.BRIEF, verdict.kind());
        assertFalse(verdict.brief().orElseThrow().contains("deploy.sh"), verdict.brief().orElseThrow());
    }
}
