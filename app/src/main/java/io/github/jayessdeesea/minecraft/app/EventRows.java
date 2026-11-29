package io.github.jayessdeesea.minecraft.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.jayessdeesea.minecraft.command.telemetry.Activity;
import io.github.jayessdeesea.minecraft.command.telemetry.Decision;
import io.github.jayessdeesea.minecraft.command.telemetry.ForceEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.OrderEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.Stamp;

import java.time.Instant;
import java.util.Locale;

/**
 * Each of the force's events as a row of its table in the store, through Jackson: a column a field, in the table's
 * order; times as ISO-8601 instants (the store parses them with {@code date_time_input_format=best_effort}); names of
 * kinds in lower case; what's particular to an event, an activity's {@code detail}, an order event's {@code params}, a
 * decision's {@code shown} and {@code chose}, one JSON string, the keys of every map in it sorted; a decision's
 * {@code issued} an array.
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
