package io.github.jayessdeesea.minecraft.landing;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static io.github.jayessdeesea.minecraft.landing.Fixtures.RUN;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.T0;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.batchId;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.flake;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.halted;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.id;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.journal;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.passed;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.probe;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.red;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.resumed;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.seen;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.sha;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.stacked;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.unbuilt;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.verified;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code landing state --json}'s view, the rows of backlog/objective-lifecycle.md's 3b (V1-V15): each entry's state,
 * reason, culprit, candidate, the main it was built on and its {@code Backlog-Item} values, and which entries the view
 * holds. Items are handed in as the shell read them from where {@link StateView#itemsFrom} says.
 */
class StateViewTest {

    private static final String VERIFY = "sh tools/ops/verify.sh";
    private static final Landings NONE = new Landings(Map.of());
    private static final List<String> A = List.of("backlog/a.md");

    private static QueueView.EntryView view(int id, List<JournalRecord> journal, Landings landed, List<String> items) {
        return StateView.entry(id(id), journal, landed, items, VERIFY);
    }

    private static JournalRecord.Failed charged(int id, List<String> items) {
        return new JournalRecord.Failed(RUN, T0, id(id), FailReason.BUILD_FAILED, "BUILD FAILURE", items);
    }

    /** V1: queued, nothing journaled; its items its request's. */
    @Test
    void queued() {
        assertEquals(new StateView.Items.Request(id(1)), StateView.itemsFrom(id(1), List.of(), NONE));
        assertEquals(new QueueView.EntryView(id(1), id(1).submitted(), "QUEUED", null, null, List.of(), null, null, null, A),
                view(1, List.of(), NONE, A));
    }

    /** V2: verifying, its candidate the last attempt's and built on its batch's base - for a middle member too. */
    @Test
    void verifyingWithItsBaseAndCandidate() {
        List<JournalRecord> j = journal(stacked(1, 1, 2, 3));
        QueueView.EntryView middle = view(2, j, NONE, A);
        assertEquals("VERIFYING", middle.state());
        assertEquals(sha(102), middle.candidate());
        assertEquals(sha(1), middle.builtOn());
        assertNull(middle.culprit());
        assertEquals(new StateView.Items.Request(id(2)), StateView.itemsFrom(id(2), j, NONE));
    }

    /** V3: landed, its candidate main's commit, its items read from that commit. */
    @Test
    void landed() {
        List<JournalRecord> j = journal(stacked(1, 1), probe(101, Scope.WHOLE), passed(), verified(1, 101));
        Landings on = new Landings(Map.of(id(1), sha(101)));
        assertEquals(new StateView.Items.OnMain(sha(101)), StateView.itemsFrom(id(1), j, on));
        QueueView.EntryView e = view(1, j, on, A);
        assertEquals("LANDED", e.state());
        assertEquals(sha(101), e.candidate());
        assertEquals(sha(1), e.builtOn());
        assertEquals(A, e.items());
    }

    /** V4: a batch of 3, the middle charged - its culprit whole, the others queued again, uncharged. */
    @Test
    void aBatchOfThreeWithTheMiddleCharged() {
        List<JournalRecord> j = journal(stacked(1, 1, 2, 3), probe(103, Scope.WHOLE), red("a.ATest"),
                probe(103, Scope.TESTS, "a.ATest"), red("a.ATest"), probe(101, Scope.TESTS, "a.ATest"), passed(),
                probe(102, Scope.TESTS, "a.ATest"), red("a.ATest"), charged(2, A));
        QueueView.EntryView middle = view(2, j, NONE, A);
        assertEquals("FAILED", middle.state());
        assertEquals("BUILD_FAILED", middle.reason());
        assertEquals(new QueueView.Charge(batchId(1), sha(102), List.of("a.ATest"), "git checkout " + sha(102)
                + " && VERIFY_SCOPE=tests VERIFY_TESTS=a.ATest " + VERIFY), middle.culprit());
        assertEquals(new StateView.Items.Settled(A), StateView.itemsFrom(id(2), j, NONE));
        for (int other : new int[]{1, 3}) {
            QueueView.EntryView e = view(other, j, NONE, List.of());
            assertEquals("QUEUED", e.state(), "entry " + other);
            assertNull(e.culprit(), "entry " + other);
        }
    }

    /** V5: a batch of one red naming no class: charged, reproduced on the build alone. */
    @Test
    void aBatchOfOneRedNamingNoClass() {
        List<JournalRecord> j = journal(stacked(1, 1), probe(101, Scope.WHOLE), unbuilt(), charged(1, A));
        assertEquals(new QueueView.Charge(batchId(1), sha(101), List.of(), "git checkout " + sha(101)
                + " && VERIFY_SCOPE=build " + VERIFY), view(1, j, NONE, A).culprit());
    }

    /** V6: failed at the cap: no culprit, its candidate and base its last attempt's. */
    @Test
    void failedAtTheCapNoCulprit() {
        List<JournalRecord> j = journal(stacked(1, 1),
                new JournalRecord.Failed(RUN, T0, id(1), FailReason.ATTEMPTS, "the entry's cap", A));
        QueueView.EntryView e = view(1, j, NONE, A);
        assertEquals("FAILED", e.state());
        assertEquals("ATTEMPTS", e.reason());
        assertEquals("the entry's cap", e.detail());
        assertNull(e.culprit());
        assertEquals(sha(101), e.candidate());
        assertEquals(sha(1), e.builtOn());
    }

    /** V7: bounced on a conflict: the files named, built on the last main seen before the bounce, no candidate. */
    @Test
    void bouncedConflict() {
        List<JournalRecord> j = journal(seen(5), seen(6), new JournalRecord.Bounced(RUN, T0, id(1), BounceReason.CONFLICT,
                List.of("x"), A), seen(7));
        QueueView.EntryView e = view(1, j, NONE, A);
        assertEquals("BOUNCED", e.state());
        assertEquals("CONFLICT", e.reason());
        assertEquals(List.of("x"), e.named());
        assertEquals(sha(6), e.builtOn());
        assertNull(e.candidate());
    }

    /** V8: a malformed request's items are never read - git cannot read it as a request - so it bounces with none. */
    @Test
    void bouncedMalformedNoItems() {
        assertFalse(BounceReason.MALFORMED.readsItems());
        for (BounceReason reason : BounceReason.values()) {
            assertEquals(reason != BounceReason.MALFORMED, reason.readsItems(), reason.name());
        }
        List<JournalRecord> j = journal(new JournalRecord.Bounced(RUN, T0, id(1), BounceReason.MALFORMED, List.of()));
        assertEquals(new StateView.Items.Settled(List.of()), StateView.itemsFrom(id(1), j, NONE));
    }

    /** V9: withdrawn, its items its Withdrawn's. */
    @Test
    void withdrawn() {
        List<JournalRecord> j = journal(new JournalRecord.Withdrawn(RUN, T0, id(1), A));
        assertEquals(new StateView.Items.Settled(A), StateView.itemsFrom(id(1), j, NONE));
        assertEquals("WITHDRAWN", view(1, j, NONE, A).state());
    }

    /** V10: a flake is no one's: queued again once it ends, verifying once re-formed - no culprit either way. */
    @Test
    void aFlakeReformedNoCulprit() {
        List<JournalRecord> over = journal(stacked(1, 1, 2), probe(102, Scope.WHOLE), red("a.ATest"),
                probe(102, Scope.TESTS, "a.ATest"), passed(), flake(102, "a.ATest"));
        assertEquals("QUEUED", view(2, over, NONE, A).state());
        assertNull(view(2, over, NONE, A).culprit());
        List<JournalRecord> reformed = journal(over, stacked(2, 1, 2));
        assertEquals("VERIFYING", view(2, reformed, NONE, A).state());
        assertNull(view(2, reformed, NONE, A).culprit());
    }

    /** V11: a settle record written before items were: read as naming none. */
    @Test
    void aSettleRecordFromBeforeNamesNoItems() {
        JournalRecord old = new JournalCodec().read("{\"type\":\"Failed\",\"run\":\"00000000000000a1\","
                + "\"at\":\"2026-11-26T12:00:00Z\",\"id\":\"20261126T120001Z-00000001\",\"reason\":\"TIMED_OUT\","
                + "\"detail\":\"45 min, twice\"}");
        assertEquals(new StateView.Items.Settled(List.of()), StateView.itemsFrom(id(1), List.of(old), NONE));
        assertEquals(List.of(), view(1, List.of(old), NONE, List.of()).items());
    }

    /** V12, V13: the window - every entry unsettled, and every one submitted within the 14 days a failure is kept. */
    @Test
    void theWindow() {
        Instant now = id(1).submitted().plus(Duration.ofDays(15));
        List<JournalRecord> j = journal(charged(1, A));
        assertEquals(List.of(), StateView.window(j, NONE, Set.of(), now), "settled 15 days ago");
        assertEquals(List.of(id(2)), StateView.window(j, NONE, Set.of(id(2)), now), "queued 15 days ago, unsettled");
        Instant edge = id(1).submitted().plus(Triage.KEEP_FAILED);
        assertEquals(List.of(id(1)), StateView.window(j, NONE, Set.of(), edge), "settled 14 days ago to the second");
        assertEquals(List.of(id(1), id(2), id(3)), StateView.window(journal(stacked(1, 3, 1)),
                new Landings(Map.of(id(2), sha(9))), Set.of(), T0), "journaled, landed, oldest first");
    }

    /** V14: a halt in force is the view's, and a resumed one is none. */
    @Test
    void aHalt() {
        assertEquals(halted().reason(), StateView.queue(T0, sha(1), journal(halted()), List.of()).halted());
        assertNull(StateView.queue(T0, sha(1), journal(halted(), resumed()), List.of()).halted());
    }

    /** V15: two trailers, in their order. */
    @Test
    void twoTrailersInOrder() {
        List<String> two = List.of("backlog/b.md", "backlog/a.md");
        List<JournalRecord> j = journal(new JournalRecord.Withdrawn(RUN, T0, id(1), two));
        assertEquals(new StateView.Items.Settled(two), StateView.itemsFrom(id(1), j, NONE));
        assertEquals(two, view(1, j, NONE, two).items());
    }

    /**
     * Written in ASCII alone, whatever the console's code page: anything outside it escaped as JSON's {@code \\uXXXX},
     * so a detail, a halt, a file named or an item reads back as it was.
     */
    @Test
    void nonAsciiIsEscaped() {
        List<JournalRecord> j = journal(stacked(1, 1), new JournalRecord.Failed(RUN, T0, id(1), FailReason.ATTEMPTS,
                "café — π", List.of("backlog/ünï.md")), new JournalRecord.Halted(RUN, T0, "halt ✓"));
        String said = StateView.json(StateView.queue(T0, sha(1), j, List.of(view(1, j, NONE, List.of("backlog/ünï.md")))));
        assertTrue(said.chars().allMatch(c -> c < 0x80), said);
        assertTrue(said.contains("\"detail\":\"caf\\u00E9 \\u2014 \\u03C0\""), said);
        assertTrue(said.contains("\"halted\":\"halt \\u2713\""), said);
        assertTrue(said.contains("\"items\":[\"backlog/\\u00FCn\\u00EF.md\"]"), said);
    }

    /**
     * Today's answer, pinned (backlog/objective-lifecycle.md, Risks): a batch of one ended by a fault that does not
     * resume it - here a verify's cap, once, the entry's own fault - reads VERIFYING, though nothing verifies, until the
     * next pass or run forms it again. Whether it resumes is {@code Integrator.resumes}', over main and the policy, not the journal's alone.
     */
    @Test
    void aBatchOfOneEndedByAFaultReadsVerifying() {
        List<JournalRecord> j = journal(stacked(1, 1), probe(101, Scope.WHOLE),
                Fixtures.fault(FaultKind.VERIFY_TIMEOUT, 1, 1, 5));
        assertEquals("VERIFYING", view(1, j, NONE, A).state());
    }

    /** The form written, pinned: version 1, every field present, null where there is none, one line. */
    @Test
    void theJsonForm() {
        QueueView v = StateView.queue(T0, sha(1), List.of(), List.of(view(1, List.of(), NONE, A)));
        String z39 = "000000000000000000000000000000000000000";
        assertEquals("{\"version\":1,\"at\":\"2026-11-26T12:00:00Z\",\"main\":\"" + z39 + "1\",\"halted\":null,"
                + "\"entries\":[{\"id\":\"20261126T120001Z-00000001\",\"submitted\":\"2026-11-26T12:00:01Z\","
                + "\"state\":\"QUEUED\",\"reason\":null,\"detail\":null,\"named\":[],\"culprit\":null,\"candidate\":null,"
                + "\"builtOn\":null,\"items\":[\"backlog/a.md\"]}]}", StateView.json(v));
        List<JournalRecord> red = journal(stacked(1, 1), probe(101, Scope.WHOLE), unbuilt(), charged(1, A));
        String said = StateView.json(StateView.queue(T0, sha(1), red, List.of(view(1, red, NONE, A))));
        assertTrue(said.contains("\"culprit\":{\"batch\":\"20261126T130001Z-00000001\",\"candidate\":\"" + sha(101).value()
                + "\",\"failing\":[],\"reproduce\":\"git checkout "), said);
    }
}
