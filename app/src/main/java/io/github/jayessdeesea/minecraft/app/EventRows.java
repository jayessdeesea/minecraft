package io.github.jayessdeesea.minecraft.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.jayessdeesea.minecraft.command.Condition;
import io.github.jayessdeesea.minecraft.command.Kit;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.telemetry.Act;
import io.github.jayessdeesea.minecraft.command.telemetry.Activity;
import io.github.jayessdeesea.minecraft.command.telemetry.Decision;
import io.github.jayessdeesea.minecraft.command.telemetry.ForceEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.Incident;
import io.github.jayessdeesea.minecraft.command.telemetry.OrderEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.Prediction;
import io.github.jayessdeesea.minecraft.command.telemetry.Stamp;
import io.github.jayessdeesea.minecraft.command.telemetry.Status;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.TreeMap;

/**
 * Each of the force's events as a row of its table in the store, through Jackson: a column a field, in the table's
 * order; times as ISO-8601 instants (the store parses them with {@code date_time_input_format=best_effort}); names of
 * kinds in lower case; what's particular to an event, an activity's {@code detail}, an order event's {@code params}, a
 * decision's {@code shown} and {@code chose}, an incident's and an act's {@code detail}, one JSON string, the keys of
 * every map in it sorted; a decision's {@code issued} and an incident's {@code hostiles} arrays; a status's {@code kit}
 * and {@code carried} objects, for the store's Map columns; what isn't known - an incident nowhere, a condition not yet
 * reported - JSON null. An act is always somewhere: one nowhere is unwritable. A prediction has no detail of its own:
 * the column's default stands.
 */
final class EventRows {

    /** Every map it writes sorted by its keys, at every depth. */
    private static final ObjectMapper JSON = new ObjectMapper().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);

    private EventRows() {
    }

    /** A row of {@code table}. */
    record Row(String table, ObjectNode values) {
    }

    /** {@code event}'s row, of the garrison's run {@code run}. */
    static Row row(ForceEvent event, String run) {
        return switch (event) {
            case Activity a -> new Row("activity", activity(a, run));
            case OrderEvent o -> new Row("order_event", orderEvent(o, run));
            case Decision d -> new Row("decision", decision(d, run));
            case Incident i -> new Row("incident", incident(i, run));
            case Status s -> new Row("status", status(s, run));
            case Act a -> new Row("act", act(a, run));
            case Prediction p -> new Row("prediction", prediction(p, run));
        };
    }

    /** The kind of fault {@code e} is, thrown writing {@code event}'s row: the event's type and where it threw. */
    static String unwritable(ForceEvent event, RuntimeException e) {
        return event.getClass().getSimpleName() + ": " + Faults.site(e);
    }

    /** {@code event} as one JSON line, its table and its row: a simulation's log carries its events so. */
    static String line(ForceEvent event, String run) {
        Row row = row(event, run);
        ObjectNode line = JSON.createObjectNode();
        line.put("table", row.table());
        line.set("row", row.values());
        return line.toString();
    }

    private static ObjectNode activity(Activity a, String run) {
        ObjectNode row = stamped(a.stamp(), run);
        row.put("kind", lower(a.kind()));
        row.put("activity", a.activity());
        row.put("started", Instant.ofEpochMilli(a.started()).toString());
        row.put("from_ts", Instant.ofEpochMilli(a.from()).toString());
        row.put("held_ms", a.stamp().ts() - a.from());
        row.put("ended_by", lower(a.endedBy()));
        row.put("next", a.next());
        row.put("returned", a.returned() ? 1 : 0);
        row.put("report", a.report());
        row.put("order_kind", a.orderKind());
        row.put("hands", a.hands());
        row.put("x", a.at().x());
        row.put("y", a.at().y());
        row.put("z", a.at().z());
        try {
            row.put("detail", JSON.writeValueAsString(a.detail()));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("an activity's detail isn't JSON: " + a.detail(), e);
        }
        return row;
    }

    private static ObjectNode orderEvent(OrderEvent o, String run) {
        ObjectNode row = stamped(o.stamp(), run);
        row.put("event", lower(o.event()));
        row.put("level", lower(o.level()));
        row.put("from_unit", o.fromUnit());
        row.put("kind", o.kind());
        row.put("parent_id", o.parentId());
        row.put("reason", o.reason());
        row.put("intent", o.intent());
        row.put("age_ms", o.ageMillis());
        try {
            row.put("params", JSON.writeValueAsString(o.params()));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("an order event's params aren't JSON: " + o.params(), e);
        }
        return row;
    }

    private static ObjectNode decision(Decision d, String run) {
        ObjectNode row = stamped(d.stamp(), run);
        row.put("decider", lower(d.decider()));
        row.put("trigger", d.trigger());
        row.put("took_ms", d.tookMillis());
        row.put("outcome", lower(d.outcome()));
        row.put("rule", d.rule());
        try {
            row.put("shown", JSON.writeValueAsString(d.shown()));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("what a decision was shown isn't JSON: " + d.shown(), e);
        }
        try {
            row.put("chose", JSON.writeValueAsString(d.chose()));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("what a decision chose isn't JSON: " + d.chose(), e);
        }
        ArrayNode issued = row.putArray("issued");
        d.issued().forEach(issued::add);
        return row;
    }

    private static ObjectNode incident(Incident i, String run) {
        ObjectNode row = stamped(i.stamp(), run);
        Incident.Note n = i.note();
        row.put("kind", lower(n.kind()));
        row.put("what", n.what());
        row.put("cause", n.cause());
        coordinate(row, "x", n.at().map(p -> OptionalDouble.of(p.x())).orElse(OptionalDouble.empty()));
        coordinate(row, "y", n.at().map(p -> OptionalDouble.of(p.y())).orElse(OptionalDouble.empty()));
        coordinate(row, "z", n.at().map(p -> OptionalDouble.of(p.z())).orElse(OptionalDouble.empty()));
        coordinate(row, "health", n.health());
        ArrayNode hostiles = row.putArray("hostiles");
        n.hostiles().forEach(hostiles::add);
        row.put("held_ms", n.heldMillis());
        try {
            row.put("detail", JSON.writeValueAsString(n.detail()));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("an incident's detail isn't JSON: " + n.detail(), e);
        }
        return row;
    }

    private static ObjectNode status(Status s, String run) {
        ObjectNode row = stamped(s.stamp(), run);
        row.put("report_kind", s.reportKind());
        row.put("report", s.report());
        row.put("order_kind", s.orderKind());
        row.put("order_said", s.order());
        row.put("x", s.at().x());
        row.put("y", s.at().y());
        row.put("z", s.at().z());
        row.put("blocks_known", s.blocksKnown() ? 1 : 0);
        Optional<Condition> c = s.condition();
        coordinate(row, "health", c.map(k -> OptionalDouble.of(k.health())).orElse(OptionalDouble.empty()));
        c.ifPresentOrElse(k -> row.put("food", k.food()), () -> row.putNull("food"));
        c.ifPresentOrElse(k -> row.put("deaths", k.deaths()), () -> row.putNull("deaths"));
        Optional<Kit> kit = c.flatMap(Condition::kit);
        row.put("weapon", kit.flatMap(Kit::weapon).orElse(""));
        counts(row.putObject("kit"), kit.map(Kit::counts).orElse(Map.of()));
        counts(row.putObject("carried"), s.carried());
        row.put("activity", s.activity());
        row.put("hands", s.hands());
        return row;
    }

    private static ObjectNode act(Act a, String run) {
        ObjectNode row = stamped(a.stamp(), run);
        Act.Note n = a.note();
        row.put("kind", lower(n.kind()));
        row.put("item", n.item());
        row.put("tool", n.tool());
        row.put("target", n.target());
        row.put("count", n.count());
        // The shell gives an act with no place of its own the soldier's: one still nowhere had no soldier's reading to take.
        Position at = n.at().orElseThrow(() -> new IllegalArgumentException("an act nowhere: " + n.kind()));
        row.put("x", at.x());
        row.put("y", at.y());
        row.put("z", at.z());
        row.put("routine", n.routine());
        try {
            row.put("detail", JSON.writeValueAsString(n.detail()));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("an act's detail isn't JSON: " + n.detail(), e);
        }
        row.put("expected_ticks", n.expectedTicks());
        row.put("ticks", n.ticks());
        row.put("answer", n.answer());
        row.put("overrun", n.overrun().isPresent() ? 1 : 0); // Java's call: the store holds no copy of the factor
        return row;
    }

    private static ObjectNode prediction(Prediction p, String run) {
        ObjectNode row = stamped(p.stamp(), run);
        Prediction.Note n = p.note();
        row.put("kind", n.kind());
        row.put("planned", n.planned());
        row.put("took", n.took());
        row.put("baseline", n.baseline());
        return row;
    }

    /** {@code value} as the column {@code name}: JSON null where it isn't known. */
    private static void coordinate(ObjectNode row, String name, OptionalDouble value) {
        if (value.isPresent()) {
            row.put(name, value.getAsDouble());
        } else {
            row.putNull(name);
        }
    }

    /** {@code counts} into {@code map}, a column of the store's Map type, sorted by key. */
    private static void counts(ObjectNode map, Map<String, Integer> counts) {
        new TreeMap<>(counts).forEach(map::put);
    }


    /** The columns every table has, from the stamp, and the run the sink adds. */
    private static ObjectNode stamped(Stamp stamp, String run) {
        ObjectNode row = JSON.createObjectNode();
        row.put("ts", Instant.ofEpochMilli(stamp.ts()).toString());
        row.put("run", run);
        row.put("world_tick", stamp.worldTick());
        row.put("day_tick", stamp.dayTick());
        row.put("echelon", lower(stamp.echelon()));
        row.put("unit", stamp.unit());
        row.put("squad", stamp.squad());
        row.put("order_id", stamp.orderId());
        return row;
    }

    private static String lower(Enum<?> e) {
        return e.name().toLowerCase(Locale.ROOT);
    }
}
