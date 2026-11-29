package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.telemetry.Activity;
import io.github.jayessdeesea.minecraft.command.telemetry.Decision;
import io.github.jayessdeesea.minecraft.command.telemetry.Echelon;
import io.github.jayessdeesea.minecraft.command.telemetry.OrderEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.Stamp;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventRowsTest {

    private static long at(String instant) {
        return Instant.parse(instant).toEpochMilli();
    }

    /** A minute's segment of the mine, by a soldier with the miner's hands. */
    static final Activity MINING = new Activity(new Stamp(at("2026-11-27T12:00:05.250Z"), 123_456, 6_000, Echelon.SOLDIER, "Alice", "Alpha", ""),
            Activity.Kind.TASK, "cut the mine", at("2026-11-27T11:58:00Z"), at("2026-11-27T11:59:05.250Z"), Activity.EndedBy.SEGMENT, "",
            false, "Mining", "Dig", "miner", new Position(-26.5, 24, -22.5),
            Map.of("report", "Mining[step=1, steps=9]", "order", "dig \"the\" mine", "changes", 3, "seen", List.of(1, 2)));

    @Test
    void anActivityIsARowOfTheActivityTableColumnForColumn() {
        EventRows.Row row = EventRows.row(MINING, "field801");
        assertEquals("activity", row.table());
        assertEquals("{\"ts\":\"2026-11-27T12:00:05.250Z\",\"run\":\"field801\",\"world_tick\":123456,\"day_tick\":6000,"
                        + "\"echelon\":\"soldier\",\"unit\":\"Alice\",\"squad\":\"Alpha\",\"order_id\":\"\",\"kind\":\"task\","
                        + "\"activity\":\"cut the mine\",\"started\":\"2026-11-27T11:58:00Z\",\"from_ts\":\"2026-11-27T11:59:05.250Z\","
                        + "\"held_ms\":60000,\"ended_by\":\"segment\",\"next\":\"\",\"returned\":0,\"report\":\"Mining\",\"order_kind\":\"Dig\","
                        + "\"hands\":\"miner\",\"x\":-26.5,\"y\":24.0,\"z\":-22.5,"
                        + "\"detail\":\"{\\\"changes\\\":3,\\\"order\\\":\\\"dig \\\\\\\"the\\\\\\\" mine\\\",\\\"report\\\":\\\"Mining[step=1, steps=9]\\\",\\\"seen\\\":[1,2]}\"}",
                row.values().toString());
    }

    @Test
    void aChangeSaysWhatItWasForAndWhetherItWasAReturn() {
        Activity back = new Activity(MINING.stamp(), Activity.Kind.TASK, "no task", MINING.from(), MINING.from(), Activity.EndedBy.CHANGE,
                "cut the mine", true, "Moving", "Idle", "", MINING.at(), Map.of());
        EventRows.Row row = EventRows.row(back, "field801");
        assertEquals("change", row.values().get("ended_by").asText());
        assertEquals("cut the mine", row.values().get("next").asText());
        assertEquals(1, row.values().get("returned").asInt());
        assertEquals("", row.values().get("hands").asText());
        assertEquals("{}", row.values().get("detail").asText());
    }

    /** The wall clock stepped back during the span: its end before its start, recorded as it was - not clamped. */
    @Test
    void aSpanEndingBeforeItBeganIsRecordedAsItWas() {
        Activity back = new Activity(MINING.stamp(), Activity.Kind.TASK, "cut the mine", MINING.started(), MINING.stamp().ts() + 2_000,
                Activity.EndedBy.SEGMENT, "", false, "Mining", "Dig", "", MINING.at(), Map.of());
        assertEquals(-2_000, EventRows.row(back, "field801").values().get("held_ms").asLong());
    }

    /** An event whose detail won't go into JSON, its detail keyed {@code key}. */
    private static Activity unwritable(String key) {
        return new Activity(MINING.stamp(), MINING.kind(), MINING.activity(), MINING.started(), MINING.from(), MINING.endedBy(), MINING.next(),
                MINING.returned(), MINING.report(), MINING.orderKind(), MINING.hands(), MINING.at(), Map.of(key, new Object()));
    }

    private static RuntimeException writing(Activity event) {
        try {
            EventRows.row(event, "field801");
        } catch (RuntimeException e) {
            return e;
        }
        throw new AssertionError("written: " + event);
    }

    /** E1: an event that can't be written is named by its kind - its type and where the writing threw - never its content. */
    @Test
    void anUnwritableEventIsNamedByItsKindNotItsContent() {
        Activity a = unwritable("alpha-key"), b = unwritable("bravo-key");
        String kindA = EventRows.unwritable(a, writing(a)), kindB = EventRows.unwritable(b, writing(b));
        assertEquals(kindA, kindB);
        assertTrue(kindA.startsWith("Activity: IllegalArgumentException at EventRows.activity:"), kindA);
        assertFalse(kindA.contains("alpha-key") || kindA.contains("bravo-key"), kindA);
    }

    /** E2: thrown otherwise, another kind. */
    @Test
    void anotherExceptionIsAnotherKind() {
        Activity a = unwritable("alpha-key");
        String kind = EventRows.unwritable(a, new NullPointerException("made here"));
        assertNotEquals(EventRows.unwritable(a, writing(a)), kind);
        assertTrue(kind.startsWith("Activity: NullPointerException at EventRowsTest."), kind);
    }

    /** Bob's tasking on the wall, stalled under Alpha's task: what it reports, and how long what's left hasn't fallen. */
    static final OrderEvent STALLED = new OrderEvent(new Stamp(at("2026-11-27T12:00:05.250Z"), 123_456, 6_000, Echelon.SOLDIER, "Bob", "Alpha", "S-12"),
            OrderEvent.Event.STALLED, OrderEvent.Level.TASKING, "Alpha", "wall the camp", "", "", "", 125_000,
            Map.of("left", 50, "not_fallen_ms", 120_000, "report", "Fortifying[]"));

    @Test
    void anOrdersEventIsARowOfTheOrderEventTableColumnForColumn() {
        EventRows.Row row = EventRows.row(STALLED, "field801");
        assertEquals("order_event", row.table());
        assertEquals("{\"ts\":\"2026-11-27T12:00:05.250Z\",\"run\":\"field801\",\"world_tick\":123456,\"day_tick\":6000,"
                        + "\"echelon\":\"soldier\",\"unit\":\"Bob\",\"squad\":\"Alpha\",\"order_id\":\"S-12\",\"event\":\"stalled\","
                        + "\"level\":\"tasking\",\"from_unit\":\"Alpha\",\"kind\":\"wall the camp\",\"parent_id\":\"\",\"reason\":\"\",\"intent\":\"\","
                        + "\"age_ms\":125000,\"params\":\"{\\\"left\\\":50,\\\"not_fallen_ms\\\":120000,\\\"report\\\":\\\"Fortifying[]\\\"}\"}",
                row.values().toString());
    }

    @Test
    void anIssuedOrderNamesTheOrderAboveIt() {
        OrderEvent issued = new OrderEvent(new Stamp(STALLED.stamp().ts(), 1, 2, Echelon.SQUAD, "Alpha", "Alpha", "T-3"), OrderEvent.Event.ISSUED,
                OrderEvent.Level.TASK, "PL", "FARM", "OP-1", "", "Food for the force", 0, Map.of());
        EventRows.Row row = EventRows.row(issued, "field801");
        assertEquals("issued", row.values().get("event").asText());
        assertEquals("task", row.values().get("level").asText());
        assertEquals("OP-1", row.values().get("parent_id").asText());
        assertEquals("Food for the force", row.values().get("intent").asText());
        assertEquals("{}", row.values().get("params").asText());
    }

    /** The platoon leader's decision at dusk under the operator's order: two squads shown, Bravo given a new task. */
    static final Decision DUSK = new Decision(new Stamp(at("2026-11-27T12:00:05.250Z"), 123_456, 12_000, Echelon.PLATOON, "PL", "", "OP-2"),
            Decision.Decider.RULES, "dusk; Bravo has no objective", 3, Decision.Outcome.ISSUED, "",
            Map.of("squads", 2, "edge", true), Map.of("Bravo", "Build a patrol base"), List.of("T-7", "T-8"));

    @Test
    void aDecisionIsARowOfTheDecisionTableColumnForColumnItsIssuedAnArray() {
        EventRows.Row row = EventRows.row(DUSK, "field801");
        assertEquals("decision", row.table());
        assertEquals("{\"ts\":\"2026-11-27T12:00:05.250Z\",\"run\":\"field801\",\"world_tick\":123456,\"day_tick\":12000,"
                        + "\"echelon\":\"platoon\",\"unit\":\"PL\",\"squad\":\"\",\"order_id\":\"OP-2\",\"decider\":\"rules\","
                        + "\"trigger\":\"dusk; Bravo has no objective\",\"took_ms\":3,\"outcome\":\"issued\",\"rule\":\"\","
                        + "\"shown\":\"{\\\"edge\\\":true,\\\"squads\\\":2}\",\"chose\":\"{\\\"Bravo\\\":\\\"Build a patrol base\\\"}\","
                        + "\"issued\":[\"T-7\",\"T-8\"]}",
                row.values().toString());
    }

    /** Every map in a row is sorted, at every depth: a squad's own map in {@code shown} too, however it was built. */
    @Test
    void aNestedMapInShownComesOutSorted() {
        Map<String, Object> alpha = new java.util.LinkedHashMap<>();
        alpha.put("standing", "Build the keep");
        alpha.put("soldiers", 4);
        alpha.put("report", "Moving[]");
        alpha.put("progress", "");
        Decision d = new Decision(DUSK.stamp(), DUSK.decider(), DUSK.trigger(), 1, Decision.Outcome.HOLDS, "", Map.of("squads", Map.of("Alpha", alpha)),
                Map.of(), List.of());
        assertEquals("{\"squads\":{\"Alpha\":{\"progress\":\"\",\"report\":\"Moving[]\",\"soldiers\":4,\"standing\":\"Build the keep\"}}}",
                EventRows.row(d, "field801").values().get("shown").asText());
    }

    @Test
    void aDecisionThatIssuedNothingHasAnEmptyArray() {
        Decision holds = new Decision(DUSK.stamp(), Decision.Decider.MODEL, "dawn", 1_500, Decision.Outcome.HOLDS, "", Map.of(), Map.of(), List.of());
        EventRows.Row row = EventRows.row(holds, "field801");
        assertEquals("model", row.values().get("decider").asText());
        assertEquals("holds", row.values().get("outcome").asText());
        assertTrue(row.values().get("issued").isArray());
        assertEquals(0, row.values().get("issued").size());
        assertEquals("{}", row.values().get("shown").asText());
    }

    @Test
    void aSimulationsLineIsItsTableAndItsRow() {
        assertEquals("{\"table\":\"activity\",\"row\":" + EventRows.row(MINING, "sim").values() + "}", EventRows.line(MINING, "sim"));
    }
}
