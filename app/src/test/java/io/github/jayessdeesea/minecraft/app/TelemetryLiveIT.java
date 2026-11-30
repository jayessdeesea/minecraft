package io.github.jayessdeesea.minecraft.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.jayessdeesea.minecraft.command.Condition;
import io.github.jayessdeesea.minecraft.command.Kit;
import io.github.jayessdeesea.minecraft.command.Order;
import io.github.jayessdeesea.minecraft.command.Position;
import io.github.jayessdeesea.minecraft.command.Report;
import io.github.jayessdeesea.minecraft.command.SoldierStatus;
import io.github.jayessdeesea.minecraft.command.telemetry.Act;
import io.github.jayessdeesea.minecraft.command.telemetry.Activity;
import io.github.jayessdeesea.minecraft.command.telemetry.Decision;
import io.github.jayessdeesea.minecraft.command.telemetry.Incident;
import io.github.jayessdeesea.minecraft.command.telemetry.OrderEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.Prediction;
import io.github.jayessdeesea.minecraft.command.telemetry.Stamp;
import io.github.jayessdeesea.minecraft.command.telemetry.Status;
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
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The garrison's sink against the store at {@code -Dtelemetry.url} - a scratch one, never the garrison's, since this
 * moves its tables' TTL: the schema applied as the store's own user, a row sent and read back, the queries of
 * tools/ops/telemetry/ run, and a change of retention that rewrites no part. Skipped with no URL given; failed, before
 * anything is written, on a store holding any run but a test's. Outside the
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
    void aStoreNamed() throws Exception {
        String given = System.getProperty("telemetry.url");
        assumeTrue(given != null && !given.isBlank(), "no -Dtelemetry.url: a scratch store's, never the garrison's");
        url = URI.create(given);
        assertEquals(List.of(), aRunNotThis(), "a store holding a run of the force's is the garrison's, never a scratch one: " + url);
    }

    /**
     * The runs not a test's in any table of the store that has a run - none in a scratch one. A garrison's store would be
     * written into, its TTL moved and its watch paged by this test's rows, so it is refused before anything is written.
     */
    private List<JsonNode> aRunNotThis() throws IOException, InterruptedException {
        List<JsonNode> others = new ArrayList<>();
        for (JsonNode table : query("SELECT c.table AS name FROM system.columns c JOIN system.tables t ON t.database = c.database AND t.name = c.table"
                + " WHERE c.database = 'force' AND c.name = 'run' AND t.engine LIKE '%MergeTree' ORDER BY name", Map.of())) {
            for (JsonNode run : query("SELECT DISTINCT run FROM force.`" + table.get("name").asText() + "` WHERE run NOT LIKE 'it-%' LIMIT 3", Map.of())) {
                others.add(JSON.createObjectNode().put(table.get("name").asText(), run.get("run").asText()));
            }
        }
        return others;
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
        assertEquals(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11), versions.stream().map(v -> v.get("version").asInt()).distinct().toList(), "every file recorded: " + versions);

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

    /** {@code query}'s rows for this run's units, by unit and level. */
    private static List<String> mostOf(List<JsonNode> rows, String run) {
        return rows.stream().filter(r -> r.get("unit").asText().endsWith(run))
                .map(r -> r.get("unit").asText() + " " + r.get("level").asText() + " " + r.get("most").asInt()).sorted().toList();
    }

    /**
     * Each issued order is counted a minute by the view, the stall that isn't an order not at all; orders-received reads
     * the most in any window of the minutes given, each level apart: seven taskings in three minutes, and one twenty
     * minutes before them, are a most of 7 in five minutes, once.
     */
    @Test
    void ordersReceivedCountsTheIssuedOnesInAnyWindow() throws Exception {
        String run = "it-" + UUID.randomUUID();
        String bob = "Bob-" + run;
        String alpha = "Alpha-" + run;
        long m0 = System.currentTimeMillis() / 60_000 * 60_000 - 4 * 60_000;
        List<Long> seven = List.of(m0 + 10_000, m0 + 20_000, m0 + 30_000, m0 + 70_000, m0 + 80_000, m0 + 130_000, m0 + 140_000);
        try (ClickHouseSink sink = sink(run, 7)) {
            sink.accept(order(m0 - 20 * 60_000, bob, "S-0", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            for (int i = 0; i < seven.size(); i++) {
                sink.accept(order(seven.get(i), bob, "S-" + (i + 1), OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            }
            sink.accept(order(m0 + 150_000, bob, "S-7", OrderEvent.Event.STALLED, OrderEvent.Level.TASKING, "", "", 125_000));
            for (int i = 0; i < 6; i++) {
                sink.accept(order(m0 + 61_000 + i * 1_000, alpha, "T-" + (i + 1), OrderEvent.Event.ISSUED, OrderEvent.Level.TASK, "OP-1", "", 0));
            }
            assertInstanceOf(StoreHealth.Landed.class, sink.flush());
            assertEquals(0, sink.lost());
        }
        List<JsonNode> counted = query("SELECT unit, level, sum(n) AS n FROM force.orders_received WHERE run = {run:String} GROUP BY unit, level"
                + " ORDER BY level", Map.of("run", run));
        assertEquals(List.of(alpha + " task 6", bob + " tasking 8"), counted.stream().map(c -> c.get("unit").asText() + " " + c.get("level").asText()
                + " " + c.get("n").asInt()).toList(), "the issued rows a minute, the stall none: " + counted);

        Path queries = Path.of("..", "tools", "ops", "telemetry");
        String sql = Files.readString(queries.resolve("orders-received.sql"));
        List<JsonNode> over5 = query(sql, Map.of("more_than", "5", "minutes", "5", "hours", "1"));
        assertEquals(List.of(alpha + " task 6", bob + " tasking 7"), mostOf(over5, run), over5.toString());
        JsonNode hers = over5.stream().filter(r -> r.get("unit").asText().equals(bob)).findFirst().orElseThrow();
        String m2 = Instant.ofEpochMilli(m0 + 120_000).toString().replace("T", " ").replace("Z", "");
        assertEquals(1, hers.get("windows_over").asInt(), "the windows ending at m0, m1 and m2 hold 3, 5 and 7: " + hers);
        assertEquals(m2, hers.get("first_over").asText(), hers.toString());
        assertEquals(m2, hers.get("busiest").asText(), hers.toString());
        assertEquals(8, hers.get("total").asInt(), hers.toString());
        assertEquals(List.of(), mostOf(query(sql, Map.of("more_than", "7", "minutes", "5", "hours", "1")), run), "none more than 7");
    }

    /**
     * A window is {@code minutes} wide, whole at the edge of the hours, and one run's, one level's: two orders four
     * minutes apart are one window of five, five apart are two; two of the same unit at two levels, or in two runs, are
     * never added; and two either side of the hour's edge are one window, its start read back past the edge.
     */
    @Test
    void ordersReceivedWindowsAreWholeAndApartByLevelAndRun() throws Exception {
        String run = "it-" + UUID.randomUUID();
        long top = System.currentTimeMillis() / 60_000 * 60_000;
        long m = top - 10 * 60_000;
        try (ClickHouseSink sink = sink(run, 7)) {
            sink.accept(order(m, "Dana-" + run, "S-1", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            sink.accept(order(m + 4 * 60_000, "Dana-" + run, "S-2", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            sink.accept(order(m, "Erin-" + run, "S-3", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            sink.accept(order(m + 5 * 60_000, "Erin-" + run, "S-4", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            sink.accept(order(m, "Finn-" + run, "S-5", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            sink.accept(order(m + 1_000, "Finn-" + run, "T-2", OrderEvent.Event.ISSUED, OrderEvent.Level.TASK, "OP-1", "", 0));
            sink.accept(order(m + 60_000, "Gus-" + run, "S-6", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            sink.accept(order(top - 62 * 60_000, "Hank-" + run, "S-7", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            sink.accept(order(top - 58 * 60_000, "Hank-" + run, "S-8", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            assertInstanceOf(StoreHealth.Landed.class, sink.flush());
        }
        try (ClickHouseSink sink = sink("it-" + UUID.randomUUID(), 7)) { // the next run, the same soldier
            sink.accept(order(m + 2 * 60_000, "Gus-" + run, "S-1", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            assertInstanceOf(StoreHealth.Landed.class, sink.flush());
        }
        String sql = Files.readString(Path.of("..", "tools", "ops", "telemetry", "orders-received.sql"));
        assertEquals(List.of("Dana-" + run + " tasking 2", "Hank-" + run + " tasking 2"), mostOf(query(sql, Map.of("more_than", "1", "minutes", "5",
                "hours", "1")), run), "four minutes apart one window, five apart two; levels and runs apart; the edge's window whole");
        JsonNode gus = query(sql, Map.of("more_than", "0", "minutes", "5", "hours", "1")).stream()
                .filter(r -> r.get("unit").asText().equals("Gus-" + run)).findFirst().orElseThrow();
        assertEquals(List.of(1, 2), List.of(gus.get("most").asInt(), gus.get("total").asInt()), "the most a run's, the total both runs': " + gus);
    }

    /**
     * never-done reads the taskings issued with no done, a row for each way they ended and why - one done not among them,
     * one taken off stalled, one taken off after a CANTCO, one taken off and interrupted after, one still open and aged to
     * its run's last event - joined on run and id, so a done of the same id in another run is not this one's.
     */
    @Test
    void neverDoneReadsTheOrdersWithNoDoneAndHowEachEnded() throws Exception {
        String run = "it-" + UUID.randomUUID();
        String carl = "Carl-" + run;
        long now = System.currentTimeMillis();
        try (ClickHouseSink sink = sink(run, 7)) {
            sink.accept(order(now - 60_000, carl, "S-1", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            sink.accept(order(now - 50_000, carl, "S-1", OrderEvent.Event.DONE, OrderEvent.Level.TASKING, "", "", 10_000));
            sink.accept(order(now - 59_000, carl, "S-2", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            sink.accept(order(now - 40_000, carl, "S-2", OrderEvent.Event.STALLED, OrderEvent.Level.TASKING, "", "", 19_000));
            sink.accept(order(now - 30_000, carl, "S-2", OrderEvent.Event.TAKEN_OFF, OrderEvent.Level.TASKING, "", "stalled", 29_000));
            sink.accept(order(now - 58_000, carl, "S-3", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            sink.accept(order(now - 45_000, carl, "S-3", OrderEvent.Event.CANTCO, OrderEvent.Level.TASKING, "", "no path", 13_000));
            sink.accept(order(now - 44_000, carl, "S-3", OrderEvent.Event.TAKEN_OFF, OrderEvent.Level.TASKING, "", "cantco", 14_000));
            sink.accept(order(now - 57_000, carl, "S-4", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            sink.accept(order(now - 56_000, carl, "S-5", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            sink.accept(order(now - 55_000, carl, "S-5", OrderEvent.Event.TAKEN_OFF, OrderEvent.Level.TASKING, "", "unit stood down", 1_000));
            sink.accept(order(now - 54_000, carl, "S-5", OrderEvent.Event.INTERRUPTED, OrderEvent.Level.TASKING, "", "fighting", 2_000));
            assertInstanceOf(StoreHealth.Landed.class, sink.flush());
        }
        String dora = "Dora-" + run;
        try (ClickHouseSink ended = sink("it-" + UUID.randomUUID(), 7)) { // a run whose last event was ten minutes after the order
            ended.accept(order(now - 30 * 60_000, dora, "S-1", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            ended.accept(order(now - 25 * 60_000, dora, "S-2", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            ended.accept(order(now - 20 * 60_000, dora, "S-2", OrderEvent.Event.DONE, OrderEvent.Level.TASKING, "", "", 5 * 60_000));
            assertInstanceOf(StoreHealth.Landed.class, ended.flush());
        }
        try (ClickHouseSink other = sink("it-" + UUID.randomUUID(), 7)) {
            other.accept(order(now - 20_000, carl, "S-4", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "T-1", "", 0));
            other.accept(order(now - 10_000, carl, "S-4", OrderEvent.Event.DONE, OrderEvent.Level.TASKING, "", "", 10_000));
            assertInstanceOf(StoreHealth.Landed.class, other.flush());
        }
        String sql = Files.readString(Path.of("..", "tools", "ops", "telemetry", "never-done.sql"));
        List<JsonNode> rows = query(sql, Map.of("hours", "1", "unit", carl));
        assertEquals(List.of("open   0 1", "taken_off cantco no path 0 1", "taken_off stalled  1 1", "taken_off unit stood down  0 1"), rows.stream()
                .map(r -> r.get("ended").asText() + " " + r.get("reason").asText() + " " + r.get("cantco").asText() + " " + r.get("stalled").asInt()
                        + " " + r.get("orders").asInt()).sorted().toList(), "four ways, no done, an interruption after the taking off no matter: " + rows);
        JsonNode open = rows.stream().filter(r -> r.get("ended").asText().equals("open")).findFirst().orElseThrow();
        assertEquals(27_000, open.get("longest_ms").asLong(), "an open one aged to its run's last event, S-2's taking off: " + open);
        assertEquals(29_000, rows.stream().filter(r -> r.get("reason").asText().equals("stalled")).findFirst().orElseThrow().get("longest_ms").asLong());
        assertEquals(List.of("tasking"), rows.stream().map(r -> r.get("level").asText()).distinct().toList());
        assertEquals(4, query(sql, Map.of("hours", "1", "unit", "")).stream().filter(r -> r.get("unit").asText().equals(carl)).count(), "'' is every unit");
        List<JsonNode> hers = query(sql, Map.of("hours", "1", "unit", dora));
        assertEquals(List.of("open 600000"), hers.stream().map(r -> r.get("ended").asText() + " " + r.get("longest_ms").asLong()).toList(),
                "held ten minutes while its run ran, not aged to now: " + hers);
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

    /** {@code s} for {@code unit} at {@code ts}. */
    private static Stamp at(Stamp s, long ts, String unit) {
        return new Stamp(ts, s.worldTick(), s.dayTick(), s.echelon(), unit, s.squad(), s.orderId());
    }

    private static Status status(Stamp s, long ts, String unit, Optional<Condition> condition) {
        return new Status(at(s, ts, unit), "Mining[step=1, steps=9]", "Mining", "MoveTo (1, 64, -2)", "MoveTo", new Position(-26.5, 24, -22.5), true,
                condition, "cut the mine", "miner", Map.of("cobblestone", 12, "logs", 3));
    }

    /** An incident goes in with its nulls and its hostiles an array; a status with its kit and what it carries maps the store indexes. */
    @Test
    void anIncidentAndAStatusGoInWithTheirNullsArraysAndMaps() throws Exception {
        String run = "it-" + UUID.randomUUID();
        String alice = "Alice-" + run;
        long now = System.currentTimeMillis();
        Incident shot = new Incident(at(EventRowsTest.SHOT.stamp(), now, alice), EventRowsTest.SHOT.note());
        Incident fault = new Incident(at(EventRowsTest.SHOT.stamp(), now + 1, alice), new Incident.Note(Incident.Kind.FAULT, "Alice's tick", "sig",
                Optional.empty(), OptionalDouble.empty(), List.of(), 60_000, Map.of("phase", "alarm", "count", 3)));
        Kit kit = new Kit(Optional.of("stone_sword"), 5, 4, 0, 0, 0, 0, false, true, 0, false, 1);
        try (ClickHouseSink sink = sink(run, 7)) {
            sink.accept(shot);
            sink.accept(fault);
            sink.accept(status(shot.stamp(), now, alice, Optional.of(new Condition(17.5, 18, 2, Optional.of(kit)))));
            sink.accept(status(shot.stamp(), now + 5_000, alice, Optional.empty()));
            assertInstanceOf(StoreHealth.Landed.class, sink.flush());
            assertEquals(0, sink.lost());
        }
        List<JsonNode> incidents = query("SELECT * FROM force.incident WHERE run = {run:String} ORDER BY ts", Map.of("run", run));
        assertEquals(2, incidents.size(), incidents.toString());
        JsonNode death = incidents.getFirst();
        assertEquals("death", death.get("kind").asText());
        assertEquals("death.attack.arrow", death.get("what").asText());
        assertEquals("entity.minecraft.skeleton", death.get("cause").asText());
        assertEquals(-26.5, death.get("x").asDouble());
        assertTrue(death.get("health").isNull(), "health not known: null, not 0");
        assertEquals(List.of("skeleton", "zombie"), JSON.convertValue(death.get("hostiles"), List.class));
        assertEquals(EventRows.row(shot, run).values().get("detail").asText(), death.get("detail").asText());
        JsonNode nowhere = incidents.getLast();
        assertTrue(nowhere.get("x").isNull() && nowhere.get("y").isNull() && nowhere.get("z").isNull(), nowhere.toString());
        assertEquals(60_000, nowhere.get("held_ms").asInt());
        assertEquals(List.of("skeleton"), query("SELECT hostiles[1] AS first FROM force.incident WHERE run = {run:String} AND kind = 'death'",
                Map.of("run", run)).stream().map(r -> r.get("first").asText()).toList(), "an array the store indexes");

        List<JsonNode> statuses = query("SELECT * FROM force.status WHERE run = {run:String} ORDER BY ts", Map.of("run", run));
        assertEquals(2, statuses.size(), statuses.toString());
        JsonNode full = statuses.getFirst();
        assertEquals(17.5, full.get("health").asDouble());
        assertEquals(18, full.get("food").asInt());
        assertEquals(2, full.get("deaths").asInt());
        assertEquals("stone_sword", full.get("weapon").asText());
        assertEquals(1, full.get("blocks_known").asInt());
        assertEquals(kit.counts(), JSON.convertValue(full.get("kit"), new com.fasterxml.jackson.core.type.TypeReference<Map<String, Integer>>() { }));
        assertEquals(Map.of("cobblestone", 12, "logs", 3), JSON.convertValue(full.get("carried"), new com.fasterxml.jackson.core.type.TypeReference<Map<String, Integer>>() { }));
        JsonNode bare = statuses.getLast();
        assertTrue(bare.get("health").isNull() && bare.get("food").isNull() && bare.get("deaths").isNull(), bare.toString());
        assertEquals("{}", bare.get("kit").toString());
        assertEquals(List.of(5, 0), query("SELECT kit['arrows'] AS arrows FROM force.status WHERE run = {run:String} ORDER BY ts", Map.of("run", run))
                .stream().map(r -> r.get("arrows").asInt()).toList(), "a map the store indexes, 0 for a key it hasn't");
    }

    /** An act goes in at its cell, its detail JSON; blocks-an-hour counts a soldier's digs and placings by the hour, and nothing else. */
    @Test
    void anActGoesInAndBlocksAnHourCountsIt() throws Exception {
        String run = "it-" + UUID.randomUUID();
        String dana = "Dana-" + run;
        long now = Math.max(System.currentTimeMillis(), System.currentTimeMillis() / 3_600_000 * 3_600_000 + 3_000); // all four in one clock hour
        Act.Note dug = EventRowsTest.DUG.note();
        Act.Note placed = new Act.Note(Act.Kind.PLACE, "dirt", "", "", 1, Optional.of(new Position(4, 70, -1)), "route step", Map.of("why", "to (0, 70, 0)"));
        Act.Note struck = new Act.Note(Act.Kind.ATTACK, "", "stone_sword", "zombie", 1, Optional.of(new Position(1.5, 64, -2.5)), "none", Map.of());
        try (ClickHouseSink sink = sink(run, 7)) {
            sink.accept(new Act(at(EventRowsTest.DUG.stamp(), now - 2_000, dana), dug));
            sink.accept(new Act(at(EventRowsTest.DUG.stamp(), now - 1_000, dana), dug));
            sink.accept(new Act(at(EventRowsTest.DUG.stamp(), now - 500, dana), placed));
            sink.accept(new Act(at(EventRowsTest.DUG.stamp(), now, dana), struck));
            assertInstanceOf(StoreHealth.Landed.class, sink.flush());
            assertEquals(0, sink.lost());
        }
        List<JsonNode> back = query("SELECT * FROM force.act WHERE run = {run:String} ORDER BY ts", Map.of("run", run));
        assertEquals(4, back.size(), back.toString());
        JsonNode r = back.getFirst();
        assertEquals(dana, r.get("unit").asText());
        assertEquals("S-7", r.get("order_id").asText());
        assertEquals("dig", r.get("kind").asText());
        assertEquals("stone", r.get("item").asText());
        assertEquals("stone_pickaxe", r.get("tool").asText());
        assertEquals(1, r.get("count").asInt());
        assertEquals(-27.0, r.get("x").asDouble());
        assertEquals("MINER", r.get("routine").asText());
        assertEquals(EventRows.row(EventRowsTest.DUG, run).values().get("detail").asText(), r.get("detail").asText());
        assertEquals("zombie", back.getLast().get("target").asText());

        Path queries = Path.of("..", "tools", "ops", "telemetry");
        List<JsonNode> hours = query(Files.readString(queries.resolve("blocks-an-hour.sql")), Map.of("hours", "1")).stream()
                .filter(h -> h.get("unit").asText().equals(dana)).toList();
        assertEquals(1, hours.size(), "the four within one clock hour: " + hours);
        assertEquals(2, hours.getFirst().get("dug").asInt(), hours.toString());
        assertEquals(1, hours.getFirst().get("placed").asInt(), "the blow is no block: " + hours);
        assertEquals("MINER", hours.getFirst().get("mostly").asText(), hours.toString());
        List<JsonNode> hers = query(Files.readString(queries.resolve("soldier-acts.sql")), Map.of("run", run, "unit", dana));
        assertEquals(List.of("dig stone 2", "attack  1", "place dirt 1"), hers.stream().map(h -> h.get("kind").asText() + " " + h.get("item").asText()
                + " " + h.get("acts").asInt()).toList(), "by kind, item and routine, the most first: " + hers);
        assertEquals("stone_pickaxe", hers.getFirst().get("tools").get(0).asText());
        List<JsonNode> cell = query(Files.readString(queries.resolve("cell-acts.sql")), Map.of("x", "-27", "y", "24", "z", "-23", "hours", "1")).stream()
                .filter(c -> c.get("unit").asText().equals(dana)).toList();
        assertEquals(List.of("dig", "dig"), cell.stream().map(c -> c.get("kind").asText()).toList(), "every act at the cell, oldest first: " + cell);
        List<JsonNode> rates = query(Files.readString(queries.resolve("table-rates.sql")), Map.of("run", run, "hours", "1"));
        assertEquals(List.of("act 4 4.0"), rates.stream().map(t -> t.get("table_name").asText() + " " + t.get("rows").asInt() + " "
                + t.get("per_minute").asDouble()).toList(), "only the table written, four in under a minute: " + rates);
    }

    /**
     * A prediction goes in a row; pace sums a kind's - how many, the quartiles of what each took a unit planned, the rate
     * over all of them against the simulation's - leaving out one planned at nothing; table-rates names the table.
     */
    @Test
    void aPredictionGoesInAndPaceSumsItsKind() throws Exception {
        String run = "it-" + UUID.randomUUID();
        String kind = "route-" + run; // pace reads every run's: a kind of this run's alone
        long now = System.currentTimeMillis();
        Stamp s = EventRowsTest.WALKED.stamp();
        try (ClickHouseSink sink = sink(run, 7)) {
            int i = 0;
            for (double[] walked : List.of(new double[]{10, 50}, new double[]{20, 100}, new double[]{10, 80}, new double[]{4, 20}, new double[]{0, 30})) {
                sink.accept(new Prediction(at(s, now - 1_000 + i++, "Erin-" + run), new Prediction.Note(kind, walked[0], walked[1], 4.9)));
            }
            assertInstanceOf(StoreHealth.Landed.class, sink.flush());
            assertEquals(0, sink.lost());
        }
        List<JsonNode> back = query("SELECT * FROM force.prediction WHERE run = {run:String} ORDER BY ts", Map.of("run", run));
        assertEquals(5, back.size(), back.toString());
        JsonNode r = back.getFirst();
        assertEquals("Erin-" + run, r.get("unit").asText());
        assertEquals("S-7", r.get("order_id").asText());
        assertEquals(kind, r.get("kind").asText());
        assertEquals(10.0, r.get("planned").asDouble());
        assertEquals(50.0, r.get("took").asDouble());
        assertEquals(4.9, r.get("baseline").asDouble());
        assertEquals("{}", r.get("detail").asText(), "no detail: the column's default");

        Path queries = Path.of("..", "tools", "ops", "telemetry");
        List<JsonNode> pace = query(Files.readString(queries.resolve("pace.sql")), Map.of("hours", "1")).stream()
                .filter(p -> p.get("kind").asText().equals(kind)).toList();
        assertEquals(1, pace.size(), pace.toString());
        JsonNode p = pace.getFirst();
        assertEquals(List.of(4.0, 5.0, 5.0, 8.0, 5.68, 4.9, 4.9, 1.16, 44.0, 250.0), List.of(p.get("n").asDouble(), p.get("q1").asDouble(),
                p.get("median").asDouble(), p.get("q3").asDouble(), p.get("rate").asDouble(), p.get("simulation_min").asDouble(),
                p.get("simulation_max").asDouble(), p.get("times_off").asDouble(), p.get("sum_planned").asDouble(), p.get("sum_taken").asDouble()),
                "the one planned at nothing left out: " + p);
        List<JsonNode> rates = query(Files.readString(queries.resolve("table-rates.sql")), Map.of("run", run, "hours", "1"));
        assertEquals(List.of("prediction 5"), rates.stream().map(t -> t.get("table_name").asText() + " " + t.get("rows").asInt()).toList(), rates.toString());
    }

    /**
     * A kind whose simulation rate changed in the window - two builds - is set against each row's own: times off is what
     * it took over what each row's rate said it would take, never the rate over one baseline or their mean.
     */
    @Test
    void paceWeighsEachRowByItsOwnBaseline() throws Exception {
        String run = "it-" + UUID.randomUUID();
        String kind = "route-" + run;
        long now = System.currentTimeMillis();
        Stamp s = EventRowsTest.WALKED.stamp();
        try (ClickHouseSink sink = sink(run, 7)) {
            sink.accept(new Prediction(at(s, now - 1_000, "Erin-" + run), new Prediction.Note(kind, 10, 98, 4.9)));
            sink.accept(new Prediction(at(s, now - 999, "Erin-" + run), new Prediction.Note(kind, 30, 288, 6.0)));
            assertInstanceOf(StoreHealth.Landed.class, sink.flush());
            assertEquals(0, sink.lost());
        }
        List<JsonNode> pace = query(Files.readString(Path.of("..", "tools", "ops", "telemetry").resolve("pace.sql")), Map.of("hours", "1")).stream()
                .filter(p -> p.get("kind").asText().equals(kind)).toList();
        assertEquals(1, pace.size(), pace.toString());
        JsonNode p = pace.getFirst();
        // 386 taken over 10 x 4.9 + 30 x 6.0 = 229: 1.69, the rows 2 and 1.6 off their own. The mean of the rows' 1.8,
        // the steps' 68 over 40 planned 1.7, the rate 9.65 over the mean baseline 1.77, over 4.9 1.97, over 6.0 1.61
        assertEquals(List.of(2.0, 9.65, 4.9, 6.0, 1.69), List.of(p.get("n").asDouble(), p.get("rate").asDouble(),
                p.get("simulation_min").asDouble(), p.get("simulation_max").asDouble(), p.get("times_off").asDouble()), p.toString());
    }

    /** A death and its five minutes before, out of the store: its SITREPs, its spans, what it did and what befell it, oldest first, the death last. */
    @Test
    void theFiveMinutesBeforeADeathAreItsRowsOldestFirst() throws Exception {
        String run = "it-" + UUID.randomUUID();
        String bob = "Bob-" + run;
        long died = System.currentTimeMillis() - 1_000;
        Stamp s = EventRowsTest.SHOT.stamp();
        Activity a = EventRowsTest.MINING;
        try (ClickHouseSink sink = sink(run, 7)) {
            sink.accept(status(s, died - 6 * 60_000, bob, Optional.empty())); // before the five minutes: not read
            sink.accept(status(s, died - 4 * 60_000, bob, Optional.empty()));
            sink.accept(status(s, died - 60_000, bob, Optional.of(new Condition(6, 12, 0, Optional.empty()))));
            sink.accept(new Activity(at(s, died - 30_000, bob), a.kind(), a.activity(), died - 90_000, died - 90_000, Activity.EndedBy.CHANGE, "fighting",
                    false, a.report(), a.orderKind(), a.hands(), a.at(), Map.of()));
            sink.accept(new Act(at(s, died - 20_000, bob), EventRowsTest.DUG.note()));
            sink.accept(new Incident(at(s, died - 10_000, bob), new Incident.Note(Incident.Kind.CONTACT, "hurt unseen", "", Optional.empty(),
                    OptionalDouble.of(4), List.of("skeleton"), 0, Map.of())));
            sink.accept(new Incident(at(s, died, bob), EventRowsTest.SHOT.note()));
            // The span open at the death, closed at its time: the same ts as the incident, and read before it.
            sink.accept(new Activity(at(s, died, bob), a.kind(), "fighting", died - 30_000, died - 30_000, Activity.EndedBy.DEATH, "", false,
                    a.report(), a.orderKind(), a.hands(), a.at(), Map.of()));
            // A death heard after the tick closed its span: the marker is at that span's end, a tick after the death.
            sink.accept(new Activity(at(s, died + 50, bob), a.kind(), "fighting", died - 30_000, died + 50, Activity.EndedBy.DEATH, "", false,
                    a.report(), a.orderKind(), a.hands(), a.at(), Map.of()));
            sink.accept(status(s, died + 500, bob, Optional.empty())); // after the death, though within the second: not read
            sink.accept(status(s, died + 60_000, "Carl-" + run, Optional.empty())); // another soldier's: not read
            assertInstanceOf(StoreHealth.Landed.class, sink.flush());
            assertEquals(0, sink.lost());
        }
        Path queries = Path.of("..", "tools", "ops", "telemetry");
        List<JsonNode> before = query(Files.readString(queries.resolve("death-before.sql")), Map.of("hours", "1")).stream()
                .filter(r -> r.get("unit").asText().equals(bob)).toList();
        assertEquals(List.of("status", "status", "activity", "act dig", "incident contact", "activity death", "activity death", "incident death"),
                before.stream().map(r -> r.get("source").asText()).toList(), "the death last, its span at the same ts before it: " + before);
        assertEquals(240.0, before.getFirst().get("s_before").asDouble());
        assertEquals("death.attack.arrow", before.getFirst().get("key").asText());
        assertTrue(before.getFirst().get("said").asText().contains("health ?"), "a health not known said so: " + before.getFirst());
        assertTrue(before.get(1).get("said").asText().contains("health 6"), before.get(1).toString());
        assertEquals("stone with stone_pickaxe at (-27, 24, -23) - MINER", before.get(3).get("said").asText());
        List<JsonNode> deaths = query(Files.readString(queries.resolve("deaths.sql")), Map.of("run", run));
        assertEquals(1, deaths.size(), deaths.toString());
        assertEquals("entity.minecraft.skeleton", deaths.getFirst().get("killer").asText());
        assertEquals(4.0, deaths.getFirst().get("fell").asDouble());
        for (String q : List.of("alerts", "unknown-blocks", "disconnects", "faults")) {
            assertEquals(List.of(), query(Files.readString(queries.resolve(q + ".sql")), Map.of("run", run)), q + " runs, and finds none");
        }
        assertEquals(2, query(Files.readString(queries.resolve("soldier-incidents.sql")), Map.of("run", run, "unit", bob)).size());
        assertEquals(4, query(Files.readString(queries.resolve("soldier-status.sql")), Map.of("unit", bob, "minutes", "10")).size(), "the four in ten minutes, the one after the death too");
    }

    /** {@code unit}'s span of {@code kind} {@code activity} from {@code from} to {@code ts}, of the spell {@code started}, its detail the unit it stood for. */
    private static Activity span(long ts, String unit, Activity.Kind kind, String activity, long started, long from, Activity.EndedBy by, String next,
                                 String hands, String stoodFor) {
        Activity a = EventRowsTest.MINING;
        return new Activity(at(a.stamp(), ts, unit), kind, activity, started, from, by, next, false, a.report(), a.orderKind(), hands, a.at(),
                kind == Activity.Kind.STILL ? Map.of("unit", stoodFor) : Map.of());
    }

    /**
     * Spells stood still and recovering, and the orders before them: idle sums each soldier's seconds under orders, without
     * work and on no task; idle-before finds the tasking and the squad's order before a spell by ASOF join - and none for a
     * soldier given none - with what became of that tasking; stuck lists all but without work, and recovering, the longest first.
     */
    @Test
    void idleIdleBeforeAndStuckReadTheSpellsStoodStill() throws Exception {
        String run = "it-" + UUID.randomUUID();
        String ann = "Ann-" + run, ben = "Ben-" + run, cy = "Cy-" + run, squad = "Sq-" + run;
        long now = System.currentTimeMillis() - 1_000;
        Activity.EndedBy segment = Activity.EndedBy.SEGMENT, change = Activity.EndedBy.CHANGE;
        try (ClickHouseSink sink = sink(run, 7)) {
            sink.accept(order(now - 300_000, squad, "T-1", OrderEvent.Event.ISSUED, OrderEvent.Level.TASK, "OP-1", "", 0));
            sink.accept(order(now - 250_000, squad, "F-1", OrderEvent.Event.ISSUED, OrderEvent.Level.FRAGO, "T-1", "", 0));
            sink.accept(order(now - 200_000, ann, "S-1", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "F-1", "", 0));
            sink.accept(order(now - 100_000, ann, "S-1", OrderEvent.Event.STALLED, OrderEvent.Level.TASKING, "", "", 100_000));
            sink.accept(order(now - 50_000, ann, "S-2", OrderEvent.Event.ISSUED, OrderEvent.Level.TASKING, "F-1", "", 0)); // after the spell began
            sink.accept(order(now - 40_000, ann, "S-1", OrderEvent.Event.TAKEN_OFF, OrderEvent.Level.TASKING, "", "stalled", 160_000));
            // Ann: under orders from 130 s ago, read 10 s later; to her work 30 s ago; moving again 10 s ago.
            sink.accept(span(now - 60_000, ann, Activity.Kind.STILL, "under orders", now - 130_000, now - 120_000, segment, "", "", squad + "/2"));
            sink.accept(span(now - 30_000, ann, Activity.Kind.STILL, "under orders", now - 130_000, now - 60_000, change, "at work", "", squad + "/2"));
            sink.accept(span(now - 10_000, ann, Activity.Kind.STILL, "at work", now - 130_000, now - 30_000, change, "ended", "miner", squad + "/2"));
            // Ben: without work from 80 s ago, still going; no tasking, his squad given nothing.
            sink.accept(span(now - 5_000, ben, Activity.Kind.STILL, "without work", now - 80_000, now - 70_000, segment, "", "", "Other-" + run));
            // Cy: recovering 80 s, and 65 s an hour's part before, still going; in contact 30 s, under the stuck's minute; then on no task.
            sink.accept(span(now - 235_000, cy, Activity.Kind.TASK, "recovering", now - 300_000, now - 300_000, segment, "", "", ""));
            sink.accept(span(now - 40_000, cy, Activity.Kind.TASK, "recovering", now - 100_000, now - 100_000, segment, "", "", ""));
            sink.accept(span(now - 20_000, cy, Activity.Kind.TASK, "recovering", now - 100_000, now - 40_000, change, "no task", "", ""));
            sink.accept(span(now, cy, Activity.Kind.TASK, "no task", now - 20_000, now - 20_000, segment, "", "", ""));
            sink.accept(span(now - 5_000, cy, Activity.Kind.STILL, "in contact", now - 35_000, now - 25_000, change, "ended", "", squad + "/1"));
            assertInstanceOf(StoreHealth.Landed.class, sink.flush());
            assertEquals(0, sink.lost());
        }
        Path queries = Path.of("..", "tools", "ops", "telemetry");
        List<JsonNode> idle = query(Files.readString(queries.resolve("idle.sql")), Map.of("hours", "1")).stream()
                .filter(r -> r.get("unit").asText().endsWith(run)).toList();
        assertEquals(List.of(ann + " 90 0 0 1", ben + " 0 65 0 1", cy + " 0 0 20 0"), idle.stream().map(r -> r.get("unit").asText() + " "
                + r.get("under_orders_s").asInt() + " " + r.get("without_work_s").asInt() + " " + r.get("no_task_s").asInt() + " "
                + r.get("spells").asInt()).toList(), "the most idle first, no task beside: " + idle);

        List<JsonNode> before = query(Files.readString(queries.resolve("idle-before.sql")), Map.of("hours", "1", "seconds", "60", "unit", "", "run", "")).stream()
                .filter(r -> r.get("unit").asText().endsWith(run)).toList();
        assertEquals(List.of(ann, ben), before.stream().map(r -> r.get("unit").asText()).toList(), "each spell idle a minute, oldest first: " + before);
        JsonNode hers = before.getFirst();
        assertEquals(100, hers.get("seconds").asInt(), "from its true start to its last idle span's end: " + hers);
        assertEquals(List.of("under orders"), JSON.convertValue(hers.get("whose"), List.class));
        assertEquals("S-1", hers.get("tasking").asText(), "the tasking before it, not the one after: " + hers);
        assertEquals("Alpha", hers.get("given_by").asText());
        assertEquals(70, hers.get("tasking_s_before").asInt());
        assertEquals(List.of("stalled", "taken_off: stalled"), JSON.convertValue(hers.get("tasking_since"), List.class));
        assertEquals("F-1", hers.get("squad_order").asText(), "the squad's last order before it: " + hers);
        assertEquals("frago", hers.get("squad_level").asText());
        assertEquals(120, hers.get("squad_order_s_before").asInt());
        JsonNode his = before.getLast();
        assertEquals(75, his.get("seconds").asInt());
        assertTrue(his.get("going").asBoolean(), his.toString());
        assertEquals("", his.get("tasking").asText(), "no tasking before it: " + his);
        assertTrue(his.get("tasking_s_before").isNull() && his.get("squad_order_s_before").isNull(), his.toString());
        assertEquals("", his.get("squad_order").asText());
        assertEquals(List.of(ann), query(Files.readString(queries.resolve("idle-before.sql")), Map.of("hours", "1", "seconds", "60", "unit", ann, "run", run))
                .stream().map(r -> r.get("unit").asText()).toList(), "one soldier's");
        assertEquals(List.of(), query(Files.readString(queries.resolve("idle-before.sql")), Map.of("hours", "1", "seconds", "101", "unit", ann, "run", run)));
        assertEquals(List.of(), query(Files.readString(queries.resolve("idle-before.sql")), Map.of("hours", "1", "seconds", "60", "unit", ann, "run", "other-" + run)),
                "another run's: none");
        assertEquals(List.of(), query(Files.readString(queries.resolve("stuck.sql")), Map.of("hours", "1", "seconds", "60", "unit", cy, "run", "other-" + run)),
                "another run's: none");

        List<JsonNode> stuck = query(Files.readString(queries.resolve("stuck.sql")), Map.of("hours", "1", "seconds", "60", "unit", "", "run", "")).stream()
                .filter(r -> r.get("unit").asText().endsWith(run)).toList();
        assertEquals(List.of(ann + " 120 [still: at work, still: under orders] false 120", cy + " 80 [task: recovering] false 145",
                cy + " 65 [task: recovering] true 145"), stuck.stream().map(r -> r.get("unit").asText() + " " + r.get("seconds").asInt() + " "
                + JSON.convertValue(r.get("kinds"), List.class) + " " + r.get("going").asBoolean() + " " + r.get("unit_total_s").asInt()).toList(),
                "all but without work, and recovering, a minute or more, the longest first: " + stuck);
        assertEquals(List.of("miner"), JSON.convertValue(stuck.getFirst().get("hands"), List.class));
        assertEquals("(-26.5, 24, -22.5)", stuck.getFirst().get("began_at").asText());
        assertEquals(List.of(cy, cy), query(Files.readString(queries.resolve("stuck.sql")), Map.of("hours", "1", "seconds", "60", "unit", cy, "run", run))
                .stream().map(r -> r.get("unit").asText()).toList(), "one soldier's");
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

    /** {@code routine}'s spell with the hands since {@code since}, from (0, 64, 0) out to (30, 64, 40): {@code walked} for {@code moved}, {@code used} used up. */
    private static ErrandLedger.Errand errand(String routine, long since, double walked, int moved, Map<String, Integer> used) {
        return new ErrandLedger.Errand("Kate", routine, ErrandLedger.FREE, since, new Position(0, 64, 0), new Position(30, 64, 40), new Position(1.5, 64, -2.5),
                walked, moved, Map.of("cobblestone", -moved), used, false, ErrandLedger.unpaid(walked, moved), Optional.empty());
    }

    /** Spells with the hands go in as rows of kind hands; errands sums them by routine, what was used up a map, and unpaid names the one that didn't pay. */
    @Test
    void handsSpellsGoInAndErrandsAndUnpaidReadThem() throws Exception {
        String run = "it-" + UUID.randomUUID();
        String kate = "Kate-" + run, routine = "ERRAND-" + run;
        long now = System.currentTimeMillis();
        SoldierStatus moving = new SoldierStatus(kate, new Position(1.5, 64, -2.5), new Order.Idle(), new Report.Moving(), Optional.empty());
        try (ClickHouseSink sink = sink(run, 7)) {
            SoldierState state = new SoldierState(kate, "Alpha");
            ForceJournal journal = new ForceJournal(sink, Optional::empty);
            state.observe(journal, now - 90_000, moving, Optional.empty(), List.of()); // the spells begin under this state
            state.hands(journal, now - 60_000, errand(routine, now - 90_000, 50, 1, Map.of("bread", 1)), moving);
            state.hands(journal, now, errand(routine, now - 30_000, 30, 79, Map.of("bread", 2, "log", 3)), moving);
            assertInstanceOf(StoreHealth.Landed.class, sink.flush());
            assertEquals(0, sink.lost());
        }
        List<JsonNode> back = query("SELECT * FROM force.activity WHERE run = {run:String} ORDER BY ts", Map.of("run", run));
        assertEquals(List.of("hands", "hands"), back.stream().map(r -> r.get("kind").asText()).toList(), back.toString());
        assertEquals(30_000, back.getFirst().get("held_ms").asInt(), "the spell's length");

        Path queries = Path.of("..", "tools", "ops", "telemetry");
        List<JsonNode> errands = query(Files.readString(queries.resolve("errands.sql")), Map.of("hours", "1")).stream()
                .filter(e -> e.get("routine").asText().equals(routine.toLowerCase(java.util.Locale.ROOT))).toList();
        assertEquals(1, errands.size(), errands.toString());
        JsonNode e = errands.getFirst();
        assertEquals(2, e.get("spells").asInt());
        assertEquals(40, e.get("blocks_a_spell").asInt());
        assertEquals(40.0, e.get("items_a_spell").asDouble());
        assertEquals(1, e.get("unpaid").asInt());
        assertEquals(1.0, e.get("blocks_an_item").asDouble(), "80 blocks for 80 items");
        assertEquals(List.of("bread 3", "log 3"), e.get("used").properties().stream().map(i -> i.getKey() + " " + i.getValue().asInt()).toList(),
                "used up, summed by item: " + e);

        List<JsonNode> unpaid = query(Files.readString(queries.resolve("unpaid.sql")), Map.of("hours", "1")).stream()
                .filter(u -> u.get("unit").asText().equals(kate)).toList();
        assertEquals(1, unpaid.size(), unpaid.toString());
        JsonNode u = unpaid.getFirst();
        assertEquals(1, u.get("trips").asInt());
        assertEquals(50, u.get("blocks_a_trip").asInt());
        assertEquals("[0,64,0]", u.get("last_from").asText());
        assertEquals("[30,64,40]", u.get("last_farthest").asText());
        assertEquals(50, u.get("last_out").asInt());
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
            String created = created("activity");
            String counted = created("orders_received");
            List<String> after = parts();
            long mutationsAfter = mutations();
            try (ClickHouseSink back = sink(run, 7)) {
                assertInstanceOf(StoreHealth.Landed.class, back.flush());
            }
            assertTrue(created.contains("toIntervalDay(3)") || created.contains("INTERVAL 3 DAY"), created);
            assertTrue(counted.contains("TTL minute + toIntervalDay(3)") || counted.contains("TTL minute + INTERVAL 3 DAY"), counted);
            assertTrue(created("orders_received").contains("toIntervalDay(7)"), "and back");
            assertEquals(mutations, mutationsAfter, "no mutation");
            assertEquals(before, after, "the parts as they were");
        } finally {
            query("SYSTEM START MERGES force.activity", Map.of());
        }
    }

    private String created(String table) throws IOException, InterruptedException {
        return query("SELECT create_table_query AS q FROM system.tables WHERE database = 'force' AND name = {t:String}", Map.of("t", table))
                .getFirst().get("q").asText();
    }

    private long mutations() throws IOException, InterruptedException {
        return query("SELECT count() AS n FROM system.mutations WHERE database = 'force' AND table = 'activity'", Map.of())
                .getFirst().get("n").asLong();
    }
}
