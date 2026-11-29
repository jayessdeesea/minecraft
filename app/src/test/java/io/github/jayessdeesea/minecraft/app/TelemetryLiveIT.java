package io.github.jayessdeesea.minecraft.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.jayessdeesea.minecraft.command.telemetry.Activity;
import io.github.jayessdeesea.minecraft.command.telemetry.Decision;
import io.github.jayessdeesea.minecraft.command.telemetry.OrderEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.Stamp;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The garrison's sink against the store at {@code -Dtelemetry.url} - a scratch one, never the garrison's, since this
 * moves its tables' TTL: the schema applied as the store's own user, a row sent and read back, the queries of
 * tools/ops/telemetry/ run, and a change of retention that rewrites no part. Skipped with no URL given. Outside the
 * verify, like the protocol's live tests: {@code docker run -d --rm --name telemetry-it -p 127.0.0.1:18123:8123 -e
 * CLICKHOUSE_USER=force -e CLICKHOUSE_PASSWORD=force -e CLICKHOUSE_DEFAULT_ACCESS_MANAGEMENT=1 <compose.yaml's image>},
 * then {@code mvn -o -q test -pl app -am -Dtest=TelemetryLiveIT -Dsurefire.failIfNoSpecifiedTests=false
 * -Dtelemetry.url=http://127.0.0.1:18123}.
 */
@Execution(ExecutionMode.SAME_THREAD)
class TelemetryLiveIT {

    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();
    private URI url;

    @BeforeEach
    void aStoreNamed() {
        String given = System.getProperty("telemetry.url");
        assumeTrue(given != null && !given.isBlank(), "no -Dtelemetry.url: a scratch store's, never the garrison's");
        url = URI.create(given);
    }

    private ClickHouseSink sink(String run, int retentionDays) {
        return new ClickHouseSink(new ClickHouseSink.Settings(url, "force", "force", run, retentionDays, 5_000, 5_000, 100,
                Duration.ofSeconds(10), Duration.ofSeconds(5)), Telemetry.schema(), Clockwork.REAL);
    }

    /** {@code sql} run with {@code params} as its {name:Type} parameters, its answer as JSON rows. */
    private List<JsonNode> query(String sql, Map<String, String> params) throws IOException, InterruptedException {
        Map<String, String> all = new LinkedHashMap<>();
        params.forEach((k, v) -> all.put("param_" + k, v));
        all.put("default_format", "JSONEachRow");
        String query = all.entrySet().stream().map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8).replace("+", "%20")).collect(Collectors.joining("&"));
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(url.resolve("/?" + query))
                .header("X-ClickHouse-User", "force").header("X-ClickHouse-Key", "force")
                .POST(HttpRequest.BodyPublishers.ofString(sql)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode(), response.body());
        List<JsonNode> rows = new ArrayList<>();
        for (String line : response.body().lines().filter(l -> !l.isBlank()).toList()) {
            rows.add(JSON.readTree(line));
        }
        return rows;
    }

    private static Activity row(long ts, String run) {
        Activity a = EventRowsTest.MINING;
        Stamp s = a.stamp();
        return new Activity(new Stamp(ts, s.worldTick(), s.dayTick(), s.echelon(), "Alice-" + run, s.squad(), s.orderId()), a.kind(),
                a.activity(), ts - 120_000, ts - 60_000, Activity.EndedBy.CHANGE, "no task", true, a.report(), a.orderKind(), a.hands(),
                a.at(), a.detail());
    }

    private List<String> parts() throws IOException, InterruptedException {
        return query("SELECT name FROM system.parts WHERE database = 'force' AND table = 'activity' AND active ORDER BY name", Map.of())
                .stream().map(r -> r.get("name").asText()).toList();
    }

    @Test
    void theSchemaIsAppliedARowGoesInAndTheQueriesReadIt() throws Exception {
        String run = "it-" + UUID.randomUUID();
        long now = System.currentTimeMillis();
        try (ClickHouseSink sink = sink(run, 7)) {
            sink.accept(row(now, run));
            assertInstanceOf(StoreHealth.Landed.class, sink.flush());
            assertEquals(0, sink.lost());
        }
        List<JsonNode> versions = query("SELECT version, name FROM force.schema_version ORDER BY version", Map.of());
        assertEquals(List.of(1, 2, 3, 4, 5), versions.stream().map(v -> v.get("version").asInt()).distinct().toList(), "every file recorded: " + versions);

        List<JsonNode> back = query("SELECT * FROM force.activity WHERE run = {run:String}", Map.of("run", run));
        assertEquals(1, back.size(), back.toString());
        JsonNode r = back.getFirst();
        assertEquals("Alice-" + run, r.get("unit").asText());
        assertEquals("cut the mine", r.get("activity").asText());
        assertEquals(60_000, r.get("held_ms").asInt());
        assertEquals("change", r.get("ended_by").asText());
        assertEquals(1, r.get("returned").asInt());
        assertEquals(EventRows.row(row(now, run), run).values().get("detail").asText(), r.get("detail").asText());

        Path queries = Path.of("..", "tools", "ops", "telemetry");
        List<JsonNode> changes = query(Files.readString(queries.resolve("activity-changes.sql")), Map.of("run", run));
        assertEquals(1, changes.size(), changes.toString());
        assertEquals(1, changes.getFirst().get("changes").asInt());
        assertEquals(1, changes.getFirst().get("returns").asInt());
        JsonNode totals = query(Files.readString(queries.resolve("activity-totals.sql")), Map.of("run", run)).getFirst();
        assertEquals(1, totals.get("changes").asInt());
        assertEquals(1, totals.get("returns").asInt());
        List<JsonNode> transitions = query(Files.readString(queries.resolve("activity-transitions.sql")), Map.of("run", run));
        assertEquals("no task", transitions.getFirst().get("next").asText());
        List<JsonNode> onTask = query(Files.readString(queries.resolve("time-on-task.sql")), Map.of("hours", "1"));
        assertTrue(onTask.stream().anyMatch(t -> t.get("unit").asText().equals("Alice-" + run) && t.get("seconds").asInt() == 60), onTask.toString());
    }

    /** {@code event} of {@code unit}'s order {@code id}, at {@code ts}: a copy of the table's own row with what differs. */
    private static OrderEvent order(long ts, String unit, String id, OrderEvent.Event event, OrderEvent.Level level, String parent,
                                    String reason, long age) {
        OrderEvent o = EventRowsTest.STALLED;
        Stamp s = o.stamp();
        return new OrderEvent(new Stamp(ts, s.worldTick(), s.dayTick(), s.echelon(), unit, s.squad(), id), event, level, o.fromUnit(), o.kind(),
                parent, reason, "", age, event == OrderEvent.Event.STALLED ? o.params() : Map.of());
    }

    /** An order's life goes in a row a transition, and the orders, taken-off and stalled queries read it. */
    @Test
    void anOrdersEventsGoInAndTheirQueriesReadThem() throws Exception {
        String run = "it-" + UUID.randomUUID();
        String bob = "Bob-" + run;
        long now = System.currentTimeMillis();
        try (ClickHouseSink sink = sink(run, 7)) {
            sink.accept(order(now - 3_000, "Alpha", "T-1", OrderEvent.Event.ISSUED, OrderEvent.Level.TASK, "OP-1", "", 0));
            sink.accept(order(now - 2_000, bob, "S-1", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            sink.accept(order(now - 1_000, bob, "S-1", OrderEvent.Event.STALLED, OrderEvent.Level.TASKING, "", "", 125_000));
            sink.accept(order(now, bob, "S-1", OrderEvent.Event.TAKEN_OFF, OrderEvent.Level.TASKING, "", "stalled", 130_000));
            assertInstanceOf(StoreHealth.Landed.class, sink.flush());
            assertEquals(0, sink.lost());
        }
        List<JsonNode> back = query("SELECT * FROM force.order_event WHERE run = {run:String} AND event = 'stalled'", Map.of("run", run));
        assertEquals(1, back.size(), back.toString());
        JsonNode r = back.getFirst();
        assertEquals(bob, r.get("unit").asText());
        assertEquals("S-1", r.get("order_id").asText());
        assertEquals("tasking", r.get("level").asText());
        assertEquals("wall the camp", r.get("kind").asText());
        assertEquals(125_000, r.get("age_ms").asInt());
        assertEquals(EventRows.row(EventRowsTest.STALLED, run).values().get("params").asText(), r.get("params").asText());

        Path queries = Path.of("..", "tools", "ops", "telemetry");
        List<JsonNode> orders = query(Files.readString(queries.resolve("orders.sql")), Map.of("run", run));
        assertEquals(List.of("T-1", "S-1"), orders.stream().map(o -> o.get("order_id").asText()).toList(), orders.toString());
        assertEquals("T-1", orders.get(1).get("parent_id").asText());
        assertEquals(List.of("stalled", "taken_off"), JSON.convertValue(orders.get(1).get("events"), List.class));
        assertEquals(130_000, orders.get(1).get("last_ms").asInt(), "the age of its last transition");
        List<JsonNode> takenOff = query(Files.readString(queries.resolve("taken-off.sql")), Map.of("run", run));
        assertEquals(1, takenOff.size(), takenOff.toString());
        assertEquals("wall the camp", takenOff.getFirst().get("task").asText());
        assertEquals(1, takenOff.getFirst().get("taken_off").asInt());
        assertEquals(0, takenOff.getFirst().get("churned").asInt(), "taken off after 130 s: no churn");
        assertEquals(1, takenOff.getFirst().get("was_stalled").asInt());
        List<JsonNode> stalled = query(Files.readString(queries.resolve("stalled.sql")), Map.of("hours", "1"));
        JsonNode hers = stalled.stream().filter(s -> s.get("unit").asText().equals(bob)).findFirst().orElseThrow(() -> new AssertionError(stalled.toString()));
        assertEquals(120_000, hers.get("not_fallen_ms").asInt());
        assertEquals(50, hers.get("units_left").asInt());
        assertEquals("Fortifying[]", hers.get("report").asText());
    }

    /** A decision goes in a row, what it was shown and chose as JSON, the orders it issued an array. */
    @Test
    void aDecisionGoesInWithItsIssuedAnArray() throws Exception {
        String run = "it-" + UUID.randomUUID();
        Decision d = EventRowsTest.DUSK;
        Stamp s = d.stamp();
        Decision sent = new Decision(new Stamp(System.currentTimeMillis(), s.worldTick(), s.dayTick(), s.echelon(), "PL-" + run, s.squad(), s.orderId()),
                d.decider(), d.trigger(), d.tookMillis(), d.outcome(), d.rule(), d.shown(), d.chose(), d.issued());
        try (ClickHouseSink sink = sink(run, 7)) {
            sink.accept(sent);
            assertInstanceOf(StoreHealth.Landed.class, sink.flush());
            assertEquals(0, sink.lost());
        }
        List<JsonNode> back = query("SELECT * FROM force.decision WHERE run = {run:String}", Map.of("run", run));
        assertEquals(1, back.size(), back.toString());
        JsonNode r = back.getFirst();
        assertEquals("PL-" + run, r.get("unit").asText());
        assertEquals("OP-2", r.get("order_id").asText());
        assertEquals("rules", r.get("decider").asText());
        assertEquals("dusk; Bravo has no objective", r.get("trigger").asText());
        assertEquals(3, r.get("took_ms").asInt());
        assertEquals("issued", r.get("outcome").asText());
        assertEquals("", r.get("rule").asText());
        assertEquals(List.of("T-7", "T-8"), JSON.convertValue(r.get("issued"), List.class));
        EventRows.Row row = EventRows.row(sent, run);
        assertEquals(row.values().get("shown").asText(), r.get("shown").asText());
        assertEquals(row.values().get("chose").asText(), r.get("chose").asText());
        assertEquals(List.of("T-8"), query("SELECT issued[2] AS second FROM force.decision WHERE run = {run:String}", Map.of("run", run))
                .stream().map(x -> x.get("second").asText()).toList(), "an array the store indexes");
    }

    /** A span the wall clock stepped back across - its end before its start - goes in as it was, and so does its batch. */
    @Test
    void aSpanEndingBeforeItBeganIsStored() throws Exception {
        String run = "it-" + UUID.randomUUID();
        long now = System.currentTimeMillis();
        Activity good = row(now, run);
        Activity back = new Activity(good.stamp(), good.kind(), good.activity(), good.started(), now + 2_000, good.endedBy(), good.next(),
                good.returned(), good.report(), good.orderKind(), good.hands(), good.at(), good.detail());
        try (ClickHouseSink sink = sink(run, 7)) {
            sink.accept(good);
            sink.accept(back);
            assertInstanceOf(StoreHealth.Landed.class, sink.flush());
            assertEquals(0, sink.lost());
        }
        assertEquals(List.of(-2_000L, 60_000L), query("SELECT held_ms FROM force.activity WHERE run = {run:String} ORDER BY held_ms", Map.of("run", run))
                .stream().map(r -> r.get("held_ms").asLong()).toList());
    }

    /** A change of retention is the table's metadata only: no mutation, and the parts written before stand as they were. */
    @Test
    void aChangeOfRetentionRewritesNoPart() throws Exception {
        String run = "it-" + UUID.randomUUID();
        try (ClickHouseSink sink = sink(run, 7)) {
            sink.accept(row(System.currentTimeMillis(), run));
            assertInstanceOf(StoreHealth.Landed.class, sink.flush());
        }
        query("SYSTEM STOP MERGES force.activity", Map.of()); // a merge between the two reads would rename parts too
        try {
            List<String> before = parts();
            long mutations = mutations();
            try (ClickHouseSink shorter = sink(run, 3)) {
                assertInstanceOf(StoreHealth.Landed.class, shorter.flush());
            }
            String created = query("SELECT create_table_query AS q FROM system.tables WHERE database = 'force' AND name = 'activity'", Map.of())
                    .getFirst().get("q").asText();
            List<String> after = parts();
            long mutationsAfter = mutations();
            try (ClickHouseSink back = sink(run, 7)) {
                assertInstanceOf(StoreHealth.Landed.class, back.flush());
            }
            assertTrue(created.contains("toIntervalDay(3)") || created.contains("INTERVAL 3 DAY"), created);
            assertEquals(mutations, mutationsAfter, "no mutation");
            assertEquals(before, after, "the parts as they were");
        } finally {
            query("SYSTEM START MERGES force.activity", Map.of());
        }
    }

    private long mutations() throws IOException, InterruptedException {
        return query("SELECT count() AS n FROM system.mutations WHERE database = 'force' AND table = 'activity'", Map.of())
                .getFirst().get("n").asLong();
    }
}
