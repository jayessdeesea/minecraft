package io.github.jayessdeesea.minecraft.landing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import static io.github.jayessdeesea.minecraft.landing.Fixtures.RUN;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.T0;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.batchId;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.id;
import static io.github.jayessdeesea.minecraft.landing.Fixtures.sha;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The journal's lines: each record one JSON object on one line, read back to the record it was; anything else refused. */
class JournalCodecTest {

    private final JournalCodec codec = new JournalCodec();

    static Stream<Arguments> records() {
        Instant late = Instant.parse("2026-11-26T12:34:56.789Z");
        return Stream.of(
                Arguments.of(new JournalRecord.Attempt(RUN, T0, id(1), sha(7), sha(6))),
                Arguments.of(new JournalRecord.Verified(RUN, late, id(1), sha(7), sha(6))),
                Arguments.of(new JournalRecord.Verified(RUN, late, id(1), sha(7), sha(6), "no verify: 2 paths")),
                Arguments.of(new JournalRecord.Failed(RUN, T0, id(1), FailReason.TIMED_OUT, "45 min, twice")),
                Arguments.of(new JournalRecord.Failed(RUN, T0, id(1), FailReason.STALLED, "quiet 10m, twice")),
                Arguments.of(new JournalRecord.Fault(RUN, T0, FaultKind.VERIFY_STALLED, id(1), "wrote nothing for 10m")),
                Arguments.of(new JournalRecord.Bounced(RUN, T0, id(1), BounceReason.CONFLICT,
                        List.of("app/pom.xml", "docs/a \"b\".md", "ünïcode/π.txt"))),
                Arguments.of(new JournalRecord.Bounced(RUN, T0, id(1), BounceReason.NOTHING_TO_LAND, List.of())),
                Arguments.of(new JournalRecord.Withdrawn(RUN, T0, id(1))),
                Arguments.of(new JournalRecord.Fault(RUN, T0, FaultKind.OUTSIDE_PUSH, id(1), "main moved\nunder it")),
                Arguments.of(new JournalRecord.Fault(RUN, T0, FaultKind.AUDIT, null, "I1: merge commit on main")),
                Arguments.of(new JournalRecord.Halted(RUN, T0, "push refused three times")),
                Arguments.of(new JournalRecord.Resumed(RUN, T0, "the deploy key put back")),
                Arguments.of(new JournalRecord.SeenMain(RUN, T0, sha(9))),
                Arguments.of(new JournalRecord.Adopted(RUN, T0, sha(9), "pushed by hand in an outage")),
                Arguments.of(new JournalRecord.Cutover(RUN, T0, sha(9))),
                Arguments.of(new JournalRecord.Attempt(RUN, T0, id(1), sha(7), sha(6), batchId(1))),
                Arguments.of(new JournalRecord.Verified(RUN, late, id(1), sha(7), sha(6), null, batchId(1))),
                Arguments.of(new JournalRecord.Verified(RUN, late, id(1), sha(7), sha(6), "no verify", batchId(1))),
                Arguments.of(new JournalRecord.Fault(RUN, T0, FaultKind.VERIFY_STALLED, null, "quiet", batchId(1))),
                Arguments.of(new JournalRecord.Fault(RUN, T0, FaultKind.VERIFY_TIMEOUT, id(1), "cap", batchId(1))),
                Arguments.of(new JournalRecord.Batch(RUN, T0, batchId(1), sha(1), List.of(
                        new Member(id(1), sha(7), sha(1), null), new Member(id(2), sha(8), sha(7), "docs only")))),
                Arguments.of(new JournalRecord.Probe(RUN, T0, sha(8), Scope.WHOLE, List.of())),
                Arguments.of(new JournalRecord.Probe(RUN, T0, sha(8), Scope.BUILD, List.of())),
                Arguments.of(new JournalRecord.Probe(RUN, T0, sha(8), Scope.TESTS, List.of("a.ATest", "b.BTest"))),
                Arguments.of(new JournalRecord.Batch(RUN, T0, batchId(1), sha(1),
                        List.of(new Member(id(1), sha(7), sha(1), null)), "changes the gate: verify.sh")),
                Arguments.of(new JournalRecord.Probed(RUN, T0, true, List.of(), List.of(), List.of())),
                Arguments.of(new JournalRecord.Probed(RUN, T0, false, List.of("a.ATest"), List.of("app"),
                        List.of("[ERROR] Tests run: 3, Failures: 1", "[INFO] BUILD FAILURE"))),
                Arguments.of(new JournalRecord.Probed(RUN, T0, false, List.of(), List.of(), List.of("[ERROR] cannot find symbol"))),
                Arguments.of(new JournalRecord.Held(RUN, T0, id(3), List.of("docs/a.md"), List.of(id(1), id(2)))),
                Arguments.of(new JournalRecord.Flake(RUN, T0, sha(8), List.of("a.ATest"))),
                Arguments.of(new JournalRecord.Failed(RUN, T0, id(1), FailReason.BUILD_FAILED, "red", ITEMS)),
                Arguments.of(new JournalRecord.Bounced(RUN, T0, id(1), BounceReason.CONFLICT, List.of("x"), ITEMS)),
                Arguments.of(new JournalRecord.Withdrawn(RUN, T0, id(1), ITEMS)));
    }

    private static final List<String> ITEMS = List.of("backlog/b.md", "backlog/a.md");

    /**
     * A settle record's items, last on its line and only when it names some: a record naming none is the line written
     * before items were, so every journal reads on - and a line with an empty list is not this codec's.
     */
    @Test
    void theSettleLinesItems() {
        String items = ",\"items\":[\"backlog/b.md\",\"backlog/a.md\"]}";
        String failed = "{\"type\":\"Failed\"," + HEAD + ONE + "\"reason\":\"BUILD_FAILED\",\"detail\":\"red\"";
        String bounced = "{\"type\":\"Bounced\"," + HEAD + ONE + "\"reason\":\"CONFLICT\",\"named\":[\"x\"]";
        String withdrawn = "{\"type\":\"Withdrawn\"," + HEAD + "\"id\":\"20261126T120001Z-00000001\"";
        assertEquals(failed + items, codec.write(new JournalRecord.Failed(RUN, T0, id(1), FailReason.BUILD_FAILED, "red",
                ITEMS)));
        assertEquals(bounced + items, codec.write(new JournalRecord.Bounced(RUN, T0, id(1), BounceReason.CONFLICT,
                List.of("x"), ITEMS)));
        assertEquals(withdrawn + items, codec.write(new JournalRecord.Withdrawn(RUN, T0, id(1), ITEMS)));
        assertEquals(failed + "}", codec.write(new JournalRecord.Failed(RUN, T0, id(1), FailReason.BUILD_FAILED, "red",
                List.of())));
        assertEquals(withdrawn + "}", codec.write(new JournalRecord.Withdrawn(RUN, T0, id(1))));
        for (String line : List.of(failed + "}", bounced + "}", withdrawn + "}")) {
            assertEquals(List.of(), ((JournalRecord) codec.read(line)).items(), line);
            assertEquals(line, codec.write(codec.read(line)));
        }
        assertThrows(JournalFormatException.class, () -> codec.read(withdrawn + ",\"items\":[]}"));
    }

    /** The new lines' form, pinned as the old ones are: each field where it stands now stands for good. */
    @Test
    void theBatchLineForms() {
        String batch = ",\"batch\":\"20261126T130001Z-00000001\"";
        assertEquals("{\"type\":\"Attempt\"," + HEAD + ONE + C7P6 + batch + "}",
                codec.write(new JournalRecord.Attempt(RUN, T0, id(1), sha(7), sha(6), batchId(1))));
        // batch after exempt, whether or not exempt is on the line
        assertEquals("{\"type\":\"Verified\"," + HEAD + ONE + C7P6 + ",\"exempt\":\"no verify\"" + batch + "}",
                codec.write(new JournalRecord.Verified(RUN, T0, id(1), sha(7), sha(6), "no verify", batchId(1))));
        assertEquals("{\"type\":\"Verified\"," + HEAD + ONE + C7P6 + batch + "}",
                codec.write(new JournalRecord.Verified(RUN, T0, id(1), sha(7), sha(6), null, batchId(1))));
        assertEquals("{\"type\":\"Fault\"," + HEAD + "\"kind\":\"VERIFY_STALLED\",\"id\":null,\"detail\":\"quiet\"" + batch + "}",
                codec.write(new JournalRecord.Fault(RUN, T0, FaultKind.VERIFY_STALLED, null, "quiet", batchId(1))));
        assertEquals("{\"type\":\"Batch\"," + HEAD + batch.substring(1) + ",\"base\":\"" + Z39 + "1\",\"members\":["
                        + "{\"id\":\"20261126T120001Z-00000001\",\"candidate\":\"" + Z39 + "7\",\"parent\":\"" + Z39 + "1\"},"
                        + "{\"id\":\"20261126T120002Z-00000002\",\"candidate\":\"" + Z39 + "8\",\"parent\":\"" + Z39
                        + "7\",\"exempt\":\"docs only\"}]}",
                codec.write(new JournalRecord.Batch(RUN, T0, batchId(1), sha(1), List.of(
                        new Member(id(1), sha(7), sha(1), null), new Member(id(2), sha(8), sha(7), "docs only")))));
        // alone, last, on a batch of one that must go alone
        assertEquals(B1 + M1 + "],\"alone\":\"changes the gate\"}", codec.write(new JournalRecord.Batch(RUN, T0, batchId(1),
                sha(1), List.of(new Member(id(1), sha(7), sha(1), null)), "changes the gate")));
        assertEquals("{\"type\":\"Probe\"," + HEAD + "\"candidate\":\"" + Z39 + "8\",\"scope\":\"TESTS\",\"tests\":[\"a.ATest\"]}",
                codec.write(new JournalRecord.Probe(RUN, T0, sha(8), Scope.TESTS, List.of("a.ATest"))));
        assertEquals("{\"type\":\"Probed\"," + HEAD + "\"passed\":false,\"failing\":[\"a.ATest\"],\"skipped\":[\"app\"],"
                        + "\"errors\":[\"[INFO] BUILD FAILURE\"]}",
                codec.write(new JournalRecord.Probed(RUN, T0, false, List.of("a.ATest"), List.of("app"),
                        List.of("[INFO] BUILD FAILURE"))));
        assertEquals("{\"type\":\"Probed\"," + HEAD + "\"passed\":true,\"failing\":[],\"skipped\":[],\"errors\":[]}",
                codec.write(new JournalRecord.Probed(RUN, T0, true, List.of(), List.of(), List.of())));
        assertEquals("{\"type\":\"Held\"," + HEAD + "\"id\":\"20261126T120003Z-00000003\",\"named\":[\"docs/a.md\"],"
                        + "\"ahead\":[\"20261126T120001Z-00000001\"]}",
                codec.write(new JournalRecord.Held(RUN, T0, id(3), List.of("docs/a.md"), List.of(id(1)))));
        assertEquals("{\"type\":\"Flake\"," + HEAD + "\"candidate\":\"" + Z39 + "8\",\"tests\":[\"a.ATest\"]}",
                codec.write(new JournalRecord.Flake(RUN, T0, sha(8), List.of("a.ATest"))));
    }

    @ParameterizedTest
    @MethodSource("records")
    void aRecordReadsBackAsItWasWritten(JournalRecord record) {
        String line = codec.write(record);
        assertFalse(line.contains("\n") || line.contains("\r"), line);
        assertEquals(record, codec.read(line));
    }

    /** The form on disk, pinned: a change to it is a change to every journal already written. */
    @Test
    void theLineForm() {
        assertEquals("{\"type\":\"Attempt\",\"run\":\"00000000000000a1\",\"at\":\"2026-11-26T12:00:00Z\","
                        + "\"id\":\"20261126T120001Z-00000001\",\"candidate\":\"" + sha(7).value() + "\",\"parent\":\""
                        + sha(6).value() + "\"}",
                codec.write(new JournalRecord.Attempt(RUN, T0, id(1), sha(7), sha(6))));
        assertEquals("{\"type\":\"Fault\",\"run\":\"00000000000000a1\",\"at\":\"2026-11-26T12:00:00Z\",\"kind\":\"AUDIT\","
                        + "\"id\":null,\"detail\":\"I5\"}",
                codec.write(new JournalRecord.Fault(RUN, T0, FaultKind.AUDIT, null, "I5")));
        String verified = "{\"type\":\"Verified\",\"run\":\"00000000000000a1\",\"at\":\"2026-11-26T12:00:00Z\","
                + "\"id\":\"20261126T120001Z-00000001\",\"candidate\":\"" + sha(7).value() + "\",\"parent\":\""
                + sha(6).value() + "\"";
        // verified by the suite: the line as it was before an exemption could be said, so every journal reads on
        assertEquals(verified + "}", codec.write(new JournalRecord.Verified(RUN, T0, id(1), sha(7), sha(6))));
        assertEquals(verified + ",\"exempt\":\"no verify\"}",
                codec.write(new JournalRecord.Verified(RUN, T0, id(1), sha(7), sha(6), "no verify")));
    }

    private static final String HEAD = "\"run\":\"00000000000000a1\",\"at\":\"2026-11-26T12:00:00Z\",";
    private static final String ONE = "\"id\":\"20261126T120001Z-00000001\",";
    private static final String Z39 = "000000000000000000000000000000000000000";
    private static final String C7P6 = "\"candidate\":\"" + Z39 + "7\",\"parent\":\"" + Z39 + "6\"";
    private static final String SHA9 = "\"sha\":\"" + Z39 + "9\"";
    /** Batch 1's header on commit 1, open at its members' list, and entry 1 stacked on it as commit 7. */
    private static final String B1 = "{\"type\":\"Batch\"," + HEAD + "\"batch\":\"20261126T130001Z-00000001\",\"base\":\""
            + Z39 + "1\",\"members\":[";
    private static final String M1 = "{\"id\":\"20261126T120001Z-00000001\",\"candidate\":\"" + Z39 + "7\",\"parent\":\""
            + Z39 + "1\"}";

    /**
     * Every kind of line a journal held before batches, as written: each reads and writes back byte for byte, so a new
     * jar reads every old journal, and an old record with no batch is the line it always was.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "{\"type\":\"Attempt\"," + HEAD + ONE + C7P6 + "}",
            "{\"type\":\"Verified\"," + HEAD + ONE + C7P6 + "}",
            "{\"type\":\"Verified\"," + HEAD + ONE + C7P6 + ",\"exempt\":\"no verify: 2 paths\"}",
            "{\"type\":\"Failed\"," + HEAD + ONE + "\"reason\":\"TIMED_OUT\",\"detail\":\"45 min, twice\"}",
            "{\"type\":\"Bounced\"," + HEAD + ONE + "\"reason\":\"CONFLICT\",\"named\":[\"app/pom.xml\"]}",
            "{\"type\":\"Bounced\"," + HEAD + ONE + "\"reason\":\"NOTHING_TO_LAND\",\"named\":[]}",
            "{\"type\":\"Withdrawn\"," + HEAD + "\"id\":\"20261126T120001Z-00000001\"}",
            "{\"type\":\"Fault\"," + HEAD + "\"kind\":\"VERIFY_STALLED\"," + ONE + "\"detail\":\"quiet 10m\"}",
            "{\"type\":\"Fault\"," + HEAD + "\"kind\":\"AUDIT\",\"id\":null,\"detail\":\"I5\"}",
            "{\"type\":\"Fault\"," + HEAD + "\"kind\":\"FETCH_FAILED\",\"id\":null,\"detail\":\"no route\"}",
            "{\"type\":\"Halted\"," + HEAD + "\"reason\":\"push refused three times\"}",
            "{\"type\":\"Resumed\"," + HEAD + "\"reason\":\"the deploy key put back\"}",
            "{\"type\":\"SeenMain\"," + HEAD + SHA9 + "}",
            "{\"type\":\"Adopted\"," + HEAD + SHA9 + ",\"reason\":\"pushed by hand\"}",
            "{\"type\":\"Cutover\"," + HEAD + SHA9 + "}"})
    void anOldLineReadsAndWritesBackByteForByte(String line) {
        assertEquals(line, codec.write(codec.read(line)));
    }

    /**
     * A line is a record only if writing the record read gives the line back, character for character (amendment 1,
     * R4): each of these reads as an Attempt in some reader, and none is what this codec writes.
     */
    static Stream<String> notItsOwnForm() {
        String line = new JournalCodec().write(new JournalRecord.Attempt(RUN, T0, id(1), sha(7), sha(6)));
        String at = "\"at\":\"2026-11-26T12:00:00Z\"", run = "\"run\":\"00000000000000a1\"";
        return Stream.of(
                line.replace("T12:00:00Z", "t12:00:00Z"),
                line.replace("T12:00:00Z", "T12:00:00z"),
                line.replace("2026-11-26T12:00:00Z", "2026-11-25T24:00:00Z"),
                line.replace("T12:00:00Z", "T23:59:60Z"),
                line.replace("T12:00:00Z", "T12:00:00.5Z"),
                line.replace("T12:00:00Z", "T12:00:00.000Z"),
                line.replace("T12:00:00Z", "T13:00:00+01:00"),
                "[\"Attempt\"," + line.replace("\"type\":\"Attempt\",", "") + "]",
                line.replace("\"run\":", "\"run\": "),
                line.replaceFirst("\\{", "{ "),
                line + " ",
                line.replace(run + "," + at, at + "," + run),
                line.replace(run + ",", run + "," + run + ","),
                line.replace("\"type\":\"Attempt\",", "").replace("}", ",\"type\":\"Attempt\"}"),
                line.replace("00000000000000a1", "\\u0030000000000000a1"));
    }

    private static final String SHA = "0000000000000000000000000000000000000009";
    private static final String FAULT = "{\"type\":\"Fault\",\"run\":\"00000000000000a1\",";
    private static final String BOUNCED = "{\"type\":\"Bounced\",\"run\":\"00000000000000a1\",\"at\":\"2026-11-26T12:00:00Z\","
            + "\"id\":\"20261126T120001Z-00000001\",";

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "   ",
            "not json",
            // an unknown kind of record
            "{\"type\":\"Landed\",\"run\":\"00000000000000a1\",\"at\":\"2026-11-26T12:00:00Z\",\"sha\":\"" + SHA + "\"}",
            // no kind
            "{\"run\":\"00000000000000a1\",\"at\":\"2026-11-26T12:00:00Z\",\"sha\":\"" + SHA + "\"}",
            // a field missing, a field null, a field unknown
            "{\"type\":\"SeenMain\",\"run\":\"00000000000000a1\",\"at\":\"2026-11-26T12:00:00Z\"}",
            "{\"type\":\"SeenMain\",\"run\":\"00000000000000a1\",\"at\":null,\"sha\":\"" + SHA + "\"}",
            "{\"type\":\"SeenMain\",\"run\":\"00000000000000a1\",\"at\":\"2026-11-26T12:00:00Z\",\"sha\":\"" + SHA
                    + "\",\"by\":\"me\"}",
            // a fault's entry may be null but not absent
            "{\"type\":\"Fault\",\"run\":\"00000000000000a1\",\"at\":\"2026-11-26T12:00:00Z\",\"kind\":\"AUDIT\",\"detail\":\"x\"}",
            // a value out of its form
            "{\"type\":\"SeenMain\",\"run\":\"00000000000000a1\",\"at\":\"2026-11-26T12:00:00Z\",\"sha\":\"abc\"}",
            "{\"type\":\"Withdrawn\",\"run\":\"00000000000000a1\",\"at\":\"2026-11-26T12:00:00Z\",\"id\":\"1\"}",
            "{\"type\":\"Fault\",\"run\":\"00000000000000a1\",\"at\":\"2026-11-26T12:00:00Z\",\"kind\":\"NO_SUCH\","
                    + "\"id\":null,\"detail\":\"x\"}",
            // nothing coerced: a number for a time, an enum or text; a boolean for an enum; numbers in a list of text
            FAULT + "\"at\":1764158400,\"kind\":\"AUDIT\",\"id\":null,\"detail\":\"x\"}",
            FAULT + "\"at\":\"2026-11-26T12:00:00Z\",\"kind\":0,\"id\":null,\"detail\":\"x\"}",
            FAULT + "\"at\":\"2026-11-26T12:00:00Z\",\"kind\":\"0\",\"id\":null,\"detail\":\"x\"}",
            FAULT + "\"at\":\"2026-11-26T12:00:00Z\",\"kind\":\"AUDIT\",\"id\":null,\"detail\":5}",
            FAULT + "\"at\":\"2026-11-26T12:00:00Z\",\"kind\":\"AUDIT\",\"id\":null,\"detail\":true}",
            BOUNCED + "\"reason\":true,\"named\":[]}",
            BOUNCED + "\"reason\":\"CONFLICT\",\"named\":[1,2]}",
            BOUNCED + "\"reason\":\"CONFLICT\",\"named\":\"a.txt\"}",
            // a time only in UTC, ending in Z: no offset, no local time, no date alone
            FAULT + "\"at\":\"2026-11-26T13:00:00+01:00\",\"kind\":\"AUDIT\",\"id\":null,\"detail\":\"x\"}",
            FAULT + "\"at\":\"2026-11-26T12:00:00\",\"kind\":\"AUDIT\",\"id\":null,\"detail\":\"x\"}",
            FAULT + "\"at\":\"2026-11-26\",\"kind\":\"AUDIT\",\"id\":null,\"detail\":\"x\"}",
            FAULT + "\"at\":\"\",\"kind\":\"AUDIT\",\"id\":null,\"detail\":\"x\"}",
            // a batch absent, never null; after exempt, never before it; in the form of an id
            "{\"type\":\"Attempt\"," + HEAD + ONE + C7P6 + ",\"batch\":null}",
            "{\"type\":\"Verified\"," + HEAD + ONE + C7P6 + ",\"batch\":\"20261126T130001Z-00000001\",\"exempt\":\"x\"}",
            "{\"type\":\"Attempt\"," + HEAD + ONE + C7P6 + ",\"batch\":\"B1\"}",
            // an audit's fault is about no batch; a fault about no entry in no batch is only a fetch's, repo's or audit's
            "{\"type\":\"Fault\"," + HEAD + "\"kind\":\"AUDIT\",\"id\":null,\"detail\":\"x\",\"batch\":\"20261126T130001Z-00000001\"}",
            "{\"type\":\"Fault\"," + HEAD + "\"kind\":\"VERIFY_STALLED\",\"id\":null,\"detail\":\"x\"}",
            // a batch of no members; a probe's tests named for its scope only; a pass naming a failure; none held for no one
            "{\"type\":\"Batch\"," + HEAD + "\"batch\":\"20261126T130001Z-00000001\",\"base\":\"" + Z39 + "1\",\"members\":[]}",
            "{\"type\":\"Batch\"," + HEAD + "\"batch\":\"20261126T130001Z-00000001\",\"base\":\"" + Z39 + "1\",\"members\":["
                    + "{\"id\":\"20261126T120001Z-00000001\",\"candidate\":\"" + Z39 + "7\"}]}",
            // a stack broken: the first member off the base, a member off the one before it, an entry stacked twice
            B1 + "{\"id\":\"20261126T120001Z-00000001\",\"candidate\":\"" + Z39 + "7\",\"parent\":\"" + Z39 + "2\"}]}",
            B1 + M1 + ",{\"id\":\"20261126T120002Z-00000002\",\"candidate\":\"" + Z39 + "8\",\"parent\":\"" + Z39 + "1\"}]}",
            B1 + M1 + ",{\"id\":\"20261126T120001Z-00000001\",\"candidate\":\"" + Z39 + "8\",\"parent\":\"" + Z39 + "7\"}]}",
            // alone only on a batch of one, absent rather than null
            B1 + M1 + ",{\"id\":\"20261126T120002Z-00000002\",\"candidate\":\"" + Z39 + "8\",\"parent\":\"" + Z39
                    + "7\"}],\"alone\":\"changes the gate\"}",
            B1 + M1 + "],\"alone\":null}",
            "{\"type\":\"Probe\"," + HEAD + "\"candidate\":\"" + Z39 + "8\",\"scope\":\"TESTS\",\"tests\":[]}",
            "{\"type\":\"Probe\"," + HEAD + "\"candidate\":\"" + Z39 + "8\",\"scope\":\"WHOLE\",\"tests\":[\"a.ATest\"]}",
            "{\"type\":\"Probed\"," + HEAD + "\"passed\":true,\"failing\":[\"a.ATest\"],\"skipped\":[],\"errors\":[]}",
            "{\"type\":\"Probed\"," + HEAD + "\"passed\":true,\"failing\":[],\"skipped\":[],\"errors\":[\"[ERROR] x\"]}",
            "{\"type\":\"Probed\"," + HEAD + "\"passed\":1,\"failing\":[],\"skipped\":[],\"errors\":[]}",
            "{\"type\":\"Probed\"," + HEAD + "\"failing\":[],\"skipped\":[],\"errors\":[]}",
            "{\"type\":\"Probed\"," + HEAD + "\"passed\":false,\"failing\":[],\"skipped\":[]}",
            "{\"type\":\"Held\"," + HEAD + ONE + "\"named\":[\"a\"],\"ahead\":[]}",
            "{\"type\":\"Flake\"," + HEAD + "\"candidate\":\"" + Z39 + "8\",\"tests\":[]}",
            // two records on a line, or one cut short (a crash mid-write)
            "{\"type\":\"Cutover\",\"run\":\"00000000000000a1\",\"at\":\"2026-11-26T12:00:00Z\",\"sha\":\"" + SHA + "\"}"
                    + "{\"type\":\"Cutover\",\"run\":\"00000000000000a1\",\"at\":\"2026-11-26T12:00:00Z\",\"sha\":\"" + SHA + "\"}",
            "{\"type\":\"Cutover\",\"run\":\"00000000000000a1\",\"at\":\"2026-11-26T12:00:00Z\",\"sha\":\"" + SHA})
    @MethodSource("notItsOwnForm")
    void aLineNotARecordIsRefused(String line) {
        assertThrows(JournalFormatException.class, () -> codec.read(line));
    }
}
