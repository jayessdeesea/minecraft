package io.github.jayessdeesea.minecraft.app;

import io.github.jayessdeesea.minecraft.bot.Hands;
import io.github.jayessdeesea.minecraft.command.Condition;
import io.github.jayessdeesea.minecraft.command.Kit;
import io.github.jayessdeesea.minecraft.command.Order;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.Report;
import io.github.jayessdeesea.minecraft.command.SoldierStatus;
import io.github.jayessdeesea.minecraft.command.TimeOfDay;
import io.github.jayessdeesea.minecraft.command.telemetry.Act;
import io.github.jayessdeesea.minecraft.command.telemetry.Activity;
import io.github.jayessdeesea.minecraft.command.telemetry.Decision;
import io.github.jayessdeesea.minecraft.command.telemetry.Echelon;
import io.github.jayessdeesea.minecraft.command.telemetry.Incident;
import io.github.jayessdeesea.minecraft.command.telemetry.OrderEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.Prediction;
import io.github.jayessdeesea.minecraft.command.telemetry.RecordedEvents;
import io.github.jayessdeesea.minecraft.command.telemetry.Stamp;
import io.github.jayessdeesea.minecraft.command.telemetry.Status;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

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

    /** A span stood still is the table's kind {@code still}, whose in its activity, the unit it stood for in its detail. */
    @Test
    void aSpanStoodStillIsKindStill() {
        Activity still = new Activity(MINING.stamp(), Activity.Kind.STILL, "under orders", MINING.started(), MINING.from(), Activity.EndedBy.CHANGE,
                "ended", false, "Moving", "MoveTo", "", MINING.at(), Map.of("unit", "Alpha/2"));
        EventRows.Row row = EventRows.row(still, "field801");
        assertEquals("activity", row.table());
        assertEquals("still", row.values().get("kind").asText());
        assertEquals("under orders", row.values().get("activity").asText());
        assertEquals("ended", row.values().get("next").asText());
        assertEquals("{\"unit\":\"Alpha/2\"}", row.values().get("detail").asText());
    }

    /** A spell with the hands is a row of kind hands, one the spell: its walk, its pack and where it went its detail, as JSON the queries read. */
    @Test
    void aHandsSpellIsARowOfKindHands() {
        RecordedEvents events = new RecordedEvents();
        ForceJournal journal = new ForceJournal(events, () -> Optional.of(new TimeOfDay(6_000, true)));
        SoldierState alice = new SoldierState("Alice", "Alpha");
        SoldierStatus moving = new SoldierStatus("Alice", new Position(1.5, 64, -2.5), new Order.Idle(), new Report.Moving(), Optional.empty());
        alice.observe(journal, at("2026-11-27T11:59:05.250Z"), moving, Optional.of(Hands.Routine.DEPOSITOR), List.of()); // the spell begins under this state
        alice.hands(journal, at("2026-11-27T12:00:05.250Z"), new ErrandLedger.Errand("Alice", "DEPOSITOR", "FARMER", at("2026-11-27T11:59:05.250Z"),
                new Position(0, 64, 0), new Position(30, 64, 40), new Position(1.5, 64, -2.5), 102.5, 64, Map.of("cobblestone", -64), Map.of(), true, false,
                Optional.empty()), moving);
        EventRows.Row row = EventRows.row(events.of(Activity.class).getFirst(), "field801");
        assertEquals("activity", row.table());
        assertEquals("hands", row.values().get("kind").asText());
        assertEquals("depositor", row.values().get("activity").asText());
        assertEquals("2026-11-27T11:59:05.250Z", row.values().get("started").asText());
        assertEquals(60_000, row.values().get("held_ms").asLong(), "the spell's length");
        assertEquals("change", row.values().get("ended_by").asText());
        assertEquals("farmer", row.values().get("next").asText());
        assertEquals("farmer", row.values().get("hands").asText());
        assertEquals("{\"changes\":{\"cobblestone\":-64},\"farthest\":[30.0,64.0,40.0],\"from\":[0.0,64.0,0.0],\"moved\":64,\"out\":50.0,"
                + "\"transfer\":true,\"unpaid\":false,\"used\":{},\"walked\":102.5}", row.values().get("detail").asText());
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

    /** E3: a simulation's sink keeps an event it can't write as a line, counts it and says so, and never throws into its caller. */
    @Test
    void aSimulationsSinkCountsAnUnwritableEventAndNeverThrows() {
        LoggedEvents sink = new LoggedEvents("sim");
        try (LogLines lines = new LogLines(LoggedEvents.class)) {
            sink.accept(unwritable("alpha-key"));
            sink.accept(MINING);
            assertEquals(1, sink.unwritable());
            assertEquals(2, sink.recorded().all().size(), "kept, written or not");
            assertEquals(1, lines.containing("[Event] unwritable").size(), lines.containing("[Event]").toString());
        }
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

    /** Alice shot dead by a skeleton, under her tasking on the mine. */
    static final Incident SHOT = new Incident(new Stamp(at("2026-11-28T12:00:05.250Z"), 123_456, 6_000, Echelon.SOLDIER, "Alice", "Alpha", "S-7"),
            new Incident.Note(Incident.Kind.DEATH, "death.attack.arrow", "entity.minecraft.skeleton", Optional.of(new Position(-26.5, 24, -22.5)),
                    OptionalDouble.empty(), List.of("skeleton", "zombie"), 0, Map.of("message", "death.attack.arrow[Alice, entity.minecraft.skeleton]",
                    "fall", Map.of("height", 4.0))));

    @Test
    void anIncidentIsARowOfTheIncidentTableColumnForColumn() {
        EventRows.Row row = EventRows.row(SHOT, "field801");
        assertEquals("incident", row.table());
        assertEquals("{\"ts\":\"2026-11-28T12:00:05.250Z\",\"run\":\"field801\",\"world_tick\":123456,\"day_tick\":6000,"
                        + "\"echelon\":\"soldier\",\"unit\":\"Alice\",\"squad\":\"Alpha\",\"order_id\":\"S-7\",\"kind\":\"death\","
                        + "\"what\":\"death.attack.arrow\",\"cause\":\"entity.minecraft.skeleton\",\"x\":-26.5,\"y\":24.0,\"z\":-22.5,\"health\":null,"
                        + "\"hostiles\":[\"skeleton\",\"zombie\"],\"held_ms\":0,"
                        + "\"detail\":\"{\\\"fall\\\":{\\\"height\\\":4.0},\\\"message\\\":\\\"death.attack.arrow[Alice, entity.minecraft.skeleton]\\\"}\"}",
                row.values().toString());
    }

    /** An incident nowhere - a fault, a site's alert - has no place: null, not 0. */
    @Test
    void anIncidentWithNoPlaceHasNullCoordinates() {
        Incident fault = new Incident(new Stamp(SHOT.stamp().ts(), 1, 2, Echelon.PLATOON, "", "", ""), new Incident.Note(Incident.Kind.FAULT,
                "Alice's tick", "IllegalStateException at X.y:3", Optional.empty(), OptionalDouble.of(12.5), List.of(), 60_000, Map.of("phase", "alarm")));
        EventRows.Row row = EventRows.row(fault, "field801");
        assertTrue(row.values().get("x").isNull() && row.values().get("y").isNull() && row.values().get("z").isNull(), row.values().toString());
        assertEquals(12.5, row.values().get("health").asDouble());
        assertEquals(60_000, row.values().get("held_ms").asLong());
        assertEquals(0, row.values().get("hostiles").size());
    }

    private static final Position WHERE = new Position(-26.5, 24, -22.5);

    /** A soldier's SITREP with its condition and kit: its counts and what it carries maps. */
    @Test
    void aStatusIsARowOfTheStatusTableColumnForColumn() {
        Kit kit = new Kit(Optional.of("stone_sword"), 5, 4, 0, 0, 0, 0, false, true, 0, false, 1);
        Status status = new Status(new Stamp(at("2026-11-28T12:00:05.250Z"), 123_456, 6_000, Echelon.SOLDIER, "Alice", "Alpha", "S-7"),
                "Mining[step=1, steps=9]", "Mining", "MoveTo (1, 64, -2)", "MoveTo", WHERE, true, Optional.of(new Condition(17.5, 18, 2, Optional.of(kit))),
                "cut the mine", "miner", Map.of("cobblestone", 12, "logs", 3));
        EventRows.Row row = EventRows.row(status, "field801");
        assertEquals("status", row.table());
        String kitRow = kit.counts().entrySet().stream().sorted(Map.Entry.comparingByKey()).map(e -> "\"" + e.getKey() + "\":" + e.getValue())
                .collect(java.util.stream.Collectors.joining(","));
        assertEquals("{\"ts\":\"2026-11-28T12:00:05.250Z\",\"run\":\"field801\",\"world_tick\":123456,\"day_tick\":6000,"
                        + "\"echelon\":\"soldier\",\"unit\":\"Alice\",\"squad\":\"Alpha\",\"order_id\":\"S-7\",\"report_kind\":\"Mining\","
                        + "\"report\":\"Mining[step=1, steps=9]\",\"order_kind\":\"MoveTo\",\"order_said\":\"MoveTo (1, 64, -2)\","
                        + "\"x\":-26.5,\"y\":24.0,\"z\":-22.5,\"blocks_known\":1,\"health\":17.5,\"food\":18,\"deaths\":2,\"weapon\":\"stone_sword\","
                        + "\"kit\":{" + kitRow + "},\"carried\":{\"cobblestone\":12,\"logs\":3},\"activity\":\"cut the mine\",\"hands\":\"miner\"}",
                row.values().toString());
    }

    /** A condition not reported: health, food and deaths null, no weapon, no kit; a condition but no kit: its numbers. */
    @Test
    void aStatusWithNoConditionOrNoKitHasNullsAndEmpties() {
        Status none = new Status(SHOT.stamp(), "Moving[]", "Moving", "Idle", "Idle", WHERE, false, Optional.empty(), "", "", Map.of());
        EventRows.Row row = EventRows.row(none, "field801");
        assertTrue(row.values().get("health").isNull() && row.values().get("food").isNull() && row.values().get("deaths").isNull(), row.values().toString());
        assertEquals("", row.values().get("weapon").asText());
        assertEquals("{}", row.values().get("kit").toString());
        assertEquals("{}", row.values().get("carried").toString());
        assertEquals(0, row.values().get("blocks_known").asInt());
        Status noKit = new Status(SHOT.stamp(), "Moving[]", "Moving", "Idle", "Idle", WHERE, false, Optional.of(new Condition(20, 20, 0, Optional.empty())),
                "", "", Map.of());
        EventRows.Row kitless = EventRows.row(noKit, "field801");
        assertEquals(20.0, kitless.values().get("health").asDouble());
        assertEquals(0, kitless.values().get("deaths").asInt());
        assertEquals("", kitless.values().get("weapon").asText());
        assertEquals("{}", kitless.values().get("kit").toString());
    }

    /** Alice's dig in the mine, a pickaxe in hand, under her tasking on it. */
    static final Act DUG = new Act(new Stamp(at("2026-11-28T12:00:05.250Z"), 123_456, 6_000, Echelon.SOLDIER, "Alice", "Alpha", "S-7"),
            new Act.Note(Act.Kind.DIG, "stone", "stone_pickaxe", "", 1, Optional.of(new Position(-27, 24, -23)), "MINER", Map.of("why", "the mine")));

    @Test
    void anActIsARowOfTheActTableColumnForColumn() {
        EventRows.Row row = EventRows.row(DUG, "field801");
        assertEquals("act", row.table());
        assertEquals("{\"ts\":\"2026-11-28T12:00:05.250Z\",\"run\":\"field801\",\"world_tick\":123456,\"day_tick\":6000,"
                        + "\"echelon\":\"soldier\",\"unit\":\"Alice\",\"squad\":\"Alpha\",\"order_id\":\"S-7\",\"kind\":\"dig\","
                        + "\"item\":\"stone\",\"tool\":\"stone_pickaxe\",\"target\":\"\",\"count\":1,\"x\":-27.0,\"y\":24.0,\"z\":-23.0,"
                        + "\"routine\":\"MINER\",\"detail\":\"{\\\"why\\\":\\\"the mine\\\"}\",\"expected_ticks\":0,\"ticks\":0,\"answer\":\"\",\"overrun\":0}",
                row.values().toString());
    }

    /** A step's act: its answer and its expected and actual ticks in columns of their own, for the count of overruns by act. */
    @Test
    void aStepsAnswerAndItsTimesAreColumnsOfTheirOwn() {
        Act placed = new Act(DUG.stamp(), new Act.Note(Act.Kind.STEP, "place", "", "", 1, Optional.of(new Position(-27, 24, -23)), "BUILDER",
                Map.of("step", "place the wall"), 4, 6, "confirmed"));
        assertEquals("{\"ts\":\"2026-11-28T12:00:05.250Z\",\"run\":\"field801\",\"world_tick\":123456,\"day_tick\":6000,"
                        + "\"echelon\":\"soldier\",\"unit\":\"Alice\",\"squad\":\"Alpha\",\"order_id\":\"S-7\",\"kind\":\"step\","
                        + "\"item\":\"place\",\"tool\":\"\",\"target\":\"\",\"count\":1,\"x\":-27.0,\"y\":24.0,\"z\":-23.0,"
                        + "\"routine\":\"BUILDER\",\"detail\":\"{\\\"step\\\":\\\"place the wall\\\"}\",\"expected_ticks\":4,\"ticks\":6,\"answer\":\"confirmed\",\"overrun\":1}",
                EventRows.row(placed, "field801").values().toString());
    }

    /** The overrun column is Java's call, the store holding no copy of the factor: a late confirmed answer is one, and nothing else. */
    @Test
    void onlyALateConfirmedAnswerIsAnOverrunRow() {
        java.util.function.BiFunction<Integer, String, Integer> overrun = (ticks, answer) -> EventRows.row(new Act(DUG.stamp(),
                new Act.Note(Act.Kind.STEP, "place", "", "", 1, Optional.of(new Position(0, 64, 0)), "BUILDER", Map.of("step", "s"), 4, ticks, answer)),
                "field801").values().path("overrun").asInt(-1);
        assertEquals(List.of(1, 0, 0, 0), List.of(overrun.apply(6, "confirmed"), overrun.apply(5, "confirmed"),
                overrun.apply(40, "unanswered"), overrun.apply(40, "refused")));
    }

    /** An act the shell never placed - its soldier with no reading yet - can't be a row: the table has no place for nowhere. */
    @Test
    void anActNowhereIsUnwritable() {
        Act nowhere = new Act(DUG.stamp(), new Act.Note(Act.Kind.ATTACK, "", "hand", "zombie", 1, Optional.empty(), "none", Map.of()));
        IllegalArgumentException e = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> EventRows.row(nowhere, "field801"));
        assertTrue(EventRows.unwritable(nowhere, e).startsWith("Act: "), EventRows.unwritable(nowhere, e));
    }

    /** Alice's route walked under her tasking: 12 steps planned, 70 ticks taken, the simulation's 4.9 a step. */
    static final Prediction WALKED = new Prediction(new Stamp(at("2026-11-29T12:00:05.250Z"), 123_456, 6_000, Echelon.SOLDIER, "Alice", "Alpha", "S-7"),
            new Prediction.Note("route", 12, 70, 4.9));

    @Test
    void aPredictionIsARowOfThePredictionTableColumnForColumn() {
        EventRows.Row row = EventRows.row(WALKED, "field801");
        assertEquals("prediction", row.table());
        assertEquals("{\"ts\":\"2026-11-29T12:00:05.250Z\",\"run\":\"field801\",\"world_tick\":123456,\"day_tick\":6000,"
                        + "\"echelon\":\"soldier\",\"unit\":\"Alice\",\"squad\":\"Alpha\",\"order_id\":\"S-7\",\"kind\":\"route\","
                        + "\"planned\":12.0,\"took\":70.0,\"baseline\":4.9}",
                row.values().toString());
    }

    @Test
    void aSimulationsLineIsItsTableAndItsRow() {
        assertEquals("{\"table\":\"activity\",\"row\":" + EventRows.row(MINING, "sim").values() + "}", EventRows.line(MINING, "sim"));
    }
}
