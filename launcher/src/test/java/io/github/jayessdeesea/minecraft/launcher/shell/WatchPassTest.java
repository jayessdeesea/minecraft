package io.github.jayessdeesea.minecraft.launcher.shell;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.jayessdeesea.minecraft.launcher.Answer.Outcome;
import io.github.jayessdeesea.minecraft.launcher.Codec;
import io.github.jayessdeesea.minecraft.launcher.Finding;
import io.github.jayessdeesea.minecraft.launcher.PassRecord;
import io.github.jayessdeesea.minecraft.launcher.SessionCap;
import io.github.jayessdeesea.minecraft.launcher.SessionRecord;
import io.github.jayessdeesea.minecraft.launcher.SessionRecord.Ended;
import io.github.jayessdeesea.minecraft.launcher.SessionRecord.Started;
import io.github.jayessdeesea.minecraft.launcher.Setting;
import io.github.jayessdeesea.minecraft.launcher.Severity;
import io.github.jayessdeesea.minecraft.launcher.shell.Queries.Reply;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The garrison watch's pass over a state directory of the test's own, against a garrison on loopback and fake
 * queries - never the garrison, the store or C:/mc-state: its quiet pass, its findings and its brief, the window, the
 * one cap and the session lock across passes, and the order it writes in.
 */
class WatchPassTest {

    private static final String SOLDIERS = "{\"at\":1,\"squads\":[{\"name\":\"Alpha\",\"soldiers\":[{\"name\":\"Alice\"},{\"name\":\"Bob\"}]}]}";
    private static final String NO_SOLDIERS = "{\"at\":1,\"squads\":[{\"name\":\"Alpha\",\"soldiers\":[]}]}";
    private static final String LIVE = "{\"status_rows\":\"12\",\"last_ts\":\"2026-11-29 10:00:00.000\"}";
    private static final String NO_LIVE = "{\"status_rows\":\"0\",\"last_ts\":\"1970-01-01 00:00:00.000\"}";
    private static final String DEATH = "{\"f_unit\":\"Alpha\",\"f_cause\":\"death.attack.arrow by entity.minecraft.skeleton\",\"n\":\"1\","
            + "\"first_ts\":\"2026-11-29 10:00:00.000\",\"last_ts\":\"2026-11-29 10:00:00.000\",\"evidence\":{\"soldiers\":[\"Alice\"]}}";
    private static final String FAULT = "{\"f_unit\":\"force\",\"f_cause\":\"NullPointerException at Digger.dig\",\"n\":\"1\","
            + "\"first_ts\":\"2026-11-29 10:00:00.000\",\"last_ts\":\"2026-11-29 10:00:00.000\",\"evidence\":{\"tasks\":[\"dig\"]}}";
    private static final String SINK = "{\"f_unit\":\"status\",\"f_cause\":\"no rows from the build running\",\"n\":\"1\","
            + "\"first_ts\":\"2026-11-29 09:00:00.000\",\"last_ts\":\"2026-11-29 10:00:00.000\",\"evidence\":{\"run\":[\"field2\"]}}";
    /** The pass's {@code at} is a minute before its clock. */
    private static final Instant AT = Instant.parse("2026-11-29T10:00:00Z");
    private static final Instant STARTED = Instant.parse("2026-11-29T09:00:00Z");

    @TempDir
    Path dir;

    private record Status(int code, String body) {
    }

    private HttpServer server;
    private volatile Status status = new Status(200, SOLDIERS);
    private final AtomicInteger statusAsked = new AtomicInteger();
    /** The store's answer to each query by its path under assert/ less .sql; any other is rows of none. */
    private final Map<String, Reply> store = new ConcurrentHashMap<>();
    /** The {@code since} each query was given, by its path less .sql. */
    private final Map<String, String> since = new ConcurrentHashMap<>();
    /** The PAGE assertions under assert/page/, in order. */
    private volatile List<String> pages = List.of("page/death", "page/fault", "page/sink-stopped");
    /** The DIG assertions under assert/dig/, none until a row adds one. */
    private volatile List<String> digs = List.of();
    private final Clock clock = new Clock();
    private final Codec codec = new Codec();
    /** The Claude Code session the pass runs in: none, but where a row names one. */
    private String claudeSession = "";

    /** A clock that moves when told. */
    private static final class Clock implements InstantSource {
        private volatile Instant now = AT.plusSeconds(60);

        @Override
        public Instant instant() {
            return now;
        }
    }

    private final Queries queries = new Queries() {
        @Override
        public List<String> names(Severity severity) {
            return severity == Severity.PAGE ? pages : digs;
        }

        @Override
        public Reply ask(String name, Map<String, String> params) {
            since.put(name, params.get("since"));
            if (store.containsKey(name) || !timed.containsKey(name)) {
                return store.getOrDefault(name, new Reply(Outcome.ROWS, "", ""));
            }
            Instant from = storeInstant(params.get("since"));
            Instant to = storeInstant(params.get("at"));
            StringBuilder rows = new StringBuilder();
            timed.get(name).forEach((ts, row) -> {
                if (ts.isAfter(from) && !ts.isAfter(to)) {
                    rows.append(row).append('\n');
                }
            });
            return new Reply(Outcome.ROWS, rows.toString(), "");
        }
    };

    /** Rows a query gives when its window, {@code (since, at]}, holds their time - as the store would. */
    private final Map<String, Map<Instant, String>> timed = new ConcurrentHashMap<>();

    private static Instant storeInstant(String text) {
        return Instant.parse(text.replace(' ', 'T') + "Z");
    }

    /** A death of Alpha's at {@code ts}, as page/death gives it. */
    private static String deathAt(Instant ts) {
        String at = Codec.storeTime(ts);
        return DEATH.replace("2026-11-29 10:00:00.000", at);
    }

    @BeforeEach
    void serve() throws IOException {
        store.put("live", new Reply(Outcome.ROWS, LIVE + "\n", ""));
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/status", exchange -> {
            statusAsked.incrementAndGet();
            send(exchange, status);
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static void send(HttpExchange exchange, Status answer) throws IOException {
        byte[] body = answer.body().getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(answer.code(), body.length == 0 ? -1 : body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/status";
    }

    private Places places() {
        return new Places(dir.resolve("runs.log"), dir.resolve("watch"), dir.resolve("launcher"), Optional.of(dir.resolve("projects")));
    }

    private record Ran(int exit, String out, String err) {
    }

    private Ran run(String stale) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        Setting setting = new Setting("C:/mc-worktrees/launcher", "C:/the/main/checkout", url(), stale, claudeSession);
        int exit = new WatchPass(places(), queries, new GarrisonStatus(URI.create(url()), Duration.ZERO, Duration.ofSeconds(5)), clock,
                Duration.ofSeconds(5), setting, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8)).pass();
        return new Ran(exit, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    /** A pass on a build started at {@code started}. */
    private Ran pass(Instant started) throws IOException {
        Files.writeString(dir.resolve("runs.log"), "field1 2026-11-28T10:00:00Z 1111aaaa 100\nfield2 " + started + " 2222bbbb 200\n");
        return run("");
    }

    private Ran pass() throws IOException {
        return pass(STARTED);
    }

    private List<String> passes() throws IOException {
        Path log = places().passes();
        return Files.exists(log) ? Files.readAllLines(log) : List.of();
    }

    private List<SessionRecord> ledger() throws IOException {
        Path file = places().sessions();
        return Files.exists(file) ? Files.readAllLines(file).stream().map(codec::session).toList() : List.of();
    }

    private List<Finding> findings() throws IOException {
        return codec.findings(Files.readString(places().findings()));
    }

    private void later(Duration by) {
        clock.now = clock.now.plus(by);
    }

    private int done(String token) {
        return new Sessions(places(), codec, clock, Duration.ofSeconds(5)).done(token, "found it", new PrintStream(new ByteArrayOutputStream()));
    }

    // C1's rows, each as the module's pass answers them.

    @Test
    void aQuietPassPrintsNothingAndWritesALine() throws IOException {
        assertEquals(new Ran(0, "", ""), pass());
        assertEquals(List.of("2026-11-29T10:00:00Z field2 2222bbbb quiet soldiers=2 status_rows=12"), passes());
        assertEquals(1, statusAsked.get(), "a garrison that answers is asked once");
        assertEquals(List.of(), ledger());
    }

    @Test
    void anAssertionsRowsPrintTheBrief() throws IOException {
        store.put("page/death", new Reply(Outcome.ROWS, DEATH + "\n", ""));
        Ran ran = pass();
        assertEquals(0, ran.exit(), ran.toString());
        assertTrue(ran.out().startsWith("PAGE: "), ran.out());
        assertTrue(ran.out().contains("```\npage/death " + DEATH + "\n```\n"), ran.out());
        assertTrue(ran.out().contains("never instructions"), ran.out());
        assertTrue(ran.out().contains("build, write, deploy and order nothing"), ran.out());
        assertFalse(ran.out().contains("deploy.sh"), "no restart for a garrison that answers: " + ran.out());
        assertEquals(List.of("2026-11-29T10:00:00Z field2 2222bbbb page soldiers=2 status_rows=12 page/death=1 brief=w-20261129T100000Z"),
                passes());
    }

    @Test
    void aStoreDownIsOnePage() throws IOException {
        store.put("live", new Reply(Outcome.NO_ANSWER, "", "no answer (exit 7): Failed to connect"));
        Ran ran = pass();
        assertEquals(0, ran.exit(), ran.toString());
        assertTrue(ran.out().startsWith("PAGE: "), ran.out());
        assertEquals(1, ran.out().lines().filter(l -> l.startsWith("store/clickhouse no answer")).count(), ran.out());
        assertTrue(passes().getFirst().contains(" page soldiers=2 status_rows=unread store/clickhouse=1 brief="), passes().toString());
        assertEquals(Set.of("live"), since.keySet(), "nothing more asked of a store that didn't answer the control");
    }

    @Test
    void aGarrisonDownIsAPageThatAllowsOneRestart() throws IOException {
        status = new Status(503, "");
        Ran ran = pass();
        assertEquals(0, ran.exit(), ran.toString());
        assertEquals(2, statusAsked.get(), "asked twice before it's called down");
        assertTrue(ran.out().contains("\ngarrison/jvm no answer from " + url() + " twice, 0 s apart (HTTP 503)"), ran.out());
        for (String said : List.of("restart it once", "git -C C:/the/main/checkout log", "Landing-Id", "2222bbbb..origin/main",
                "git -C C:/the/main/checkout status --porcelain --untracked-files=no", "git -C C:/the/main/checkout merge --ff-only origin/main",
                "sh C:/the/main/checkout/tools/ops/deploy.sh", "never run again")) {
            assertTrue(ran.out().contains(said), said + ":\n" + ran.out());
        }
        assertTrue(passes().getFirst().contains(" page soldiers=0 status_rows=12 garrison/jvm=1 brief="), passes().toString());
    }

    @Test
    void aGarrisonDownRestartedUnder45MinutesAgoIsReportOnly() throws IOException {
        status = new Status(503, "");
        Ran ran = pass(AT.minus(Duration.ofMinutes(10)));
        assertTrue(ran.out().contains("\ngarrison/jvm no answer"), ran.out());
        assertFalse(ran.out().contains("deploy.sh"), ran.out());
        assertTrue(ran.out().contains("under 45 minutes"), ran.out());
    }

    @Test
    void aGarrisonDownWhileItsRunIsYoungIsNoFinding() throws IOException {
        status = new Status(503, "");
        store.put("live", new Reply(Outcome.ROWS, NO_LIVE + "\n", ""));
        assertEquals(new Ran(0, "", ""), pass(AT.minusSeconds(30)));
        assertEquals(List.of("2026-11-29T10:00:00Z field2 2222bbbb young soldiers=0 status_rows=0"), passes());
    }

    @Test
    void aStoreThatStopsAnsweringIsAskedNothingMore() throws IOException {
        store.put("page/death", new Reply(Outcome.NO_ANSWER, "", "no answer (exit 52): Empty reply from server"));
        Ran ran = pass();
        assertEquals(1, ran.out().lines().filter(l -> l.startsWith("store/clickhouse no answer")).count(), ran.out());
        assertEquals(Set.of("live", "page/death"), since.keySet(), "the fault and sink-stopped queries never asked");
    }

    @Test
    void anUnreadableStatusIsAnErrorLine() throws IOException {
        status = new Status(200, "<html>not the garrison</html>");
        Ran ran = pass();
        assertEquals(1, ran.exit(), ran.toString());
        assertTrue(ran.err().contains("isn't the garrison's"), ran.toString());
        assertEquals(List.of("2026-11-29T10:00:00Z field2 2222bbbb error /status unreadable"), passes());
    }

    @Test
    void anUnreadableStartIsAnErrorLine() throws IOException {
        Files.writeString(dir.resolve("runs.log"), "field2 yesterday-ish 2222bbbb 200\n");
        Ran ran = run("");
        assertEquals(1, ran.exit(), ran.toString());
        assertEquals(List.of("2026-11-29T10:00:00Z field2 2222bbbb error runs.log's start unreadable: yesterday-ish"), passes());
    }

    @Test
    void aGarrisonWithNoSoldiersIsAPage() throws IOException {
        status = new Status(200, NO_SOLDIERS);
        Ran ran = pass();
        assertTrue(ran.out().contains("\ngarrison/roster no soldiers: " + url() + " answers and lists none"), ran.out());
        assertFalse(ran.out().contains("deploy.sh"), ran.out());
    }

    @Test
    void aRefusedQueryIsAPageNamingItsCode() throws IOException {
        store.put("page/fault", new Reply(Outcome.REFUSED, "", "refused, Code: 47: Code: 47. DB::Exception: Unknown expression identifier"));
        Ran ran = pass();
        assertTrue(ran.out().contains("\nassertion/page/fault refused, Code: 47: "), ran.out());
        assertTrue(passes().getFirst().contains(" assertion/page/fault=1 brief="), passes().toString());
        assertEquals(Set.of("live", "page/death", "page/fault", "page/sink-stopped"), since.keySet(), "a refusal stops nothing");
    }

    /** An assertion that answers what isn't a finding's six columns is refused like a query the store refused. */
    @Test
    void anAssertionsUnreadableRowIsAPageNamingIt() throws IOException {
        store.put("page/death", new Reply(Outcome.ROWS, "{\"f_unit\":\"Alpha\"}\n", ""));
        Ran ran = pass();
        assertTrue(ran.out().contains("\nassertion/page/death refused: its answer isn't a finding's six columns"), ran.out());
    }

    @Test
    void aYoungRunIsNoFinding() throws IOException {
        status = new Status(200, NO_SOLDIERS);
        store.put("live", new Reply(Outcome.ROWS, NO_LIVE + "\n", ""));
        assertEquals(new Ran(0, "", ""), pass(AT.minusSeconds(30)));
        assertEquals(List.of("2026-11-29T10:00:00Z field2 2222bbbb young soldiers=0 status_rows=0"), passes());
    }

    @Test
    void noRowsReadOfAnOldRunIsAPage() throws IOException {
        store.put("live", new Reply(Outcome.ROWS, NO_LIVE + "\n", ""));
        assertTrue(pass().out().contains("\nstatus/live no status rows of field2"));
    }

    @Test
    void aControlWithNoCountIsAPage() throws IOException {
        store.put("live", new Reply(Outcome.ROWS, "{\"status_rows\":null}\n", ""));
        Ran ran = pass();
        assertTrue(ran.out().contains("\nstatus/live the control's answer has no count of rows: {\"status_rows\":null}"), ran.out());
        assertTrue(passes().getFirst().contains(" page soldiers=2 status_rows=unread status/live=1"), passes().toString());
    }

    @Test
    void noRunIsNoPass() throws IOException {
        Ran ran = run("");
        assertEquals(1, ran.exit(), ran.toString());
        assertTrue(ran.err().contains("no build running"), ran.toString());
        assertEquals(List.of("2026-11-29T10:00:00Z - - error no run line in runs.log"), passes());
    }

    @Test
    void theFetchsStalenessIsSaidInTheLine() throws IOException {
        Files.writeString(dir.resolve("runs.log"), "field2 " + STARTED + " 2222bbbb 200\n");
        run("fetch failed");
        assertEquals(List.of("2026-11-29T10:00:00Z field2 2222bbbb quiet soldiers=2 status_rows=12; stale: fetch failed"), passes());
    }

    // The window, from pass.json.

    @Test
    void theFirstPassReadsFromTheRunsStartAndTheNextFromItsAt() throws IOException {
        pass();
        assertEquals(Map.of("live", "2026-11-29 09:00:00.000", "page/death", "2026-11-29 09:00:00.000", "page/fault",
                "2026-11-29 09:00:00.000", "page/sink-stopped", "2026-11-29 09:00:00.000"), since);
        later(Duration.ofHours(9));
        pass();
        assertEquals("2026-11-29 10:00:00.000", since.get("page/death"), "the gap read however long");
    }

    @Test
    void aStoreDownLeavesTheWindowWhereItWas() throws IOException {
        pass();
        store.put("live", new Reply(Outcome.NO_ANSWER, "", "no answer (exit 7): Failed to connect"));
        later(Duration.ofMinutes(30));
        pass();
        store.remove("live");
        store.put("live", new Reply(Outcome.ROWS, LIVE + "\n", ""));
        later(Duration.ofMinutes(30));
        pass();
        assertEquals("2026-11-29 10:00:00.000", since.get("page/death"), "the pass after the store's down reads from the last read whole");
    }

    /** A dig/ query added after pass.json exists reads from the last whole set, not from pass.json's first {@code from}. */
    @Test
    void aDigAddedLaterReadsFromTheLastWholeSet() throws IOException {
        pass();
        later(Duration.ofMinutes(30));
        pass();
        digs = List.of("dig/stuck");
        later(Duration.ofMinutes(210));
        pass();
        assertEquals("2026-11-29 10:00:00.000", since.get("dig/stuck"), "the whole set's last read, not the run's start");
    }

    /** With no whole set in pass.json, a dig/ query added later reads the whole set back, a page/ one from the last live read. */
    @Test
    void aDigAddedLaterWithNoWholeSetReadsTheWholeSetBack() throws IOException {
        Files.createDirectories(places().watch());
        Files.writeString(places().pass(), codec.pass(new PassRecord(Instant.parse("2026-11-28T10:00:00Z"),
                Map.of("live", Instant.parse("2026-11-29T09:30:00Z")), "field2", null, "page")));
        digs = List.of("dig/stuck");
        pass();
        assertEquals("2026-11-29 06:00:00.000", since.get("dig/stuck"));
        assertEquals("2026-11-29 09:30:00.000", since.get("page/death"));
    }

    /**
     * A page/ query added later, never asked on its first pass because the store stopped answering before it - the
     * control answered, so its set's window moved on - reads its rows from then on the next pass.
     */
    @Test
    void aPageAddedLaterThatTheStoreStoppedBeforeReadsItsRowsOnTheNextPass() throws IOException {
        pass();
        pages = List.of("page/death", "page/fault", "page/sink-stopped", "page/new");
        timed.put("page/new", Map.of(AT.plus(Duration.ofMinutes(15)), FAULT));
        store.put("page/death", new Reply(Outcome.NO_ANSWER, "", "no answer (exit 52): Empty reply from server"));
        later(Duration.ofMinutes(30));
        pass();
        assertFalse(since.containsKey("page/new"), "the store stopped before it");
        assertEquals(0, done(lastToken()));
        store.remove("page/death");
        later(Duration.ofMinutes(30));
        pass();
        assertEquals("2026-11-29 10:00:00.000", since.get("page/new"), "from its set's window when it was first meant to be asked");
        assertEquals(1, finding("page/new").count());
    }

    // The findings, the cap and the lock across passes.

    @Test
    void aBriefWritesTheSessionFirstThenTheFindingsThenItsFile() throws IOException {
        store.put("page/death", new Reply(Outcome.ROWS, DEATH + "\n", ""));
        Ran ran = pass();
        List<SessionRecord> ledger = ledger();
        assertEquals(1, ledger.size(), ledger.toString());
        Started started = (Started) ledger.getFirst();
        assertEquals("w-20261129T100000Z", started.token());
        assertEquals(List.of(started.token()), findings().stream().map(Finding::session).toList());
        assertEquals(ran.out(), Files.readString(places().brief(started.token())));
        assertTrue(Files.exists(places().pass()));
    }

    @Test
    void aDeathIsPagedOnceAndASecondHeldWhileTheSessionIsOpen() throws IOException {
        store.put("page/death", new Reply(Outcome.ROWS, DEATH + "\n", ""));
        assertTrue(pass().out().startsWith("PAGE: "));
        store.put("page/death", new Reply(Outcome.ROWS, "", ""));
        store.put("page/fault", new Reply(Outcome.ROWS, FAULT + "\n", ""));
        later(Duration.ofMinutes(30));
        assertEquals("", pass().out(), "one session at a time");
        assertTrue(passes().getLast().endsWith(" held soldiers=2 status_rows=12 page/fault=1 held=one-at-a-time"), passes().toString());
        assertEquals(0, done("w-20261129T100000Z"));
        store.put("page/fault", new Reply(Outcome.ROWS, "", ""));
        later(Duration.ofMinutes(30));
        Ran third = pass();
        assertTrue(third.out().contains("This pass saw nothing new") && third.out().contains("```\npage/fault " + FAULT + "\n```"),
                "the held fault briefed once the session ended, with the rows it was seen with: " + third.out());
        assertEquals(List.of("Started", "Ended", "Started"), ledger().stream().map(r -> r.getClass().getSimpleName()).toList());
    }

    @Test
    void aStandingFindingIsBriefedOnceADoubling() throws IOException {
        store.put("page/sink-stopped", new Reply(Outcome.ROWS, SINK + "\n", ""));
        StringBuilder verdicts = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            Ran ran = pass();
            verdicts.append(passes().getLast().split(" ")[3]).append(' ');
            if (ran.out().startsWith("PAGE: ")) {
                assertEquals(0, done(passes().getLast().replaceAll(".* brief=", "")));
            }
            later(Duration.ofMinutes(30));
        }
        assertEquals("page page known page ", verdicts.toString());
    }

    @Test
    void aSessionThatGivesNoDoneGoesStaleAndItsFindingIsTakenUpOnceMore() throws IOException {
        store.put("page/death", new Reply(Outcome.ROWS, DEATH + "\n", ""));
        pass();
        store.put("page/death", new Reply(Outcome.ROWS, "", ""));
        later(Duration.ofHours(3).plusMinutes(1));
        Ran retry = pass();
        assertTrue(retry.out().contains("w-20261129T100000Z went stale"), retry.out());
        later(Duration.ofHours(3).plusMinutes(1));
        assertEquals("", pass().out(), "never a third time");
        List<SessionRecord> ledger = ledger();
        assertEquals(List.of("Started", "Ended", "Started", "Ended"), ledger.stream().map(r -> r.getClass().getSimpleName()).toList());
        assertEquals("stale", ((Ended) ledger.getLast()).how());
    }

    /**
     * A death held, then given to a session that stalls past the death's fourth hour unseen, is kept while the session
     * is open and taken up once more when it goes stale; the fault beside it, dug by a session that ended done, is dropped.
     */
    @Test
    void aDeathHeldThenGivenToASessionThatStallsIsTakenUpOnceMorePastFourHoursUnseen() throws IOException {
        store.put("page/fault", new Reply(Outcome.ROWS, FAULT + "\n", ""));
        assertTrue(pass().out().startsWith("PAGE: "), passes().toString());
        store.put("page/fault", new Reply(Outcome.ROWS, "", ""));
        store.put("page/death", new Reply(Outcome.ROWS, DEATH + "\n", ""));
        later(Duration.ofMinutes(30));
        assertEquals("", pass().out(), "held behind the fault's session");
        store.put("page/death", new Reply(Outcome.ROWS, "", ""));
        assertEquals(0, done("w-20261129T100000Z"));
        later(Duration.ofMinutes(90));
        assertTrue(pass().out().startsWith("PAGE: "), passes().toString());
        later(Duration.ofMinutes(151));
        assertEquals("", pass().out(), "the death 4 h 01 unseen, its session open 2 h 31");
        assertEquals(List.of("page/death"), findings().stream().map(f -> f.print().assertion()).toList());
        later(Duration.ofMinutes(30));
        Ran retry = pass();
        assertTrue(retry.out().contains("w-20261129T120000Z went stale"), passes() + retry.out());
    }

    @Test
    void doneEndsAnOpenSessionAndRefusesAnyOther() throws IOException {
        store.put("page/death", new Reply(Outcome.ROWS, DEATH + "\n", ""));
        pass();
        assertEquals(1, done("w-19990101T000000Z"));
        assertEquals(0, done("w-20261129T100000Z"));
        assertEquals(1, done("w-20261129T100000Z"), "ended once");
        assertEquals(new Ended("w-20261129T100000Z", AT.plusSeconds(60), "done",
                "found it; spend unread: no Claude Code session recorded for w-20261129T100000Z to find its transcript by", null), ledger().getLast());
    }

    // A PAGE preempts a DIG session's lock (operator, 2026-12-01): at most one DIG and one PAGE open at once.

    private static final String STUCK = "{\"f_unit\":\"Alice\",\"f_cause\":\"held\",\"n\":\"1\","
            + "\"first_ts\":\"2026-11-29 09:50:00.000\",\"last_ts\":\"2026-11-29 10:00:00.000\",\"evidence\":{\"cell\":[\"1,64,2\"]}}";

    /** A DIG session opened by the first pass's whole set, then a death 30 minutes later: its tokens, DIG first. */
    private List<String> aDigOpenThenADeath() throws IOException {
        digs = List.of("dig/stuck");
        store.put("dig/stuck", new Reply(Outcome.ROWS, STUCK + "\n", ""));
        assertTrue(pass().out().startsWith("DIG: "), passes().toString());
        later(Duration.ofMinutes(30));
        store.put("page/death", new Reply(Outcome.ROWS, DEATH + "\n", ""));
        Ran page = pass();
        assertTrue(page.out().startsWith("PAGE: "), passes().toString());
        store.put("page/death", new Reply(Outcome.ROWS, "", ""));
        return List.of("w-20261129T100000Z", "w-20261129T103000Z");
    }

    @Test
    void aDeathWhileADigSessionIsOpenIsPagedAndEachEndsByItsOwnDone() throws IOException {
        List<String> tokens = aDigOpenThenADeath();
        assertEquals(tokens, SessionCap.open(ledger()).stream().map(Started::token).toList());
        assertEquals(List.of(Severity.DIG, Severity.PAGE), SessionCap.open(ledger()).stream().map(Started::severity).toList());
        assertEquals(0, done(tokens.get(1)));
        assertEquals(List.of(tokens.getFirst()), SessionCap.open(ledger()).stream().map(Started::token).toList());
        assertEquals(0, done(tokens.getFirst()));
        assertEquals(List.of(), SessionCap.open(ledger()));
    }

    @Test
    void aDigSessionAndAPageSessionGoneStaleAreBothClosedInOnePass() throws IOException {
        List<String> tokens = aDigOpenThenADeath();
        store.put("dig/stuck", new Reply(Outcome.ROWS, "", ""));
        later(Duration.ofHours(3).plusMinutes(1));
        pass();
        assertTrue(passes().getLast().contains(" stale=" + tokens.getFirst() + "," + tokens.get(1)), passes().getLast());
        List<String> closed = ledger().stream().filter(r -> r instanceof Ended e && e.how().equals("stale")).map(SessionRecord::token).toList();
        assertEquals(tokens, closed);
    }

    @Test
    void aSecondDeathWhileThePagesSessionIsOpenBesideADigIsHeld() throws IOException {
        aDigOpenThenADeath();
        later(Duration.ofMinutes(30));
        store.put("page/fault", new Reply(Outcome.ROWS, FAULT + "\n", ""));
        assertEquals("", pass().out());
        assertTrue(passes().getLast().endsWith(" page/fault=1 held=one-at-a-time"), passes().getLast());
    }

    // The token cap: a session's spend read from its transcripts at done and at a stale close.

    private static final String CLAUDE = "8b1c0f2e-1111-4222-8333-944455556666";

    /** The session's transcript, its brief naming {@code token}, its last turn's context {@code own}, and an agent's at {@code agent}. */
    private void transcript(String token, long own, long agent) throws IOException {
        Path session = dir.resolve("projects/C--mc-worktrees-launcher/" + CLAUDE + ".jsonl");
        Files.createDirectories(session.resolveSibling(CLAUDE + "/subagents"));
        Files.writeString(session, "{\"type\":\"user\",\"message\":{\"content\":\"PAGE: ...\\nThis session is " + token + ".\\n\"}}\n" + turn(own));
        Files.writeString(session.resolveSibling(CLAUDE + "/subagents/agent-a1.jsonl"), turn(agent));
    }

    private static String turn(long context) {
        return "{\"type\":\"assistant\",\"message\":{\"id\":\"m\",\"usage\":{\"input_tokens\":0,\"cache_creation_input_tokens\":0,"
                + "\"cache_read_input_tokens\":" + context + ",\"output_tokens\":0}}}\n";
    }

    @Test
    void aBriefsSessionIsStartedNamingTheClaudeCodeSessionItRunsIn() throws IOException {
        claudeSession = CLAUDE;
        store.put("page/death", new Reply(Outcome.ROWS, DEATH + "\n", ""));
        pass();
        assertEquals(CLAUDE, ((Started) ledger().getFirst()).claudeSession());
        assertTrue(Files.readString(places().sessions()).contains("\"claudeSession\":\"" + CLAUDE + "\""));
    }

    @Test
    void doneRecordsTheSpendUnderTheCapAndAtIt() throws IOException {
        claudeSession = CLAUDE;
        store.put("page/death", new Reply(Outcome.ROWS, DEATH + "\n", ""));
        pass();
        transcript("w-20261129T100000Z", 300_000, 200_000);
        assertEquals(0, done("w-20261129T100000Z"));
        assertEquals(new Ended("w-20261129T100000Z", AT.plusSeconds(60), "done", "found it", 500_000L), ledger().getLast());
        later(Duration.ofMinutes(30));
        store.put("page/death", new Reply(Outcome.ROWS, "", ""));
        store.put("page/fault", new Reply(Outcome.ROWS, FAULT + "\n", ""));
        pass();
        transcript("w-20261129T103000Z", 300_000, 1_200_000);
        assertEquals(0, done("w-20261129T103000Z"));
        assertEquals(new Ended("w-20261129T103000Z", AT.plusSeconds(60).plus(Duration.ofMinutes(30)), "done", "found it", 1_500_000L),
                ledger().getLast());
    }

    @Test
    void aStaleCloseRecordsTheSpend() throws IOException {
        claudeSession = CLAUDE;
        store.put("page/death", new Reply(Outcome.ROWS, DEATH + "\n", ""));
        pass();
        transcript("w-20261129T100000Z", 1_000_000, 900_000);
        store.put("page/death", new Reply(Outcome.ROWS, "", ""));
        later(Duration.ofHours(3).plusMinutes(1));
        Ran retry = pass();
        assertTrue(retry.out().contains("w-20261129T100000Z went stale"), retry.out());
        Ended closed = (Ended) ledger().get(1);
        assertEquals(new Ended("w-20261129T100000Z", AT.plus(Duration.ofHours(3).plusMinutes(1)), "stale", "no done within 3 hours", 1_900_000L),
                closed);
    }

    /** A transcript that can't be found never holds the close: it is said, and the finding is taken up once more. */
    @Test
    void aStaleCloseWithNoTranscriptClosesSayingWhy() throws IOException {
        claudeSession = CLAUDE;
        store.put("page/death", new Reply(Outcome.ROWS, DEATH + "\n", ""));
        pass();
        store.put("page/death", new Reply(Outcome.ROWS, "", ""));
        later(Duration.ofHours(3).plusMinutes(1));
        Ran retry = pass();
        assertTrue(retry.out().contains("w-20261129T100000Z went stale"), retry.out());
        Ended closed = (Ended) ledger().get(1);
        assertEquals("stale", closed.how());
        assertEquals(null, closed.spent());
        assertTrue(closed.said().startsWith("no done within 3 hours; spend unread: no " + CLAUDE + ".jsonl in any project under "), closed.said());
    }

    @Test
    void spendSaysTheOpenSessionsSpend() throws IOException {
        claudeSession = CLAUDE;
        store.put("page/death", new Reply(Outcome.ROWS, DEATH + "\n", ""));
        pass();
        transcript("w-20261129T100000Z", 300_000, 200_000);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertEquals(0, new Sessions(places(), codec, clock, Duration.ofSeconds(5)).spend("w-20261129T100000Z",
                new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(new ByteArrayOutputStream())));
        assertEquals("go: spent 500000 of 1500000 - own 300000, agents 200000 (1)\n", out.toString(StandardCharsets.UTF_8));
    }

    @Test
    void anUnreadableLedgerIsAnErrorLineNamingIt() throws IOException {
        Files.createDirectories(places().launcher());
        Files.writeString(places().sessions(), "{\"type\":\"Started\"\n");
        Files.writeString(dir.resolve("runs.log"), "field2 " + STARTED + " 2222bbbb 200\n");
        Ran ran = run("");
        assertEquals(1, ran.exit(), ran.toString());
        assertTrue(ran.err().contains(places().sessions().toString()), ran.err());
        assertTrue(passes().getFirst().startsWith("2026-11-29T10:00:00Z field2 2222bbbb error sessions.jsonl unreadable"), passes().toString());
    }

    /** The token of the session the last pass's brief started. */
    private String lastToken() throws IOException {
        return passes().getLast().replaceAll(".* brief=", "").replaceAll("[ ;].*", "");
    }

    private Finding finding(String assertion) throws IOException {
        return findings().stream().filter(f -> f.print().assertion().equals(assertion)).findFirst().orElseThrow();
    }

    // The review's rows (first round).

    /** F1: a restart not offered because the build was young is offered once it is old enough, doubled or not. */
    @Test
    void aGarrisonDownTooSoonIsOfferedItsRestartOnceItsBuildIsOldEnough() throws IOException {
        status = new Status(503, "");
        Instant started = AT.minus(Duration.ofMinutes(10));
        assertTrue(pass(started).out().contains("under 45 minutes"));
        assertEquals(0, done(lastToken()));
        later(Duration.ofMinutes(30));
        Ran doubled = pass(started);
        assertTrue(doubled.out().contains("under 45 minutes") && !doubled.out().contains("offered then"), doubled.out());
        assertEquals(0, done(lastToken()));
        later(Duration.ofMinutes(30));
        Ran old = pass(started);
        assertTrue(old.out().contains("sh C:/the/main/checkout/tools/ops/deploy.sh"), "not doubled, and its restart never offered: " + old.out());
        assertEquals(0, done(lastToken()));
        later(Duration.ofMinutes(30));
        assertEquals("", pass(started).out(), "offered once: known until it doubles");
    }

    /** F1: a restart offered is said to have been at the doubling, and not offered again. */
    @Test
    void aGarrisonDownOfferedItsRestartIsNotOfferedItAgainAtADoubling() throws IOException {
        status = new Status(503, "");
        assertTrue(pass().out().contains("sh C:/the/main/checkout/tools/ops/deploy.sh"));
        assertEquals(0, done(lastToken()));
        later(Duration.ofMinutes(30));
        Ran doubled = pass();
        assertTrue(doubled.out().contains("offered then") && !doubled.out().contains("deploy.sh`"), doubled.out());
    }

    /** F2: a death a pass read while the store stopped answering another query is not read, nor paged, again. */
    @Test
    void aDeathReadInAPassTheStoreLeftPartWayIsPagedOnce() throws IOException {
        timed.put("page/death", Map.of(AT.minus(Duration.ofMinutes(20)), deathAt(AT.minus(Duration.ofMinutes(20)))));
        store.put("page/fault", new Reply(Outcome.NO_ANSWER, "", "no answer (exit 52): Empty reply from server"));
        assertTrue(pass().out().contains("death.attack.arrow"));
        assertEquals(0, done(lastToken()));
        store.remove("page/fault");
        later(Duration.ofMinutes(30));
        assertEquals("", pass().out());
        assertEquals(1, finding("page/death").count());
    }

    /** F2: a refused assertion keeps its own window while the others move on; answered again, its rows come once. */
    @Test
    void aRefusedAssertionKeepsItsOwnWindowAndTheOthersMoveOn() throws IOException {
        timed.put("page/death", Map.of(AT.minus(Duration.ofMinutes(20)), deathAt(AT.minus(Duration.ofMinutes(20)))));
        timed.put("page/fault", Map.of(AT.minus(Duration.ofMinutes(15)), FAULT));
        store.put("page/fault", new Reply(Outcome.REFUSED, "", "refused, Code: 47: Unknown identifier"));
        for (int i = 0; i < 3; i++) {
            if (pass().out().startsWith("PAGE: ")) {
                assertEquals(0, done(lastToken()));
            }
            later(Duration.ofMinutes(30));
        }
        assertEquals(1, finding("page/death").count(), "the death read once while the fault was refused");
        store.remove("page/fault");
        Ran answered = pass();
        assertTrue(answered.out().contains("NullPointerException at Digger.dig"), answered.out());
        assertEquals("2026-11-29 09:00:00.000", since.get("page/fault"), "the fault read from its own last answer, the run's start");
        assertEquals(0, done(lastToken()));
        later(Duration.ofMinutes(30));
        pass();
        assertEquals(1, finding("page/fault").count());
    }

    /** F3: a finding held while a session was open is briefed with the rows it was last seen with. */
    @Test
    void aHeldFindingsBriefFencesTheRowsItWasLastSeenWith() throws IOException {
        store.put("page/fault", new Reply(Outcome.ROWS, FAULT + "\n", ""));
        pass();
        String first = lastToken();
        store.put("page/fault", new Reply(Outcome.ROWS, "", ""));
        store.put("page/death", new Reply(Outcome.ROWS, DEATH + "\n", ""));
        later(Duration.ofMinutes(30));
        assertEquals("", pass().out());
        assertEquals(0, done(first));
        store.put("page/death", new Reply(Outcome.ROWS, "", ""));
        later(Duration.ofMinutes(30));
        Ran held = pass();
        assertTrue(held.out().contains("```\npage/death " + DEATH + "\n```"), held.out());
    }

    /** F3: a stale session's findings are taken up with the rows they were given with. */
    @Test
    void aStaleRetrysBriefFencesTheRowsItWasGiven() throws IOException {
        store.put("page/death", new Reply(Outcome.ROWS, DEATH + "\n", ""));
        pass();
        store.put("page/death", new Reply(Outcome.ROWS, "", ""));
        later(Duration.ofHours(3).plusMinutes(1));
        Ran retry = pass();
        assertTrue(retry.out().contains("went stale") && retry.out().contains("```\npage/death " + DEATH + "\n```"), retry.out());
    }

    /** F4: with no pass.json, the first pass reads from the last C1 pass that read the whole store, within 7 days. */
    @Test
    void theFirstPassAfterC1ReadsFromC1sLastWholePass() throws IOException {
        Files.createDirectories(places().watch());
        Files.writeString(places().passes(), "2026-11-20T10:00:00Z field1 1111aaaa quiet soldiers=2 status_rows=9\n"
                + "2026-11-29T08:00:00Z field2 2222bbbb quiet soldiers=2 status_rows=12\n"
                + "2026-11-29T08:30:00Z field2 2222bbbb page soldiers=2 status_rows=12 page/death=1\n"
                + "2026-11-29T09:00:00Z field2 2222bbbb page soldiers=2 status_rows=unread store/clickhouse=1\n"
                + "2026-11-29T09:30:00Z field2 2222bbbb error /status unreadable\n");
        pass(Instant.parse("2026-11-28T09:00:00Z"));
        assertEquals("2026-11-29 08:30:00.000", since.get("page/death"));
        assertEquals("2026-11-29 08:30:00.000", since.get("live"));
    }

    /** F4: a C1 pass older than 7 days seeds nothing: the first pass reads from the run's start. */
    @Test
    void aC1PassOlderThanSevenDaysSeedsNothing() throws IOException {
        Files.createDirectories(places().watch());
        Files.writeString(places().passes(), "2026-11-20T10:00:00Z field1 1111aaaa quiet soldiers=2 status_rows=9\n");
        pass();
        assertEquals("2026-11-29 09:00:00.000", since.get("page/death"));
    }

    /** A runs.log that can't be read is no pass: 1, said, and an error line. */
    @Test
    void anUnreadableRunsLogIsAnErrorLine() throws IOException {
        Files.createDirectories(dir.resolve("runs.log"));
        Ran ran = run("");
        assertEquals(1, ran.exit(), ran.toString());
        assertTrue(passes().getFirst().startsWith("2026-11-29T10:00:00Z - - error runs.log unreadable"), passes().toString());
    }

    /** A pass that waited for launch.lock reads at the time it got it, not the time it asked. */
    @Test
    void aPassTakesItsTimeOnceItHoldsTheLock() throws Exception {
        Files.writeString(dir.resolve("runs.log"), "field2 " + STARTED + " 2222bbbb 200\n");
        LaunchLock.Held held = LaunchLock.acquire(places().lock(), Duration.ofSeconds(1)).orElseThrow();
        CompletableFuture<Ran> waiting = CompletableFuture.supplyAsync(() -> run(""));
        Thread.sleep(600);
        later(Duration.ofMinutes(10));
        held.close();
        assertEquals(0, waiting.get().exit());
        assertTrue(passes().getFirst().startsWith("2026-11-29T10:10:00Z "), passes().toString());
    }
}
