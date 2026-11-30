package io.github.jayessdeesea.minecraft.launcher;

import io.github.jayessdeesea.minecraft.launcher.SessionRecord.Ended;
import io.github.jayessdeesea.minecraft.launcher.SessionRecord.Started;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The launcher's JSON both ways: its own state read back as written, and what the garrison and the store answer. */
class CodecTest {

    private final Codec codec = new Codec();
    private static final Instant AT = Instant.parse("2026-11-29T12:00:00Z");

    @Test
    void ledgerLinesReadBackAsWritten() {
        Started started = new Started("w-1", AT, Watch.SOURCE, Severity.PAGE, List.of(FindingsTest.DEATH));
        Ended ended = new Ended("w-1", AT, "done", "a skeleton at the wall; \"lights\" filed");
        for (SessionRecord record : List.of(started, ended)) {
            String line = codec.line(record);
            assertTrue(!line.contains("\n") && line.contains("\"type\":\"" + record.getClass().getSimpleName() + "\""), line);
            assertEquals(record, codec.session(line));
        }
    }

    @Test
    void aLedgerLineNotAsTheCodecWritesItIsRefused() {
        String line = codec.line(new Ended("w-1", AT, "done", "x"));
        assertThrows(IllegalArgumentException.class, () -> codec.session(line.replace(",", ", ")));
        assertThrows(IllegalArgumentException.class, () -> codec.session(line.substring(0, line.length() - 3)));
        assertThrows(IllegalArgumentException.class, () -> codec.session("{\"type\":\"Paused\",\"token\":\"w-1\"}"));
    }

    @Test
    void findingsAndThePassReadBackAsWritten() {
        List<Finding> findings = List.of(new Finding(FindingsTest.DEATH, Severity.PAGE, AT, "field2", "2222bbbb", AT, 3, 2, "w-1", 0, AT,
                        List.of("page/death {\"f_unit\":\"Alpha\"}")),
                new Finding(Watch.STORE_DOWN, Severity.PAGE, AT, "field2", "2222bbbb", AT, 1, 0, null, 0));
        assertEquals(findings, codec.findings(codec.findings(findings)));
        PassRecord pass = new PassRecord(AT, Map.of("page/death", AT, "live", AT.plusSeconds(1)), "field2", null, "quiet");
        assertEquals(pass, codec.pass(codec.pass(pass)));
        assertThrows(IllegalArgumentException.class, () -> codec.findings("{\"not\":\"a list\"}"));
    }

    /** ClickHouse quotes a UInt64 in JSONEachRow; a number is read as well. */
    @Test
    void aRowIsReadInItsSixColumns() {
        String line = "{\"f_unit\":\"Alpha\",\"f_cause\":\"death.attack.arrow\",\"n\":\"2\",\"first_ts\":\"2026-11-29 10:00:00.000\","
                + "\"last_ts\":\"2026-11-29 10:05:00.250\",\"evidence\":{\"soldiers\":[\"Alice\",\"Bob\"]}}";
        assertEquals(List.of(new Row("Alpha", "death.attack.arrow", 2, Instant.parse("2026-11-29T10:00:00Z"),
                Instant.parse("2026-11-29T10:05:00.250Z"), Map.of("soldiers", List.of("Alice", "Bob")), line)), codec.rows(line + "\n\n"));
        assertEquals(2, codec.rows(line.replace("\"n\":\"2\"", "\"n\":2")).getFirst().n());
        assertEquals(List.of(), codec.rows(""));
    }

    @Test
    void aRowNotInTheSixColumnsIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> codec.rows("{\"f_unit\":\"Alpha\"}"));
        assertThrows(IllegalArgumentException.class, () -> codec.rows("Code: 47. not json"));
        assertThrows(IllegalArgumentException.class, () -> codec.rows("{\"f_unit\":\"A\",\"f_cause\":\"c\",\"n\":\"many\",\"first_ts\":"
                + "\"2026-11-29 10:00:00.000\",\"last_ts\":\"2026-11-29 10:00:00.000\",\"evidence\":{}}"));
    }

    @Test
    void theControlsCountIsReadWhenItGivesOne() {
        assertEquals(Optional.of(12L), codec.statusRows("{\"status_rows\":\"12\",\"last_ts\":\"2026-11-29 10:00:00.000\"}\n"));
        assertEquals(Optional.of(0L), codec.statusRows("{\"status_rows\":0}"));
        assertEquals(Optional.empty(), codec.statusRows("{\"status_rows\":null}"));
        assertEquals(Optional.empty(), codec.statusRows("{\"rows\":3}"));
        assertEquals(Optional.empty(), codec.statusRows("not json"));
        assertEquals(Optional.empty(), codec.statusRows(""));
    }

    @Test
    void theSoldiersAreCountedOverTheSquads() {
        assertEquals(3, codec.soldiers("{\"at\":1,\"squads\":[{\"name\":\"Alpha\",\"soldiers\":[{\"name\":\"Alice\"},{\"name\":\"Bob\"}]},"
                + "{\"name\":\"Bravo\",\"soldiers\":[{\"name\":\"Carol\"}]}]}"));
        assertEquals(0, codec.soldiers("{\"at\":1,\"squads\":[{\"name\":\"Alpha\",\"soldiers\":[]}]}"));
        assertThrows(IllegalArgumentException.class, () -> codec.soldiers("<html>not the garrison</html>"));
        assertThrows(IllegalArgumentException.class, () -> codec.soldiers("{\"at\":1}"));
    }

    @Test
    void theStoresTimeIsUtcToTheMillisecond() {
        assertEquals("2026-11-29 12:00:00.000", Codec.storeTime(AT));
        assertEquals("2026-11-29 12:00:00.250", Codec.storeTime(AT.plusMillis(250)));
    }
}
