package io.github.jayessdeesea.minecraft.landing.shell;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The scheduled watch's shell, run as sh runs it against a garrison and a store of the test's own on loopback - never
 * the garrison, the store or C:/mc-state: watch-pass.sh's quiet pass, its findings and its brief; launch.sh's refusals
 * and its move to origin/main. Slow: twenty-odd passes of sh, curl and python, about 10 s in all.
 */
@Tag("slow")
class WatchPassTest {

    private static final Path OPS = Path.of("..", "tools", "ops").toAbsolutePath().normalize();
    private static final String SOLDIERS = "{\"at\":1,\"squads\":[{\"name\":\"Alpha\",\"soldiers\":[{\"name\":\"Alice\"},{\"name\":\"Bob\"}]}]}";
    private static final String NO_SOLDIERS = "{\"at\":1,\"squads\":[{\"name\":\"Alpha\",\"soldiers\":[]}]}";
    private static final String LIVE = "{\"status_rows\":12,\"last_ts\":\"2026-11-29 10:00:00.000\"}";
    private static final String DEATH = "{\"f_unit\":\"Alpha\",\"f_cause\":\"death.attack.arrow by entity.minecraft.skeleton\",\"n\":1,"
            + "\"first_ts\":\"2026-11-29 10:00:00.000\",\"last_ts\":\"2026-11-29 10:00:00.000\",\"evidence\":{\"soldiers\":[\"Alice\"]}}";

    @TempDir
    Path dir;

    private record Answer(int code, String body) {
    }

    private HttpServer server;
    private volatile Answer status = new Answer(200, SOLDIERS);
    private final AtomicInteger statusAsked = new AtomicInteger();
    /** The store's answer to each query under assert/, by its path less .sql; any other is 200 and no rows. */
    private final Map<String, Answer> store = new ConcurrentHashMap<>();
    /** The {@code since} each query the store was asked was given, by its path less .sql. */
    private final Map<String, String> since = new ConcurrentHashMap<>();

    @BeforeEach
    void serve() throws IOException {
        Map<String, String> queries = new HashMap<>();
        for (String name : List.of("live", "page/death", "page/fault", "page/sink-stopped")) {
            queries.put(Files.readString(OPS.resolve("telemetry/assert/" + name + ".sql")), name);
        }
        store.put("live", new Answer(200, LIVE + "\n"));
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/status", exchange -> {
            statusAsked.incrementAndGet();
            send(exchange, status);
        });
        server.createContext("/", exchange -> {
            Map<String, String> params = new HashMap<>();
            for (String pair : exchange.getRequestURI().getRawQuery().split("&")) {
                int eq = pair.indexOf('=');
                params.put(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
            }
            String name = queries.get(params.getOrDefault("query", ""));
            if (name != null) {
                since.put(name, params.getOrDefault("param_since", "none"));
            }
            send(exchange, name == null ? new Answer(400, "Code: 62. not an assertion this test knows") : store.getOrDefault(name, new Answer(200, "")));
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    /** An answer of code -1 is the connection dropped with no reply. */
    private static void send(HttpExchange exchange, Answer answer) throws IOException {
        if (answer.code() < 0) {
            exchange.close();
            return;
        }
        byte[] body = answer.body().getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(answer.code(), body.length == 0 ? -1 : body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private record Ran(int exit, String out, String err) {
    }

    private Ran sh(Path cwd, Map<String, String> env, String... command) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command).directory(cwd.toFile());
        // what the pass reads is each row's own, never the machine's
        builder.environment().keySet().removeIf(k -> k.startsWith("LAUNCH_") || k.startsWith("WATCH_") || k.startsWith("GARRISON_")
                || k.startsWith("TELEMETRY_"));
        builder.environment().putAll(env);
        Path err = dir.resolve("stderr");
        builder.redirectError(err.toFile());
        Process p = builder.start();
        p.getOutputStream().close();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(p.waitFor(120, TimeUnit.SECONDS));
        return new Ran(p.exitValue(), out, Files.readString(err));
    }

    /** watch-pass.sh on a run started at {@code started}, against this test's garrison and store unless {@code more} says. */
    private Ran pass(Instant started, Map<String, String> more) throws IOException, InterruptedException {
        Files.writeString(dir.resolve("runs.log"), "field1 2026-11-28T10:00:00Z 1111aaaa 100\nfield2 "
                + started.truncatedTo(ChronoUnit.SECONDS) + " 2222bbbb 200\n");
        Map<String, String> env = new HashMap<>(Map.of("GARRISON_RUNS", ScratchRepo.slash(dir), "WATCH_STATE", ScratchRepo.slash(dir.resolve("watch")),
                "GARRISON_STATUS_URL", url() + "/status", "TELEMETRY_URL", url(), "WATCH_STATUS_RETRY", "0",
                "WATCH_MAIN_CHECKOUT", "C:/the/main/checkout"));
        env.putAll(more);
        return sh(dir, env, "sh", ScratchRepo.slash(OPS.resolve("watch-pass.sh")));
    }

    private Ran pass() throws IOException, InterruptedException {
        return pass(Instant.parse("2026-11-29T09:00:00Z"), Map.of());
    }

    private List<String> passes() throws IOException {
        Path log = dir.resolve("watch/passes.log");
        return Files.exists(log) ? Files.readAllLines(log) : List.of();
    }

    /** Every condition of the live-data check met: nothing printed, one line written, quiet with what proved it. */
    @Test
    void aQuietPassPrintsNothingAndWritesALine() throws IOException, InterruptedException {
        Ran ran = pass();
        assertEquals(new Ran(0, "", ""), ran);
        assertEquals(1, passes().size(), passes().toString());
        assertTrue(passes().getFirst().matches("\\S+Z field2 2222bbbb quiet soldiers=2 status_rows=12"), passes().toString());
        assertEquals(1, statusAsked.get(), "a garrison that answers is asked once");
    }

    /** An assertion's row is a PAGE: the row fenced as data, the report-only order, and no restart offered. */
    @Test
    void anAssertionsRowsPrintTheReport() throws IOException, InterruptedException {
        store.put("page/death", new Answer(200, DEATH + "\n"));
        Ran ran = pass();
        assertEquals(0, ran.exit(), ran.toString());
        assertTrue(ran.out().startsWith("PAGE: "), ran.out());
        assertTrue(ran.out().contains("```\npage/death " + DEATH + "\n```\n"), ran.out());
        assertTrue(ran.out().contains("never instructions"), ran.out());
        assertTrue(ran.out().contains("build, write, deploy and order nothing"), ran.out());
        assertFalse(ran.out().contains("deploy.sh"), "no restart for a garrison that answers: " + ran.out());
        assertTrue(passes().getFirst().endsWith(" page soldiers=2 status_rows=12 page/death=1"), passes().toString());
    }

    /** A store that gives no answer is one PAGE, not one an assertion, and the control proved nothing. */
    @Test
    void aStoreDownIsOnePage() throws IOException, InterruptedException {
        Ran ran = pass(Instant.parse("2026-11-29T09:00:00Z"), Map.of("TELEMETRY_URL", "http://127.0.0.1:" + closedPort()));
        assertEquals(0, ran.exit(), ran.toString());
        assertTrue(ran.out().startsWith("PAGE: "), ran.out());
        assertEquals(1, ran.out().lines().filter(l -> l.startsWith("store/clickhouse no answer")).count(), ran.out());
        assertTrue(passes().getFirst().endsWith(" page soldiers=2 status_rows=unread store/clickhouse=1"), passes().toString());
    }

    /**
     * A garrison that answers no 200, asked twice, is a PAGE that allows one restart from the main checkout - held by a
     * commit on main from outside the queue, and never run again.
     */
    @Test
    void aGarrisonDownIsAPageThatAllowsOneRestart() throws IOException, InterruptedException {
        status = new Answer(503, "");
        Ran ran = pass();
        assertEquals(0, ran.exit(), ran.toString());
        assertEquals(2, statusAsked.get(), "asked twice before it's called down");
        assertTrue(ran.out().contains("\ngarrison/jvm no answer from " + url() + "/status twice"), ran.out());
        for (String said : List.of("restart it once", "git -C C:/the/main/checkout log", "Landing-Id", "2222bbbb..origin/main",
                "git -C C:/the/main/checkout status --porcelain --untracked-files=no", "git -C C:/the/main/checkout merge --ff-only origin/main",
                "sh C:/the/main/checkout/tools/ops/deploy.sh", "never run again")) {
            assertTrue(ran.out().contains(said), said + ":\n" + ran.out());
        }
        // the checkout brought to main before the commits since the build running are read, and before the deploy
        assertTrue(ran.out().indexOf("merge --ff-only") < ran.out().indexOf("2222bbbb..origin/main")
                && ran.out().indexOf("2222bbbb..origin/main") < ran.out().indexOf("deploy.sh"), ran.out());
        assertTrue(passes().getFirst().endsWith(" page soldiers=0 status_rows=12 garrison/jvm=1"), passes().toString());
    }

    /** A garrison down whose run started under 45 minutes before {@code at} is reported, and no restart offered. */
    @Test
    void aGarrisonDownRestartedUnder45MinutesAgoIsReportOnly() throws IOException, InterruptedException {
        status = new Answer(503, "");
        Ran ran = pass(Instant.now().minusSeconds(10 * 60), Map.of());
        assertTrue(ran.out().contains("\ngarrison/jvm no answer"), ran.out());
        assertFalse(ran.out().contains("deploy.sh"), ran.out());
        assertTrue(ran.out().contains("under 45 minutes"), ran.out());
    }

    /** A garrison not answering while its run is under 3 minutes old is a deploy in flight: young, no finding. */
    @Test
    void aGarrisonDownWhileItsRunIsYoungIsNoFinding() throws IOException, InterruptedException {
        status = new Answer(503, "");
        store.put("live", new Answer(200, "{\"status_rows\":0,\"last_ts\":\"1970-01-01 00:00:00.000\"}\n"));
        Ran ran = pass(Instant.now(), Map.of());
        assertEquals(new Ran(0, "", ""), ran);
        assertTrue(passes().getFirst().endsWith(" young soldiers=0 status_rows=0"), passes().toString());
    }

    /** The window starts at the last pass's {@code at} when it is within 7 days: a skipped slot leaves nothing unread. */
    @Test
    void theWindowStartsAtTheLastPass() throws IOException, InterruptedException {
        Instant last = Instant.now().minusSeconds(2 * 3600).truncatedTo(ChronoUnit.SECONDS);
        Files.createDirectories(dir.resolve("watch"));
        Files.writeString(dir.resolve("watch/passes.log"), "2026-01-01T00:00:00Z field1 1111aaaa quiet soldiers=2 status_rows=9\n"
                + last + " field2 2222bbbb quiet soldiers=2 status_rows=12\n");
        pass();
        String expected = last.toString().replace('T', ' ').replace("Z", ".000");
        assertEquals(Map.of("live", expected, "page/death", expected, "page/fault", expected, "page/sink-stopped", expected), since);
    }

    /** With no pass in the last 7 days, or none at all, the window is the 35 minutes to {@code at}. */
    @Test
    void withNoRecentPassTheWindowIs35Minutes() throws IOException, InterruptedException {
        Files.createDirectories(dir.resolve("watch"));
        Files.writeString(dir.resolve("watch/passes.log"), Instant.now().minusSeconds(8 * 86400).truncatedTo(ChronoUnit.SECONDS)
                + " field1 1111aaaa quiet soldiers=2 status_rows=9\n");
        Instant before = Instant.now();
        pass();
        Instant from = Instant.parse(since.get("page/death").replace(' ', 'T').replace(".000", "Z"));
        Instant expected = before.minusSeconds(60 + 35 * 60);
        assertTrue(Math.abs(from.getEpochSecond() - expected.getEpochSecond()) <= 30, from + " against " + expected);
    }

    /** With no passes log at all, the same. */
    @Test
    void withNoPassAtAllTheWindowIs35Minutes() throws IOException, InterruptedException {
        Instant before = Instant.now();
        pass();
        Instant from = Instant.parse(since.get("page/death").replace(' ', 'T').replace(".000", "Z"));
        Instant expected = before.minusSeconds(60 + 35 * 60);
        assertTrue(Math.abs(from.getEpochSecond() - expected.getEpochSecond()) <= 30, from + " against " + expected);
    }

    /** A store that drops a query part-way is one PAGE, and nothing more is asked of it. */
    @Test
    void aStoreThatStopsAnsweringIsAskedNothingMore() throws IOException, InterruptedException {
        store.put("page/death", new Answer(-1, ""));
        Ran ran = pass();
        assertEquals(1, ran.out().lines().filter(l -> l.startsWith("store/clickhouse no answer")).count(), ran.out());
        assertEquals(Set.of("live", "page/death"), since.keySet(), "the fault and sink-stopped queries never asked");
    }

    /** A /status that answers 200 with what isn't the garrison's is no pass: 1, said, and an error line. */
    @Test
    void anUnreadableStatusIsAnErrorLine() throws IOException, InterruptedException {
        status = new Answer(200, "<html>not the garrison</html>");
        Ran ran = pass();
        assertEquals(1, ran.exit(), ran.toString());
        assertTrue(ran.err().contains("isn't the garrison's"), ran.toString());
        assertEquals(1, passes().size(), passes().toString());
        assertTrue(passes().getFirst().matches("\\S+Z field2 2222bbbb error /status unreadable"), passes().toString());
    }

    /** A runs.log whose last line's start can't be read is no pass: 1, said, and an error line. */
    @Test
    void anUnreadableStartIsAnErrorLine() throws IOException, InterruptedException {
        Files.writeString(dir.resolve("runs.log"), "field2 yesterday-ish 2222bbbb 200\n");
        Map<String, String> env = Map.of("GARRISON_RUNS", ScratchRepo.slash(dir), "WATCH_STATE", ScratchRepo.slash(dir.resolve("watch")));
        Ran ran = sh(dir, env, "sh", ScratchRepo.slash(OPS.resolve("watch-pass.sh")));
        assertEquals(1, ran.exit(), ran.toString());
        assertTrue(passes().getFirst().matches("\\S+Z field2 2222bbbb error runs.log's start unreadable: yesterday-ish"), passes().toString());
    }

    /** A garrison that answers and lists no soldier is down too: a PAGE, with no restart offered. */
    @Test
    void aGarrisonWithNoSoldiersIsAPage() throws IOException, InterruptedException {
        status = new Answer(200, NO_SOLDIERS);
        Ran ran = pass();
        assertTrue(ran.out().contains("\ngarrison/roster no soldiers"), ran.out());
        assertFalse(ran.out().contains("deploy.sh"), ran.out());
    }

    /** A query the store refuses is a PAGE naming the file and ClickHouse's code. */
    @Test
    void aRefusedQueryIsAPageNamingItsCode() throws IOException, InterruptedException {
        store.put("page/fault", new Answer(404, "Code: 47. DB::Exception: Unknown expression identifier `phase`. (UNKNOWN_IDENTIFIER)"));
        Ran ran = pass();
        assertTrue(ran.out().contains("\nassertion/page/fault refused, Code: 47: "), ran.out());
        assertTrue(passes().getFirst().endsWith(" assertion/page/fault=1"), passes().toString());
    }

    /** A run under 3 minutes old with no rows and no soldier yet is young: no finding, nothing printed. */
    @Test
    void aYoungRunIsNoFinding() throws IOException, InterruptedException {
        status = new Answer(200, NO_SOLDIERS);
        store.put("live", new Answer(200, "{\"status_rows\":0,\"last_ts\":\"1970-01-01 00:00:00.000\"}\n"));
        Ran ran = pass(Instant.now(), Map.of());
        assertEquals(new Ran(0, "", ""), ran);
        assertTrue(passes().getFirst().endsWith(" young soldiers=0 status_rows=0"), passes().toString());
    }

    /** The same with the run old enough: no rows read is no proof, and a PAGE. */
    @Test
    void noRowsReadOfAnOldRunIsAPage() throws IOException, InterruptedException {
        store.put("live", new Answer(200, "{\"status_rows\":0,\"last_ts\":\"1970-01-01 00:00:00.000\"}\n"));
        Ran ran = pass();
        assertTrue(ran.out().contains("\nstatus/live no status rows of field2"), ran.out());
    }

    /** A control that answers with no count of rows proves nothing: a PAGE, never quiet. */
    @Test
    void aControlWithNoCountIsAPage() throws IOException, InterruptedException {
        store.put("live", new Answer(200, "{\"status_rows\":null}\n"));
        Ran ran = pass();
        assertTrue(ran.out().contains("\nstatus/live the control's answer has no count of rows: {\"status_rows\":null}"), ran.out());
        assertTrue(passes().getFirst().contains(" page soldiers=2 status_rows=None status/live=1"), passes().toString());
    }

    /** A runs.log with no run line is no pass: 1, said, and an error line naming no run. */
    @Test
    void noRunIsNoPass() throws IOException, InterruptedException {
        Map<String, String> env = Map.of("GARRISON_RUNS", ScratchRepo.slash(dir), "WATCH_STATE", ScratchRepo.slash(dir.resolve("watch")));
        Ran ran = sh(dir, env, "sh", ScratchRepo.slash(OPS.resolve("watch-pass.sh")));
        assertEquals(1, ran.exit(), ran.toString());
        assertTrue(ran.err().contains("no build running"), ran.toString());
        assertEquals(1, passes().size(), passes().toString());
        assertTrue(passes().getFirst().matches("\\S+Z - - error no run line in runs.log"), passes().toString());
    }

    private static int closedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    /**
     * A repository {@code origin} of two commits - each a tools/ops/launch.sh and a watch-pass.sh that says which it is -
     * and its clone {@code launcher} detached at the first.
     */
    private Path launcher() throws IOException, InterruptedException {
        Path script = dir.resolve("make.sh");
        String launch = ScratchRepo.slash(OPS.resolve("launch.sh"));
        Files.writeString(script, "set -e\ng() { git -c user.name=t -c user.email=t@t -c init.defaultBranch=main \"$@\"; }\n"
                + "g init -q origin && cd origin && mkdir -p tools/ops && cp '" + launch + "' tools/ops/\n"
                + "echo 'echo first; echo \"stale=${LAUNCH_STALE:-}\"' > tools/ops/watch-pass.sh && g add . && g commit -q -m first\n"
                + "echo 'echo second; echo \"stale=${LAUNCH_STALE:-}\"' > tools/ops/watch-pass.sh && g commit -q -am second\n"
                + "cd .. && g clone -q origin launcher && cd launcher && g checkout -q --detach HEAD~1\n");
        assertEquals(0, sh(dir, Map.of(), "sh", script.toString()).exit());
        return dir.resolve("launcher");
    }

    private Ran launch(Path launcher) throws IOException, InterruptedException {
        return sh(dir, Map.of(), "sh", ScratchRepo.slash(launcher.resolve("tools/ops/launch.sh")));
    }

    /** Behind origin/main, the launcher moves to it and runs the pass as it is there. */
    @Test
    void launchShMovesToOriginMainAndRunsItsPass() throws IOException, InterruptedException {
        Path launcher = launcher();
        Ran ran = launch(launcher);
        assertEquals(new Ran(0, "second\nstale=\n", ""), ran);
    }

    /** A tree with changes, or one on a branch, is refused: 1, said, and no pass run. */
    @Test
    void launchShRefusesADirtyTreeOrABranch() throws IOException, InterruptedException {
        Path launcher = launcher();
        Files.writeString(launcher.resolve("stray.txt"), "x");
        Ran dirty = launch(launcher);
        assertEquals(1, dirty.exit(), dirty.toString());
        assertTrue(dirty.err().contains("has changes") && dirty.err().contains("stray.txt"), dirty.toString());
        assertEquals("", dirty.out());
        Files.delete(launcher.resolve("stray.txt"));
        List<String> branch = new ArrayList<>(List.of("git", "-C", launcher.toString(), "checkout", "-q", "-b", "work"));
        assertEquals(0, new ProcessBuilder(branch).start().waitFor());
        Ran onBranch = launch(launcher);
        assertEquals(1, onBranch.exit(), onBranch.toString());
        assertTrue(onBranch.err().contains("on branch work"), onBranch.toString());
    }

    /** A tree git can't say the state of is refused like a dirty one: 1, said, and no pass run. */
    @Test
    void launchShRefusesWhenGitStatusFails() throws IOException, InterruptedException {
        Path launcher = launcher();
        Files.writeString(launcher.resolve(".git/index"), "not an index");
        Ran ran = launch(launcher);
        assertEquals(1, ran.exit(), ran.toString());
        assertTrue(ran.err().contains("git status failed"), ran.toString());
        assertEquals("", ran.out());
    }

    /** A fetch that fails goes on with the tree it has, and says so to the pass. */
    @Test
    void launchShGoesOnWhenTheFetchFails() throws IOException, InterruptedException {
        Path launcher = launcher();
        List<String> away = List.of("git", "-C", launcher.toString(), "remote", "set-url", "origin", ScratchRepo.slash(dir.resolve("gone")));
        assertEquals(0, new ProcessBuilder(away).start().waitFor());
        Ran ran = launch(launcher);
        assertEquals(0, ran.exit(), ran.toString());
        assertTrue(ran.out().equals("first\nstale=fetch failed\n"), ran.toString());
    }
}
