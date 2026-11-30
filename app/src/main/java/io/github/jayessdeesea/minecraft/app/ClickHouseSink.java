package io.github.jayessdeesea.minecraft.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.jayessdeesea.minecraft.command.telemetry.EventSink;
import io.github.jayessdeesea.minecraft.command.telemetry.ForceEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;

/**
 * The garrison's sink: the force's events to ClickHouse over its HTTP interface, through the JDK's client, a table's
 * rows a POST as {@code JSONEachRow} (docs/stack.md).
 *
 * <p>{@link #accept} only offers the event to a bounded queue, so a soldier's tick never waits on the store: a full
 * queue drops the event and counts it, and so does a closed sink. One flusher on its own thread, every
 * {@code flushMillis}, sends a table's rows a POST as {@code JSONEachRow}, {@code batchMax} at a time. A flush that
 * asks the store nothing neither fails nor recovers; the store is back when a send lands ({@link StoreHealth}). Its
 * faults are {@link Faults}' - the stack once, an alarm a minute until a send lands, in the dawn review; each cause one
 * message, so one fault - and the events lost are said once a minute while any are, and when sends go again. A table
 * the store refuses - an answer not 200 - is that table's request failing: its rows are lost, counted, and the other
 * tables' still go. A store that doesn't answer within {@code timeout} loses what wasn't sent, counted, and the next
 * flush goes - nothing is spooled, nothing probed (docs/conventions.md, "No fallbacks"). An event whose row can't be written
 * is dropped and counted as unwritable: a fault of its kind - the event's type and where the writing threw, never its
 * content - and not the store's; its stack once a run, an alarm at most once a minute - when another comes a minute or
 * more after the stack or the last alarm - and never said to recover, since a batch without one is no evidence its
 * producer is mended. The rest of its batch goes; a batch of only such events is what an empty batch is. Closing
 * flushes what's queued within a cap, then cuts off the send under way; each event is sent, dropped, unwritable or
 * lost, counted once by whoever took it from the queue.
 *
 * <p>Before its first send of a run it applies the schema ({@link SchemaFiles}): the files the store's
 * {@code schema_version} hasn't recorded, in order, each recorded once it's applied; then each table's retention
 * brought to {@code retentionDays}. A file that fails stops it, and every batch is lost and counted until it's fixed.
 */
final class ClickHouseSink implements EventSink, AutoCloseable {

    private static final Logger LOG = LogManager.getLogger(ClickHouseSink.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    /** The store's database: the schema files name it, and so does every statement here. */
    static final String DATABASE = "force";
    /** What a flush is called in the faults and the dawn review. */
    static final String FLUSH = "telemetry's flush";
    /** The flusher's own faults, not the store's: a fault in its bookkeeping. */
    static final String FLUSHER = "telemetry's flusher";
    /** An event whose row can't be written: the event's fault, not the store's - one fault a kind, named after this. */
    static final String UNWRITABLE = "telemetry's rows";
    /** An unwritable kind's signature: constant, so each kind's stack is logged once a run. */
    static final String DROPPED = "its event dropped";

    /** Where the store is and how this sink uses it - minecraft.telemetry.* (application.yml). */
    record Settings(URI url, String user, String password, String run, int retentionDays, long flushMillis, int batchMax,
                    int queueMax, Duration timeout, Duration closeWait) {
    }

    private final Settings settings;
    private final List<SchemaFiles.File> schema;
    private final HttpClient http;
    private final BlockingQueue<ForceEvent> queue;
    private final ScheduledExecutorService flusher;
    private final LongSupplier clock;
    final Faults faults; // the flusher reports to it; a test reads it
    /** Open, closing - the last flush under way - or cut: the send under way cut off. Close alone writes it. */
    private enum Lifecycle { OPEN, CLOSING, CUT }

    private final AtomicReference<Lifecycle> life = new AtomicReference<>(Lifecycle.OPEN);
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong lost = new AtomicLong();
    private final AtomicLong unwritable = new AtomicLong();
    /** Whether this run has applied the schema - the flusher's alone, as are the counts said and the three below. */
    private boolean applied;
    private long droppedSaid, unwritableSaid;
    /** The events of the batch being sent not yet in the store: lost if its send fails or is cut off. */
    private long unsent;
    /** How the store stands, as the last flush found it. */
    private StoreHealth.Health health = new StoreHealth.Healthy();

    ClickHouseSink(Settings settings, List<SchemaFiles.File> schema, Clockwork clockwork) {
        this(settings, schema, clockwork, new ArrayBlockingQueue<>(settings.queueMax()));
    }

    /** As the app's, its events queued on {@code queue}: a test's, to close the sink at a chosen point of an offer. */
    ClickHouseSink(Settings settings, List<SchemaFiles.File> schema, Clockwork clockwork, BlockingQueue<ForceEvent> queue) {
        this.settings = settings;
        this.schema = List.copyOf(schema);
        this.http = HttpClient.newBuilder().connectTimeout(settings.timeout()).build();
        this.queue = queue;
        this.flusher = clockwork.scheduler("telemetry");
        this.clock = clockwork::millis;
        this.faults = new Faults(clock);
    }

    /** Starts the flusher. */
    void start() {
        flusher.scheduleWithFixedDelay(flushing(), settings.flushMillis(), settings.flushMillis(), TimeUnit.MILLISECONDS);
        LOG.info("[Telemetry] the force's events to {} as run {}, every {} ms", settings.url(), settings.run(), settings.flushMillis());
    }

    /**
     * A flush as the flusher runs it: its outcome taken to the store's health ({@link StoreHealth}) and told to
     * {@link Faults} - a failure as a failure, a send landing as the run through that ends one, a flush that asked
     * nothing as neither. Anything else it throws is the flusher's own fault, so the schedule goes on.
     */
    Runnable flushing() {
        return () -> {
            try {
                StoreHealth.Outcome outcome = flush();
                if (life.get() == Lifecycle.CUT) {
                    return; // close cut the send off: what it lost is counted and said in close's line - nothing of the store's
                }
                StoreHealth.Step step = StoreHealth.after(health, outcome, clock.getAsLong());
                health = step.next();
                switch (outcome) {
                    case StoreHealth.Failed failed -> faults.failed(FLUSH, failed.fault());
                    case StoreHealth.Landed landed -> faults.ran(FLUSH);
                    case StoreHealth.Idle idle -> faults.untried(FLUSH);
                }
                step.said().ifPresent(said -> {
                    switch (said) {
                        case StoreHealth.Lost l -> LOG.warn("[Telemetry] {} events lost in the last {} s of failed sends, {} this run",
                                l.events(), l.overMillis() / 1000, lost.get());
                        case StoreHealth.Again a -> LOG.info("[Telemetry] sending again after {} s failing: {} events lost since last said, {} this run",
                                a.afterMillis() / 1000, a.lostUnsaid(), lost.get());
                    }
                });
            } catch (RuntimeException e) {
                faults.failed(FLUSHER, e);
                return;
            }
            faults.ran(FLUSHER);
        };
    }

    /**
     * Offered to the queue while open; dropped, counted, otherwise. Close may begin between the look and the offer and
     * drain the queue before the event is in it: so a second look, and an event still there taken back and dropped -
     * if the last flush or close's drain took it first, theirs is the count.
     */
    @Override
    public void accept(ForceEvent event) {
        if (life.get() != Lifecycle.OPEN || !queue.offer(event)) {
            dropped.incrementAndGet();
            return;
        }
        if (life.get() != Lifecycle.OPEN && queue.remove(event)) {
            dropped.incrementAndGet();
        }
    }

    /** The flushes' faults since the last time asked, for the dawn review; then forgotten. */
    @Override
    public List<String> faults() {
        return faults.lines();
    }

    /**
     * What's queued, sent, {@code batchMax} at a time - the schema applied first, once a run. Each event's row is
     * written before the store is asked anything: one that can't be is dropped as unwritable, its own fault, and the
     * rest go. A table refused loses its rows and the batch's other tables are sent; then the flush ends, failed, as it
     * does when the store doesn't answer, what it took from the queue and didn't send lost, counted. Idle if it asked
     * the store nothing.
     */
    StoreHealth.Outcome flush() {
        long nowDropped = dropped.get();
        if (nowDropped > droppedSaid) {
            LOG.warn("[Telemetry] {} events dropped with the queue full or the sink closed, {} this run", nowDropped - droppedSaid, nowDropped);
            droppedSaid = nowDropped;
        }
        boolean asked = false;
        List<ForceEvent> batch = new ArrayList<>();
        do {
            if (life.get() == Lifecycle.CUT) {
                break; // what's queued is close's to count
            }
            batch.clear();
            queue.drainTo(batch, settings.batchMax());
            Map<String, List<String>> tables = rows(batch);
            unsent = tables.values().stream().mapToLong(List::size).sum();
            try {
                if (!applied) {
                    asked = true;
                    applySchema();
                    applied = true;
                }
                if (unsent > 0) {
                    asked = true;
                    Optional<RuntimeException> refused = send(tables);
                    if (refused.isPresent()) {
                        throw refused.get(); // what's unsent is the refused tables' rows
                    }
                }
            } catch (RuntimeException e) {
                long notSent = unsent;
                unsent = 0;
                lost.addAndGet(notSent);
                sayUnwritable();
                return new StoreHealth.Failed(notSent, e);
            }
        } while (batch.size() == settings.batchMax());
        sayUnwritable();
        return asked ? new StoreHealth.Landed() : new StoreHealth.Idle();
    }

    /**
     * Each table's rows of {@code batch}, as JSON. An event whose row can't be written is dropped, counted as
     * unwritable, and is a fault of its kind ({@link EventRows#unwritable}), which stands for the run.
     */
    private Map<String, List<String>> rows(List<ForceEvent> batch) {
        Map<String, List<String>> tables = new LinkedHashMap<>();
        for (ForceEvent event : batch) {
            try {
                EventRows.Row row = EventRows.row(event, settings.run());
                tables.computeIfAbsent(row.table(), t -> new ArrayList<>()).add(row.values().toString());
            } catch (RuntimeException e) {
                unwritable.incrementAndGet();
                faults.failed(UNWRITABLE + " - " + EventRows.unwritable(event, e), DROPPED, e);
            }
        }
        return tables;
    }

    /** The events found unwritable since last said, if any: said once a flush. */
    private void sayUnwritable() {
        long now = unwritable.get();
        if (now > unwritableSaid) {
            LOG.warn("[Telemetry] {} events unwritable, dropped, {} this run", now - unwritableSaid, now);
            unwritableSaid = now;
        }
    }

    /**
     * Each table's rows, a POST each, each table's rows out of flight once the store has them; the first refusal, if
     * any. A table refused is its own request failing: its rows stay unsent, and the next table is sent. A store that
     * doesn't answer throws: nothing after it would be answered sooner.
     */
    private Optional<RuntimeException> send(Map<String, List<String>> tables) {
        RuntimeException first = null;
        for (Map.Entry<String, List<String>> table : tables.entrySet()) {
            List<String> rows = table.getValue();
            Map<String, String> params = new LinkedHashMap<>();
            params.put("database", DATABASE);
            params.put("query", "INSERT INTO " + table.getKey() + " FORMAT JSONEachRow");
            params.put("date_time_input_format", "best_effort");
            try {
                post(params, rows.stream().map(r -> r + "\n").collect(Collectors.joining()));
                unsent -= rows.size();
            } catch (RuntimeException e) {
                if (unanswered(e)) {
                    throw e;
                }
                first = first == null ? e : first;
            }
        }
        return Optional.ofNullable(first);
    }

    /** Whether {@code e}, thrown by {@link #post}, is the store not answering rather than refusing. */
    private static boolean unanswered(RuntimeException e) {
        return e.getCause() instanceof IOException || e.getCause() instanceof InterruptedException;
    }

    private void applySchema() {
        Set<Integer> appliedVersions = new HashSet<>();
        boolean versionsKept = versionTable();
        if (versionsKept) {
            post(Map.of("query", "SELECT version FROM " + DATABASE + ".schema_version FORMAT TabSeparated"), "").lines()
                    .filter(l -> !l.isBlank()).forEach(l -> appliedVersions.add(Integer.parseInt(l.strip())));
        }
        List<SchemaFiles.File> unrecorded = new ArrayList<>();
        for (SchemaFiles.File file : SchemaFiles.pending(schema, appliedVersions)) {
            post(Map.of(), file.sql());
            unrecorded.add(file);
            versionsKept = versionsKept || versionTable();
            if (versionsKept) {
                record(unrecorded);
                unrecorded.clear();
            }
            LOG.info("[Telemetry] schema V{} {} applied", file.version(), file.name());
        }
        if (!unrecorded.isEmpty()) {
            throw new IllegalStateException("the schema files made no " + DATABASE + ".schema_version to record them in");
        }
        Map<String, String> created = new LinkedHashMap<>();
        post(Map.of("query", "SELECT name, create_table_query FROM system.tables WHERE database = {db:String} AND name != 'schema_version'"
                + " AND engine LIKE '%MergeTree' FORMAT JSONEachRow", "param_db", DATABASE), "").lines().filter(l -> !l.isBlank())
                .map(ClickHouseSink::json).forEach(t -> created.put(DATABASE + "." + t.get("name").asText(), t.get("create_table_query").asText()));
        for (String alter : SchemaFiles.retentionAlters(created, settings.retentionDays())) {
            post(Map.of(), alter);
            LOG.info("[Telemetry] retention to {} days: {}", settings.retentionDays(), alter);
        }
    }

    /** Whether the store has the table that records which schema files are applied. */
    private boolean versionTable() {
        return post(Map.of("query", "SELECT count() FROM system.tables WHERE database = {db:String} AND name = 'schema_version'",
                "param_db", DATABASE), "").strip().equals("1");
    }

    private void record(List<SchemaFiles.File> files) {
        StringBuilder rows = new StringBuilder();
        for (SchemaFiles.File file : files) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("version", file.version());
            row.put("name", file.name());
            try {
                rows.append(JSON.writeValueAsString(row)).append('\n');
            } catch (JsonProcessingException e) {
                throw new IllegalStateException(e);
            }
        }
        post(Map.of("query", "INSERT INTO " + DATABASE + ".schema_version (version, name) FORMAT JSONEachRow"), rows.toString());
    }

    private static JsonNode json(String line) {
        try {
            return JSON.readTree(line);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("the store's answer isn't JSON", new IllegalStateException(line, e));
        }
    }

    /**
     * One POST of {@code body} with {@code params} in its query string; the answer's body, or a throw for any but 200.
     * A throw's message is its cause alone - a refusal's status, or the kind of silence - so a store failing the same
     * way is one fault however many times; what the store said is the cause beneath it, in the stack logged once.
     */
    private String post(Map<String, String> params, String body) {
        String query = params.entrySet().stream()
                .map(e -> encode(e.getKey()) + "=" + encode(e.getValue())).collect(Collectors.joining("&"));
        HttpRequest request = HttpRequest.newBuilder(settings.url().resolve(query.isEmpty() ? "/" : "/?" + query))
                .timeout(settings.timeout())
                .header("X-ClickHouse-User", settings.user())
                .header("X-ClickHouse-Key", settings.password())
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("the store didn't answer: " + e.getClass().getSimpleName(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("the store didn't answer: interrupted", e);
        }
        if (response.statusCode() != 200) {
            throw new IllegalStateException("the store refused: HTTP " + response.statusCode(),
                    new IllegalStateException(response.body().lines().findFirst().orElse("")));
        }
        return response.body();
    }

    /** A query string's key or value, percent-encoded: a space as {@code %20}, as a URI's query writes it. */
    private static String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** Events dropped with the queue full or the sink closed, this run. */
    long dropped() {
        return dropped.get();
    }

    /** Events whose row couldn't be written, dropped, this run. */
    long unwritable() {
        return unwritable.get();
    }

    /** Events lost in sends that failed, or not sent by close, this run. */
    long lost() {
        return lost.get();
    }

    /**
     * Closes: an event offered after is dropped. The send under way is waited for and what's queued flushed, within
     * {@code closeWait}; a send still under way then is cut off - counted lost by the flusher, said here, no fault -
     * and what's left queued is counted lost here. Each event is counted once (the class's note). A send cut off
     * after the store took its rows is counted lost though stored: lost is an upper bound, and nothing is sent twice.
     * At most twice {@code closeWait} and the abort of the send.
     */
    @Override
    public void close() {
        if (!life.compareAndSet(Lifecycle.OPEN, Lifecycle.CLOSING)) {
            return;
        }
        long lostBefore = lost.get();
        flusher.submit(flushing()); // after the one under way, on its thread
        flusher.shutdown();
        boolean cut = false;
        try {
            if (!flusher.awaitTermination(settings.closeWait().toMillis(), TimeUnit.MILLISECONDS)) {
                cut = true;
                cut();
                flusher.awaitTermination(settings.closeWait().toMillis(), TimeUnit.MILLISECONDS); // the send cut off counts itself
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            cut = true;
            cut();
        }
        List<ForceEvent> left = new ArrayList<>();
        queue.drainTo(left);
        lost.addAndGet(left.size());
        http.shutdownNow();
        boolean stopped = flusher.isTerminated(); // first: once it has, nothing but close moves lost
        long lostNow = lost.get();
        LOG.info("[Telemetry] closed: {} events lost this run, {} of them at close; {} dropped, {} unwritable so far{}", lostNow,
                lostNow - lostBefore, dropped.get(), unwritable.get(), cut ? "; the send under way cut off" : "");
        if (!stopped) {
            LOG.error("[Telemetry] the flusher hasn't stopped: the batch it holds is counted lost when it ends, past the line above");
        }
    }

    /** The send under way cut off: the flusher stopped, and the client's requests failed where they stand. */
    private void cut() {
        life.set(Lifecycle.CUT);
        flusher.shutdownNow();
        http.shutdownNow();
    }
}
