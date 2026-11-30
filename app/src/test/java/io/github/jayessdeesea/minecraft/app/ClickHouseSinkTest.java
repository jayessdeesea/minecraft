package io.github.jayessdeesea.minecraft.app;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.jayessdeesea.minecraft.command.telemetry.Activity;
import io.github.jayessdeesea.minecraft.command.telemetry.EventSink;
import io.github.jayessdeesea.minecraft.command.telemetry.ForceEvent;
import io.github.jayessdeesea.minecraft.command.telemetry.Stamp;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The garrison's sink against a loopback server that answers as ClickHouse's HTTP interface does. */
class ClickHouseSinkTest {

    /** A request as the server read it: the query string's parameters decoded, and the body. */
    record Request(String method, Map<String, String> params, String user, String key, String body) {

        /** The statement run: the URL's query, or else the body. */
        String statement() {
            return params.getOrDefault("query", body);
        }

        boolean inserts() {
            return statement().startsWith("INSERT INTO activity");
        }
    }

    /** An answer: a status and a body. */
    record Answer(int status, String body) {
        static final Answer OK = new Answer(200, "");
    }

    /** A loopback server recording each request, answering each by {@code answer}, a thread a request. */
    static final class Store implements AutoCloseable {
        final List<Request> requests = Collections.synchronizedList(new ArrayList<>());
        /** The requests answered 200: what the store took. */
        final List<Request> taken = Collections.synchronizedList(new ArrayList<>());
        volatile Function<Request, Answer> answer;
        final HttpServer server;
        final ExecutorService threads = Executors.newCachedThreadPool();

        Store(Function<Request, Answer> answer) throws IOException {
            this.answer = answer;
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/", this::serve);
            server.setExecutor(threads);
            server.start();
        }

        private void serve(HttpExchange exchange) throws IOException {
            Map<String, String> params = new LinkedHashMap<>();
            String query = exchange.getRequestURI().getRawQuery();
            if (query != null) {
                for (String pair : query.split("&")) {
                    int eq = pair.indexOf('=');
                    params.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8), URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
                }
            }
            Request request = new Request(exchange.getRequestMethod(), params, exchange.getRequestHeaders().getFirst("X-ClickHouse-User"),
                    exchange.getRequestHeaders().getFirst("X-ClickHouse-Key"), new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            requests.add(request);
            Answer a = answer.apply(request);
            if (a.status() == 200) {
                taken.add(request);
            }
            byte[] body = a.body().getBytes(StandardCharsets.UTF_8);
            try {
                exchange.sendResponseHeaders(a.status(), body.length == 0 ? -1 : body.length);
                if (body.length > 0) {
                    exchange.getResponseBody().write(body);
                }
            } catch (IOException gone) {
                // the client gave up on it - a timeout or a close
            }
            exchange.close();
        }

        URI url() {
            return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        }

        List<String> statements() {
            return List.copyOf(requests).stream().map(Request::statement).toList();
        }

        long inserts() {
            return List.copyOf(requests).stream().filter(Request::inserts).count();
        }

        @Override
        public void close() {
            server.stop(0);
            threads.shutdownNow();
        }
    }

    private static final List<SchemaFiles.File> SCHEMA = List.of(
            SchemaFiles.File.of("V001__database.sql", "CREATE DATABASE IF NOT EXISTS force"),
            SchemaFiles.File.of("V002__schema_version.sql", "CREATE TABLE IF NOT EXISTS force.schema_version (version UInt32)"),
            SchemaFiles.File.of("V003__activity.sql", "CREATE TABLE IF NOT EXISTS force.activity (ts DateTime64(3,'UTC'))"));

    private static final String CREATED = "CREATE TABLE force.activity (`ts` DateTime64(3, 'UTC')) ENGINE = MergeTree ORDER BY ts "
            + "TTL toDateTime(ts) + toIntervalDay(7) SETTINGS ttl_only_drop_parts = 1";

    /** A store whose schema is all applied at seven days: it answers the applier's reads so, and takes the rest. */
    static Answer applied(Request request) {
        String statement = request.statement();
        if (statement.startsWith("SELECT count() FROM system.tables")) {
            return new Answer(200, "1\n");
        } else if (statement.startsWith("SELECT version FROM")) {
            return new Answer(200, "1\n2\n3\n");
        } else if (statement.contains("create_table_query")) {
            return new Answer(200, "{\"name\":\"activity\",\"create_table_query\":\"" + CREATED + "\"}\n");
        }
        return Answer.OK;
    }

    /** As {@link #applied}, refusing every insert as a store out of memory does. */
    static Answer refusing(Request request) {
        return request.inserts() ? new Answer(500, "Code: 241. DB::Exception: Memory limit (total) exceeded: would use 1.2 GiB") : applied(request);
    }

    /** As {@link #applied}, holding {@code held} up for {@code millis} before it answers. */
    static Function<Request, Answer> holding(Predicate<Request> held, long millis, CountDownLatch arrived) {
        return request -> {
            if (held.test(request)) {
                arrived.countDown();
                try {
                    Thread.sleep(millis);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return applied(request);
        };
    }

    private final List<AutoCloseable> closing = new ArrayList<>();

    @AfterEach
    void close() throws Exception {
        for (AutoCloseable c : closing.reversed()) {
            c.close();
        }
    }

    private Store store(Function<Request, Answer> answer) throws IOException {
        Store store = new Store(answer);
        closing.add(store);
        return store;
    }

    private ClickHouseSink sink(Store store, int batchMax, int queueMax, Duration timeout, Duration closeWait, long flushMillis) {
        ClickHouseSink sink = new ClickHouseSink(new ClickHouseSink.Settings(store.url(), "force", "secret", "field801", 7,
                flushMillis, batchMax, queueMax, timeout, closeWait), SCHEMA, Clockwork.REAL);
        closing.add(sink);
        return sink;
    }

    private ClickHouseSink sink(Store store, int queueMax, Duration timeout) {
        return sink(store, 5_000, queueMax, timeout, Duration.ofSeconds(5), 5_000);
    }

    private static Activity at(long ts) {
        Activity a = EventRowsTest.MINING;
        Stamp s = a.stamp();
        return new Activity(new Stamp(ts, s.worldTick(), s.dayTick(), s.echelon(), s.unit(), s.squad(), s.orderId()), a.kind(), a.activity(),
                a.started(), a.from(), a.endedBy(), a.next(), a.returned(), a.report(), a.orderKind(), a.hands(), a.at(), a.detail());
    }

    @Test
    void aBatchIsOnePostATableOfItsRowsAsJsonEachRow() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        ClickHouseSink sink = sink(store, 100, Duration.ofSeconds(5));
        sink.accept(at(1_000));
        sink.accept(at(2_000));
        sink.flush();
        Request insert = store.requests.getLast();
        assertEquals("POST", insert.method());
        assertEquals(Map.of("database", "force", "query", "INSERT INTO activity FORMAT JSONEachRow", "date_time_input_format", "best_effort"),
                insert.params());
        assertEquals("force", insert.user());
        assertEquals("secret", insert.key());
        assertEquals(EventRows.row(at(1_000), "field801").values() + "\n" + EventRows.row(at(2_000), "field801").values() + "\n", insert.body());
        assertEquals(0, sink.lost());
    }

    @Test
    void theSchemaIsAppliedOnceARunBeforeItsFirstSend() throws IOException {
        // A new store: no schema_version table till its file has been run, and no version recorded.
        AtomicBoolean created = new AtomicBoolean();
        Store store = store(request -> {
            String statement = request.statement();
            created.compareAndSet(false, statement.startsWith("CREATE TABLE IF NOT EXISTS force.schema_version"));
            return statement.startsWith("SELECT count() FROM system.tables") ? new Answer(200, created.get() ? "1\n" : "0\n")
                    : statement.startsWith("SELECT version FROM") ? new Answer(200, "") : applied(request);
        });
        ClickHouseSink sink = sink(store, 100, Duration.ofSeconds(5));
        sink.accept(at(1_000));
        sink.flush();
        List<String> statements = store.statements();
        List<String> files = statements.stream().filter(s -> s.startsWith("CREATE")).toList();
        assertEquals(SCHEMA.stream().map(SchemaFiles.File::sql).toList(), files, "every file, in order");
        String versions = store.requests.stream().filter(r -> r.statement().startsWith("INSERT INTO force.schema_version"))
                .map(Request::body).reduce("", String::concat);
        for (SchemaFiles.File file : SCHEMA) {
            assertTrue(versions.contains("{\"version\":" + file.version() + ",\"name\":\"" + file.name() + "\"}"), file + " recorded: " + versions);
        }
        assertTrue(statements.getLast().startsWith("INSERT INTO activity"), "the rows after the schema: " + statements);
        int before = store.requests.size();
        sink.accept(at(2_000));
        sink.flush();
        assertEquals(List.of("INSERT INTO activity FORMAT JSONEachRow"), store.statements().subList(before, store.requests.size()), "once a run");
    }

    @Test
    void aTableKeptAnotherRetentionIsAlteredBeforeTheFirstSend() throws IOException {
        Store store = store(request -> request.statement().contains("create_table_query")
                ? new Answer(200, "{\"name\":\"activity\",\"create_table_query\":\"" + CREATED.replace("7", "30") + "\"}\n")
                : applied(request));
        ClickHouseSink sink = sink(store, 100, Duration.ofSeconds(5));
        sink.accept(at(1_000));
        sink.flush();
        assertTrue(store.statements().contains("ALTER TABLE force.activity MODIFY TTL toDateTime(ts) + INTERVAL 7 DAY SETTINGS materialize_ttl_after_modify = 0"),
                store.statements().toString());
    }

    @Test
    void aFailedSendLosesAndCountsItsBatchAndTheNextGoes() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        ClickHouseSink sink = sink(store, 100, Duration.ofSeconds(5));
        sink.flush(); // the schema read, nothing to send
        store.answer = ClickHouseSinkTest::refusing;
        sink.accept(at(1_000));
        sink.accept(at(2_000));
        RuntimeException failed = ((StoreHealth.Failed) sink.flush()).fault();
        assertEquals("the store refused: HTTP 500", failed.getMessage(), "the cause alone: what the store said is beneath it");
        assertTrue(failed.getCause().getMessage().contains("Memory limit"), failed.getCause().getMessage());
        assertEquals(2, sink.lost());
        store.answer = ClickHouseSinkTest::applied;
        sink.accept(at(3_000));
        sink.flush();
        assertEquals(EventRows.row(at(3_000), "field801").values() + "\n", store.requests.getLast().body(), "the next batch alone: the lost one isn't kept");
        assertEquals(2, sink.lost());
    }

    /** A table refused is that table's request failing: its rows lost, counted, and the tables after it still sent. */
    @Test
    void aTableRefusedLosesItsRowsAloneAndTheRestGo() throws IOException {
        Store store = store(r -> r.statement().startsWith("INSERT INTO order_event") ? new Answer(500, "Code: 395. DB::Exception: while pushing to view")
                : applied(r));
        ClickHouseSink sink = sink(store, 100, Duration.ofSeconds(5));
        sink.accept(at(1_000));
        sink.accept(EventRowsTest.STALLED);
        sink.accept(EventRowsTest.STALLED);
        sink.accept(EventRowsTest.DUG);
        RuntimeException failed = ((StoreHealth.Failed) sink.flush()).fault();
        assertEquals("the store refused: HTTP 500", failed.getMessage());
        assertEquals(List.of("INSERT INTO activity FORMAT JSONEachRow", "INSERT INTO act FORMAT JSONEachRow"), store.taken.stream()
                .map(Request::statement).filter(s -> s.startsWith("INSERT INTO a")).toList(), "the tables either side of the refused one");
        assertEquals(2, sink.lost(), "the refused table's two rows, and no other");
    }

    /** As the flusher runs it, guarded: a store failing the same way twice is one fault, its stack logged once. */
    @Test
    void aStoreFailingTheSameWayIsOneFaultHoweverOften() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        ClickHouseSink sink = sink(store, 100, Duration.ofSeconds(5));
        Runnable flushing = sink.flushing();
        flushing.run();
        store.answer = ClickHouseSinkTest::refusing;
        sink.accept(at(1_000));
        assertDoesNotThrow(flushing::run, "guarded: the next runs");
        sink.accept(at(2_000));
        sink.accept(at(3_000));
        assertDoesNotThrow(flushing::run);
        assertEquals(3, sink.lost());
        List<String> faults = sink.faults();
        assertEquals(1, faults.size(), "one fault, so its stack once: " + faults);
        assertTrue(faults.getFirst().startsWith("  fault: " + ClickHouseSink.FLUSH + " - IllegalStateException at ClickHouseSink.post:"), faults.getFirst());
        assertTrue(faults.getFirst().endsWith(" - the store refused: HTTP 500 x2"), faults.getFirst());
        assertEquals(List.of(), sink.faults(), "and the dawn review's asking clears it");
    }

    /** S1: a flush with nothing to send while the store refuses is no recovery: it asks nothing, and the fault stands. */
    @Test
    void anEmptyFlushWhileFailingIsNoRecovery() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        ClickHouseSink sink = sink(store, 100, Duration.ofSeconds(5));
        Runnable flushing = sink.flushing();
        failTwiceAroundAnEmptyFlush(store, sink, flushing);
    }

    /** S1's run: the schema applied, then a refusal, a flush with nothing to send, and a refusal again. */
    private static void failTwiceAroundAnEmptyFlush(Store store, ClickHouseSink sink, Runnable flushing) {
        flushing.run();
        store.answer = ClickHouseSinkTest::refusing;
        sink.accept(at(1_000));
        flushing.run();
        int asked = store.requests.size();
        flushing.run();
        assertEquals(asked, store.requests.size(), "the empty flush asks the store nothing");
        sink.accept(at(2_000));
        flushing.run();
        assertEquals(2, sink.faults.failures(ClickHouseSink.FLUSH), "one fault, two failures: the empty flush ended nothing");
        List<String> faults = sink.faults();
        assertEquals(1, faults.size(), faults.toString());
        assertTrue(faults.getFirst().endsWith(" x2"), faults.getFirst());
    }

    /** S2: the store failing another way is another fault, with its own stack. */
    @Test
    void aStoreFailingAnotherWayIsAnotherFault() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        ClickHouseSink sink = sink(store, 100, Duration.ofMillis(500));
        Runnable flushing = sink.flushing();
        flushing.run();
        store.answer = ClickHouseSinkTest::refusing;
        sink.accept(at(1_000));
        flushing.run();
        store.answer = holding(Request::inserts, 1_500, new CountDownLatch(1));
        sink.accept(at(2_000));
        flushing.run();
        List<String> faults = sink.faults();
        assertEquals(2, faults.size(), faults.toString());
        assertTrue(faults.stream().anyMatch(f -> f.contains("the store refused: HTTP 500")), faults.toString());
        assertTrue(faults.stream().anyMatch(f -> f.contains("the store didn't answer: ")), faults.toString());
    }

    /** S3: the schema failing is the flush failing, its batch lost; a later flush applies it, once, and that's recovery. */
    @Test
    void aSchemaThatFailsIsTriedAgainAndOnceItAppliesTheStoreIsBack() throws IOException {
        AtomicBoolean fixed = new AtomicBoolean();
        Store store = store(request -> {
            String statement = request.statement();
            if (statement.startsWith("CREATE TABLE IF NOT EXISTS force.activity")) {
                return fixed.get() ? Answer.OK : new Answer(500, "Code: 62. DB::Exception: Syntax error");
            }
            return statement.startsWith("SELECT version FROM") ? new Answer(200, "1\n2\n") : applied(request);
        });
        ClickHouseSink sink = sink(store, 100, Duration.ofSeconds(5));
        Runnable flushing = sink.flushing();
        sink.accept(at(1_000));
        flushing.run();
        assertEquals(1, sink.lost());
        assertEquals(1, sink.faults.failures(ClickHouseSink.FLUSH));
        fixed.set(true);
        flushing.run();
        assertEquals(0, sink.faults.failures(ClickHouseSink.FLUSH), "the schema landing is a send landing");
        int asked = store.requests.size();
        flushing.run();
        assertEquals(asked, store.requests.size(), "applied once: a third flush with nothing queued asks nothing");
    }

    /** S4: after S1, a send that lands ends the fault. */
    @Test
    void aSendThatLandsEndsTheFault() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        ClickHouseSink sink = sink(store, 100, Duration.ofSeconds(5));
        Runnable flushing = sink.flushing();
        failTwiceAroundAnEmptyFlush(store, sink, flushing);
        store.answer = ClickHouseSinkTest::applied;
        sink.accept(at(3_000));
        flushing.run();
        assertEquals(0, sink.faults.failures(ClickHouseSink.FLUSH));
    }

    /** A store that never answers: the first request of the run held, under a short timeout - its batch lost. */
    @Test
    void aStoreThatNeverAnswersTimesOutAndTheBatchIsLost() throws IOException {
        Store store = store(holding(r -> true, 1_500, new CountDownLatch(1)));
        ClickHouseSink sink = sink(store, 100, Duration.ofMillis(300));
        sink.accept(at(1_000));
        long started = System.nanoTime();
        RuntimeException failed = ((StoreHealth.Failed) sink.flush()).fault();
        assertTrue(failed.getMessage().startsWith("the store didn't answer: "), failed.getMessage());
        assertTrue(System.nanoTime() - started < 1_200_000_000L, "held no longer than its timeout");
        assertEquals(1, sink.lost());
    }

    @Test
    void aFullQueueDropsAndCountsWithoutBlocking() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        ClickHouseSink sink = sink(store, 2, Duration.ofSeconds(5));
        sink.accept(at(1_000));
        sink.accept(at(2_000));
        assertDoesNotThrow(() -> sink.accept(at(3_000)));
        assertEquals(1, sink.dropped());
        sink.flush();
        assertEquals(EventRows.row(at(1_000), "field801").values() + "\n" + EventRows.row(at(2_000), "field801").values() + "\n",
                store.requests.getLast().body());
    }

    /** Close, a send hung under way: it's cut off at the wait, and it and what's queued behind it are lost, counted. */
    @Test
    void closingCountsASendStillHungAndWhatsQueuedBehindItLost(TestReporter reporter) throws Exception {
        CountDownLatch arrived = new CountDownLatch(1);
        Store store = store(holding(Request::inserts, 10_000, arrived));
        ClickHouseSink sink = sink(store, 5_000, 100, Duration.ofSeconds(30), Duration.ofMillis(300), 20);
        sink.accept(at(1_000));
        sink.accept(at(2_000));
        sink.accept(at(3_000));
        sink.start();
        assertTrue(arrived.await(5, TimeUnit.SECONDS), "the periodic send under way");
        sink.accept(at(4_000));
        sink.accept(at(5_000));
        long started = System.nanoTime();
        sink.close();
        long millis = (System.nanoTime() - started) / 1_000_000;
        reporter.publishEntry("close with a send hung, ms", Long.toString(millis));
        assertTrue(millis < 2 * 300 + 500, "the wait, then the cut send's end, within twice the wait and slack: " + millis + " ms");
        assertEquals(5, sink.lost(), "the three cut off and the two behind them");
        assertEquals(List.of(), sink.faults(), "a send cut off by close is counted lost, not a fault");
    }

    /** A queue that runs {@code during} once, as the first offer is made, before or after the offer itself. */
    static final class ClosingQueue extends ArrayBlockingQueue<ForceEvent> {
        private final boolean before;
        volatile Runnable during = () -> {
        };

        ClosingQueue(boolean before) {
            super(100);
            this.before = before;
        }

        @Override
        public boolean offer(ForceEvent event) {
            Runnable once = during;
            during = () -> {
            };
            if (before) {
                once.run();
            }
            boolean offered = super.offer(event);
            if (!before) {
                once.run();
            }
            return offered;
        }
    }

    private ClickHouseSink sink(Store store, ClosingQueue queue) {
        ClickHouseSink sink = new ClickHouseSink(new ClickHouseSink.Settings(store.url(), "force", "secret", "field801", 7,
                5_000, 5_000, 100, Duration.ofSeconds(5), Duration.ofSeconds(5)), SCHEMA, Clockwork.REAL, queue);
        closing.add(sink);
        queue.during = sink::close;
        return sink;
    }

    /** C2: close completes between accept's check and its offer - the event is taken back and dropped, never stranded. */
    @Test
    void anEventOfferedAsCloseEndsIsDroppedNotStranded() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        ClosingQueue queue = new ClosingQueue(true);
        ClickHouseSink sink = sink(store, queue);
        sink.accept(at(1_000));
        assertEquals(1, sink.dropped());
        assertEquals(0, sink.lost());
        assertEquals(0, store.inserts());
        assertTrue(queue.isEmpty(), "nothing left in the queue uncounted");
    }

    /** C3: close completes between the offer and accept's second look - the last flush sent it, and nothing's counted. */
    @Test
    void anEventInTheQueueAsCloseBeginsIsSent() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        ClosingQueue queue = new ClosingQueue(false);
        ClickHouseSink sink = sink(store, queue);
        sink.accept(at(1_000));
        assertEquals(0, sink.dropped());
        assertEquals(0, sink.lost());
        assertEquals(1, store.inserts());
    }

    /** C7: offered from another thread while it closes, every event is stored, lost or dropped - each counted once. */
    @Test
    void everyEventOfferedWhileClosingIsCountedOnce() throws Exception {
        Store store = store(ClickHouseSinkTest::applied);
        ClickHouseSink sink = sink(store, 500, 20_000, Duration.ofSeconds(5), Duration.ofSeconds(5), 10);
        sink.start();
        CountDownLatch halfway = new CountDownLatch(1);
        Thread ticks = new Thread(() -> {
            for (int i = 0; i < 10_000; i++) {
                sink.accept(at(i));
                if (i == 5_000) {
                    halfway.countDown();
                }
            }
        });
        ticks.start();
        assertTrue(halfway.await(10, TimeUnit.SECONDS));
        sink.close();
        ticks.join();
        long stored = List.copyOf(store.requests).stream().filter(Request::inserts).mapToLong(r -> r.body().lines().count()).sum();
        assertEquals(10_000, stored + sink.lost() + sink.dropped(), "stored " + stored + ", lost " + sink.lost() + ", dropped " + sink.dropped());
    }

    /** Close, nothing queued but a send under way: it's waited for, not cut off. */
    @Test
    void closingWaitsForTheSendUnderWay() throws Exception {
        CountDownLatch arrived = new CountDownLatch(1);
        Store store = store(holding(Request::inserts, 300, arrived));
        ClickHouseSink sink = sink(store, 5_000, 100, Duration.ofSeconds(30), Duration.ofSeconds(5), 20);
        sink.accept(at(1_000));
        sink.accept(at(2_000));
        sink.start();
        assertTrue(arrived.await(5, TimeUnit.SECONDS), "the periodic send under way");
        sink.close();
        assertEquals(0, sink.lost());
        assertEquals(1, store.inserts(), "sent whole, once");
    }

    /** Close, more than a batch queued and the store refusing: the batch refused and everything behind it lost, counted. */
    @Test
    void closingCountsEverythingNotSentWhenTheStoreRefuses() throws IOException {
        Store store = store(ClickHouseSinkTest::refusing);
        ClickHouseSink sink = sink(store, 2, 100, Duration.ofSeconds(5), Duration.ofSeconds(5), 5_000);
        for (int i = 1; i <= 5; i++) {
            sink.accept(at(i * 1_000));
        }
        sink.close();
        assertEquals(5, sink.lost(), "two refused, three never sent");
    }

    /** An event offered once the sink is closed is never sent: dropped, and counted so. */
    @Test
    void anEventAfterCloseIsDropped() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        ClickHouseSink sink = sink(store, 100, Duration.ofSeconds(5));
        sink.close();
        sink.accept(at(1_000));
        assertEquals(1, sink.dropped());
        assertEquals(0, store.inserts());
    }

    @Test
    void noStoreDropsEveryEventAndAnUnknownOneFailsAtTheStart() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        ClickHouseSink.Settings settings = new ClickHouseSink.Settings(store.url(), "force", "force", "by-hand", 7, 5_000, 5_000, 10,
                Duration.ofSeconds(1), Duration.ofSeconds(1));
        EventSink none = Telemetry.sink("none", settings, Clockwork.REAL);
        assertDoesNotThrow(() -> none.accept(at(1_000)));
        assertEquals(List.of(), store.requests, "nothing sent");
        assertThrows(IllegalArgumentException.class, () -> Telemetry.sink("kafka", settings, Clockwork.REAL));
    }

    /** A run deploy.sh names is that name; one started by hand is named by its start, so no two runs share one. */
    @Test
    void aRunStartedByHandIsNamedByItsStart() {
        assertEquals("field801", Telemetry.run("field801", 0));
        assertEquals("by-hand-20261127T163005Z", Telemetry.run("", Instant.parse("2026-11-27T16:30:05.250Z").toEpochMilli()));
    }

    /** Time from {@code now}, threads real: a minute's alarm without a minute's wait. */
    private static Clockwork clock(AtomicLong now) {
        return new Clockwork() {
            @Override
            public long millis() {
                return now.get();
            }

            @Override
            public ScheduledExecutorService scheduler(String name) {
                return Clockwork.REAL.scheduler(name);
            }
        };
    }

    private ClickHouseSink sinkOn(Store store, BlockingQueue<ForceEvent> queue, Clockwork clockwork) {
        ClickHouseSink sink = new ClickHouseSink(new ClickHouseSink.Settings(store.url(), "force", "secret", "field801", 7,
                5_000, 5_000, 100, Duration.ofSeconds(5), Duration.ofSeconds(5)), SCHEMA, clockwork, queue);
        closing.add(sink);
        return sink;
    }

    /** As {@code a}, with {@code detail} for its rest. */
    private static Activity withDetail(Activity a, Map<String, Object> detail) {
        return new Activity(a.stamp(), a.kind(), a.activity(), a.started(), a.from(), a.endedBy(), a.next(), a.returned(), a.report(),
                a.orderKind(), a.hands(), a.at(), detail);
    }

    private static long stored(Store store) {
        return List.copyOf(store.taken).stream().filter(Request::inserts).mapToLong(r -> r.body().lines().count()).sum();
    }

    /** An event whose row can't be written is no fault of the store's: dropped as unwritable, its own fault, the rest sent. */
    @Test
    void anEventWhoseRowCantBeWrittenIsDroppedAndTheRestGo() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        ClickHouseSink sink = sink(store, 100, Duration.ofSeconds(5));
        sink.accept(at(1_000));
        sink.accept(withDetail(at(2_000), Map.of("not JSON", new Object())));
        sink.accept(at(3_000));
        sink.flushing().run();
        assertEquals(2, stored(store), "the good ones stored");
        assertEquals(1, sink.unwritable());
        assertEquals(0, sink.lost());
        assertEquals(0, sink.faults.failures(ClickHouseSink.FLUSH), "the store's health untouched");
        List<String> faults = sink.faults();
        assertEquals(1, faults.size(), faults.toString());
        assertTrue(faults.getFirst().startsWith("  fault: " + ClickHouseSink.UNWRITABLE + " - "), faults.getFirst());
    }

    /** A close whose own thread is interrupted cuts off at once, keeps the interrupt, and every event is still counted. */
    @Test
    void aCloseInterruptedCutsOffAndCountsEverything() throws Exception {
        CountDownLatch arrived = new CountDownLatch(1);
        Store store = store(holding(Request::inserts, 3_000, arrived));
        ClickHouseSink sink = sink(store, 5_000, 100, Duration.ofSeconds(30), Duration.ofSeconds(5), 20);
        sink.accept(at(1_000));
        sink.accept(at(2_000));
        sink.accept(at(3_000));
        sink.start();
        assertTrue(arrived.await(5, TimeUnit.SECONDS), "the periodic send under way");
        sink.accept(at(4_000));
        sink.accept(at(5_000));
        long started = System.nanoTime();
        Thread.currentThread().interrupt();
        sink.close();
        assertTrue(Thread.interrupted(), "the interrupt kept");
        assertTrue(System.nanoTime() - started < 1_000_000_000L, "no wait once interrupted");
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (sink.lost() < 5 && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        assertEquals(5, sink.lost(), "the two queued at close, the three cut off when the flusher ends");
    }

    /** A second close while the first waits returns at once, and counts nothing. */
    @Test
    void aSecondCloseReturnsAtOnceAndCountsNothing() throws Exception {
        CountDownLatch arrived = new CountDownLatch(1);
        Store store = store(holding(Request::inserts, 3_000, arrived));
        ClickHouseSink sink = sink(store, 5_000, 1_000_000, Duration.ofSeconds(30), Duration.ofMillis(800), 20); // room enough that only a close drops
        sink.accept(at(1_000));
        sink.start();
        assertTrue(arrived.await(5, TimeUnit.SECONDS), "the periodic send under way");
        Thread first = new Thread(sink::close);
        first.start();
        while (sink.dropped() == 0) {
            sink.accept(at(9_000)); // dropped once the first close has begun
        }
        long lost = sink.lost();
        long started = System.nanoTime();
        sink.close();
        assertTrue(System.nanoTime() - started < 100_000_000L, "at once");
        assertEquals(lost, sink.lost(), "the second counts nothing");
        first.join();
    }

    /** Failing, then ticks with nothing to send across a minute: the fault standing is alarmed once. */
    @Test
    void idleTicksWhileFailingAreAlarmedOnceAMinute() throws IOException {
        AtomicLong now = new AtomicLong();
        Store store = store(ClickHouseSinkTest::applied);
        ClickHouseSink sink = sinkOn(store, new ArrayBlockingQueue<>(100), clock(now));
        try (LogLines lines = new LogLines(Faults.class)) {
            Runnable flushing = sink.flushing();
            flushing.run();
            store.answer = ClickHouseSinkTest::refusing;
            sink.accept(at(1_000));
            flushing.run();
            for (long t : new long[]{30_000, 60_000, 90_000}) {
                now.set(t);
                flushing.run();
            }
            assertEquals(1, lines.containing("ALARM: " + ClickHouseSink.FLUSH).size(), lines.containing(ClickHouseSink.FLUSH).toString());
        }
    }

    /** Failing, then a minute idle, then a send landing: the lost line once, the line that it's back once. */
    @Test
    void aFailThenLandSaysTheLossOnceAndTheReturnOnce() throws IOException {
        AtomicLong now = new AtomicLong();
        Store store = store(ClickHouseSinkTest::applied);
        ClickHouseSink sink = sinkOn(store, new ArrayBlockingQueue<>(100), clock(now));
        try (LogLines lines = new LogLines(ClickHouseSink.class)) {
            Runnable flushing = sink.flushing();
            flushing.run();
            store.answer = ClickHouseSinkTest::refusing;
            sink.accept(at(1_000));
            flushing.run();
            now.set(60_000);
            flushing.run();
            now.set(70_000);
            store.answer = ClickHouseSinkTest::applied;
            sink.accept(at(2_000));
            flushing.run();
            now.set(140_000);
            flushing.run();
            assertEquals(1, lines.containing("events lost in the last").size(), lines.containing("[Telemetry]").toString());
            assertEquals(1, lines.containing("sending again").size(), lines.containing("[Telemetry]").toString());
        }
    }

    /** A fault of the flusher's own bookkeeping ends when a flush runs through. */
    @Test
    void theFlushersOwnFaultEndsWhenAFlushRunsThrough() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        AtomicBoolean once = new AtomicBoolean(true);
        ArrayBlockingQueue<ForceEvent> queue = new ArrayBlockingQueue<>(100) {
            @Override
            public int drainTo(Collection<? super ForceEvent> into, int most) {
                if (once.getAndSet(false)) {
                    throw new IllegalStateException("a queue that fails once");
                }
                return super.drainTo(into, most);
            }
        };
        ClickHouseSink sink = sinkOn(store, queue, Clockwork.REAL);
        Runnable flushing = sink.flushing();
        flushing.run();
        assertEquals(1, sink.faults.failures(ClickHouseSink.FLUSHER));
        flushing.run();
        assertEquals(0, sink.faults.failures(ClickHouseSink.FLUSHER));
    }

    /** The fault of an event the sink can't write, by its kind: Activity's, thrown where EventRows writes its detail. */
    private static final String W = ClickHouseSink.UNWRITABLE + " - Activity: IllegalArgumentException at EventRows.activity:";

    /** An event that can't be written, its detail keyed {@code key} - each key a different message. */
    private static Activity poison(String key, long ts) {
        return withDetail(at(ts), Map.of(key, new Object()));
    }

    /** The lines of W's fault: its stack, its alarms, a recovery. */
    private static List<String> stacks(LogLines faults) {
        return faults.containing("failed - it carries on").stream().filter(l -> l.contains(W)).toList();
    }

    private static List<String> alarms(LogLines faults) {
        return faults.containing("ALARM: " + W);
    }

    /** A sink on {@code now}'s clock, its schema applied, a flush its first run. */
    private ClickHouseSink applied(Store store, AtomicLong now) {
        ClickHouseSink sink = sinkOn(store, new ArrayBlockingQueue<>(100), clock(now));
        sink.flushing().run();
        return sink;
    }

    /** U1, U8: three events unwritable, each its own message, are one fault - its stack once - and one line said. */
    @Test
    void unwritableEventsOfOneKindAreOneFaultWhateverTheirDetail() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        AtomicLong now = new AtomicLong();
        try (LogLines faults = new LogLines(Faults.class); LogLines said = new LogLines(ClickHouseSink.class)) {
            ClickHouseSink sink = applied(store, now);
            for (ForceEvent e : List.of(at(1), poison("a", 2), poison("b", 3), poison("c", 4), at(5))) {
                sink.accept(e);
            }
            sink.flushing().run();
            assertEquals(2, stored(store));
            assertEquals(3, sink.unwritable());
            assertEquals(0, sink.lost());
            assertEquals(0, sink.faults.failures(ClickHouseSink.FLUSH));
            assertEquals(1, stacks(faults).size(), faults.containing(ClickHouseSink.UNWRITABLE).toString());
            assertEquals(List.of(), alarms(faults));
            assertEquals(List.of(), faults.containing("runs again"));
            List<String> lines = sink.faults();
            assertEquals(1, lines.size(), lines.toString());
            assertTrue(lines.getFirst().startsWith("  fault: " + W) && lines.getFirst().endsWith(" - its event dropped x3"), lines.getFirst());
            assertEquals(List.of("[Telemetry] 3 events unwritable, dropped, 3 this run"), said.containing("unwritable, dropped"));
        }
    }

    /** U2, U8: a clean batch between two unwritable events is no recovery: the fault stands for the run. */
    @Test
    void aCleanBatchIsNoRecoveryOfAnUnwritableKind() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        AtomicLong now = new AtomicLong();
        try (LogLines faults = new LogLines(Faults.class); LogLines said = new LogLines(ClickHouseSink.class)) {
            ClickHouseSink sink = applied(store, now);
            sink.accept(poison("a", 1));
            sink.flushing().run();
            now.set(5_000);
            sink.accept(at(2));
            sink.accept(at(3));
            sink.flushing().run();
            now.set(10_000);
            sink.accept(poison("b", 4));
            sink.flushing().run();
            assertEquals(2, stored(store));
            assertEquals(2, sink.unwritable());
            assertEquals(1, stacks(faults).size());
            assertEquals(List.of(), faults.containing("runs again"));
            assertEquals(List.of(), alarms(faults));
            List<String> lines = sink.faults();
            assertEquals(1, lines.size(), lines.toString());
            assertTrue(lines.getFirst().endsWith(" x2"), lines.getFirst());
            assertEquals(List.of("[Telemetry] 1 events unwritable, dropped, 1 this run", "[Telemetry] 1 events unwritable, dropped, 2 this run"),
                    said.containing("unwritable, dropped"));
        }
    }

    /** U3: alarmed only in a minute where another came - never by a clean batch or an idle tick. */
    @Test
    void anUnwritableKindIsAlarmedOnlyInAMinuteAnotherCame() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        AtomicLong now = new AtomicLong();
        try (LogLines faults = new LogLines(Faults.class)) {
            ClickHouseSink sink = applied(store, now);
            long[][] batches = {{0, 1}, {30_000, 1}, {60_000, 1}, {90_000, 0}, {119_000, 1}, {120_000, 1}, {600_000, 0}};
            for (long[] batch : batches) {
                now.set(batch[0]);
                sink.accept(batch[1] == 1 ? poison("p" + batch[0], batch[0]) : at(batch[0]));
                sink.flushing().run();
            }
            assertEquals(5, sink.unwritable());
            assertEquals(1, stacks(faults).size());
            List<String> alarms = alarms(faults);
            assertEquals(2, alarms.size(), alarms.toString());
            assertTrue(alarms.get(0).contains("3 times now") && alarms.get(1).contains("5 times now"), alarms.toString());
        }
    }

    /** U4: the dawn review takes the count and clears it; the fault stands, so the next is counted without a stack. */
    @Test
    void theDawnReviewCountsAnUnwritableKindAndItStands() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        AtomicLong now = new AtomicLong();
        try (LogLines faults = new LogLines(Faults.class)) {
            ClickHouseSink sink = applied(store, now);
            sink.accept(poison("a", 1));
            sink.accept(poison("b", 2));
            sink.flushing().run();
            List<String> first = sink.faults();
            assertEquals(1, first.size(), first.toString());
            assertTrue(first.getFirst().endsWith(" x2"), first.getFirst());
            assertEquals(List.of(), sink.faults());
            sink.accept(poison("c", 3));
            sink.flushing().run();
            List<String> next = sink.faults();
            assertEquals(1, next.size(), next.toString());
            assertTrue(next.getFirst().endsWith(" x1"), next.getFirst());
            assertEquals(3, sink.unwritable());
            assertEquals(1, stacks(faults).size(), "the stack once in all");
        }
    }

    /** U5: the store down too - the unwritable event is counted once, as unwritable, not lost; two faults. */
    @Test
    void anUnwritableEventWithTheStoreDownIsCountedOnce() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        AtomicLong now = new AtomicLong();
        try (LogLines faults = new LogLines(Faults.class); LogLines said = new LogLines(ClickHouseSink.class)) {
            ClickHouseSink sink = applied(store, now);
            store.answer = ClickHouseSinkTest::refusing;
            sink.accept(at(1));
            sink.accept(poison("a", 2));
            sink.accept(at(3));
            sink.flushing().run();
            assertEquals(List.of("[Telemetry] 1 events unwritable, dropped, 1 this run"), said.containing("unwritable, dropped"),
                    "said on the failed send's way out too");
            assertEquals(0, stored(store));
            assertEquals(1, sink.unwritable());
            assertEquals(2, sink.lost());
            assertEquals(3, stored(store) + sink.dropped() + sink.unwritable() + sink.lost(), "each event counted once");
            assertEquals(1, sink.faults.failures(ClickHouseSink.FLUSH));
            assertEquals(1, stacks(faults).size());
            List<String> lines = sink.faults();
            assertEquals(2, lines.size(), lines.toString());
            assertTrue(lines.stream().anyMatch(l -> l.startsWith("  fault: " + ClickHouseSink.FLUSH + " - ")), lines.toString());
            assertTrue(lines.stream().anyMatch(l -> l.startsWith("  fault: " + W)), lines.toString());
        }
    }

    /**
     * U6: a flush whose only event can't be written is what an empty batch is - here, the schema applied, it asks the
     * store nothing: no try, so the store's fault stands.
     */
    @Test
    void aFlushOfOnlyAnUnwritableEventIsNoTryOfTheStore() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        AtomicLong now = new AtomicLong();
        try (LogLines said = new LogLines(ClickHouseSink.class)) {
            ClickHouseSink sink = applied(store, now);
            store.answer = ClickHouseSinkTest::refusing;
            sink.accept(at(1));
            sink.flushing().run();
            sink.accept(poison("a", 2));
            sink.flushing().run();
            assertEquals(1, sink.faults.failures(ClickHouseSink.FLUSH), "the store's fault stands");
            assertEquals(1, sink.lost());
            assertEquals(1, sink.unwritable());
            assertEquals(List.of(), said.containing("sending again"));
        }
    }

    /** U7: close's line counts the unwritable beside the lost and the dropped. */
    @Test
    void closesLineCountsTheUnwritable() throws IOException {
        Store store = store(ClickHouseSinkTest::applied);
        ClickHouseSink sink = sinkOn(store, new ArrayBlockingQueue<>(100), Clockwork.REAL);
        try (LogLines said = new LogLines(ClickHouseSink.class)) {
            sink.accept(at(1));
            sink.accept(poison("a", 2));
            sink.accept(at(3));
            sink.close();
            assertEquals(2, stored(store));
            assertEquals(List.of("[Telemetry] closed: 0 events lost this run, 0 of them at close; 0 dropped, 1 unwritable so far"),
                    said.containing("closed:"));
        }
    }
}
