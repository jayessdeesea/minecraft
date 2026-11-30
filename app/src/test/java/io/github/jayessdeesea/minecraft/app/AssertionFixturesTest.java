package io.github.jayessdeesea.minecraft.app;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The watch's assertions (tools/ops/telemetry/assert/) against rows each must flag and rows each must pass, in
 * clickhouse-local built from the app's own schema files as {@link Telemetry#schema()} reads them - so a change of
 * the schema that breaks an assertion fails that change's verify. One {@code docker run} of compose.yaml's ClickHouse
 * image for the class, the whole script on its stdin; Docker not answering fails the class, naming Docker Desktop.
 * Fixtures are dated 2099: a row dated in the past is dropped by the tables' TTL within seconds.
 */
class AssertionFixturesTest {

    private static final Path ASSERT = Path.of("..", "tools", "ops", "telemetry", "assert");
    private static final Path COMPOSE = Path.of("..", "compose.yaml");
    private static final Duration DOCKER_WAIT = Duration.ofSeconds(120);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss.SSS").withZone(ZoneOffset.UTC);
    /** The store's clock, called however it's spelt. */
    private static final Pattern CLOCK = Pattern.compile("\\b(now|now64|today|yesterday)\\s*\\(|\\bcurrent_timestamp\\b", Pattern.CASE_INSENSITIVE);
    private static final Set<String> FINDING =Set.of("f_unit", "f_cause", "n", "first_ts", "last_ts", "evidence");

    private static final Instant T0 = Instant.parse("2099-01-01T00:00:00Z");
    private static final Instant AT = T0.plus(Duration.ofMinutes(35));
    private static final String RUN = "field2";
    private static final String BEFORE = "field1";
    private static final String ARROW = "death.attack.arrow";
    private static final String SKELETON = "entity.minecraft.skeleton";
    private static final String SIG = "IllegalStateException at Digger.next:88";

    /** The five parameters every assertion is given. */
    private record Params(String run, Instant started, Instant since, Instant at, int soldiers) {
        static final Params USUAL = new Params(RUN, T0.minus(Duration.ofHours(1)), T0, AT, 6);

        Params soldiers(int n) {
            return new Params(run, started, since, at, n);
        }

        Params started(Instant when) {
            return new Params(run, when, since, at, soldiers);
        }

        Map<String, String> values() {
            return Map.of("run", run, "started", STAMP.format(started), "since", STAMP.format(since), "at", STAMP.format(at),
                    "soldiers", String.valueOf(soldiers));
        }
    }

    /** A row of {@code table}, by column name. */
    private record Row(String table, Map<String, Object> values) {
    }

    /**
     * One fixture: {@code rows} in an empty store, {@code assertion} (its path under assert/, less .sql) run with
     * {@code params}; {@code expect} its rows in order, each the columns named - none for a case it must pass.
     */
    private record Case(String name, String assertion, Params params, List<Row> rows, List<Map<String, Object>> expect) {
        boolean flags() {
            return !expect.isEmpty();
        }
    }

    private static Row death(Instant ts, String run, String unit, String squad, String key, String killer) {
        return incident(ts, run, unit, squad, "death", key, killer, 0, Map.of());
    }

    private static Row fault(Instant ts, String task, String signature, String phase, long heldMs) {
        return incident(ts, RUN, "PL", "", "fault", task, signature, heldMs, Map.of("phase", phase, "count", 1));
    }

    private static Row incident(Instant ts, String run, String unit, String squad, String kind, String what, String cause, long heldMs,
                                Map<String, Object> detail) {
        try {
            return new Row("incident", Map.of("ts", STAMP.format(ts), "run", run, "unit", unit, "squad", squad, "kind", kind, "what", what,
                    "cause", cause, "held_ms", heldMs, "detail", JSON.writeValueAsString(detail)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Row status(Instant ts, String run) {
        return new Row("status", Map.of("ts", STAMP.format(ts), "run", run, "unit", "Alice", "squad", "Alpha"));
    }

    private static Map<String, Object> found(String unit, String cause, int n) {
        return Map.of("f_unit", unit, "f_cause", cause, "n", n);
    }

    private static Map<String, Object> found(String unit, String cause, int n, Map<String, List<String>> evidence) {
        return Map.of("f_unit", unit, "f_cause", cause, "n", n, "evidence", evidence);
    }

    private static Instant in(int minutes) {
        return T0.plus(Duration.ofMinutes(minutes));
    }

    private static Instant ago(int seconds) {
        return AT.minusSeconds(seconds);
    }

    private static final String BY_SKELETON = ARROW + " by " + SKELETON;
    private static final String STOPPED = "no rows from the build running";

    private static final List<Case> CASES = List.of(
            // death: flagged
            new Case("death-one-in-the-window", "page/death", Params.USUAL, List.of(death(in(10), RUN, "Alice", "Alpha", ARROW, SKELETON)),
                    List.of(found("Alpha", BY_SKELETON, 1, Map.of("soldiers", List.of("Alice"), "runs", List.of(RUN))))),
            new Case("death-two-of-a-squad-to-one-killer", "page/death", Params.USUAL,
                    List.of(death(in(10), RUN, "Bob", "Alpha", ARROW, SKELETON), death(in(12), RUN, "Alice", "Alpha", ARROW, SKELETON)),
                    List.of(Map.of("f_unit", "Alpha", "f_cause", BY_SKELETON, "n", 2, "first_ts", STAMP.format(in(10)), "last_ts", STAMP.format(in(12)),
                            "evidence", Map.of("soldiers", List.of("Alice", "Bob"), "runs", List.of(RUN))))),
            new Case("death-a-second-killer-a-second-row", "page/death", Params.USUAL,
                    List.of(death(in(10), RUN, "Alice", "Alpha", ARROW, SKELETON), death(in(11), RUN, "Bob", "Alpha", "death.attack.mob", "entity.minecraft.zombie")),
                    List.of(found("Alpha", BY_SKELETON, 1), found("Alpha", "death.attack.mob by entity.minecraft.zombie", 1))),
            new Case("death-of-the-run-before-inside-the-window", "page/death", Params.USUAL, List.of(death(in(1), BEFORE, "Alice", "Alpha", ARROW, SKELETON)),
                    List.of(found("Alpha", BY_SKELETON, 1, Map.of("soldiers", List.of("Alice"), "runs", List.of(BEFORE))))),
            new Case("death-of-a-soldier-with-no-squad", "page/death", Params.USUAL, List.of(death(in(10), RUN, "Hal", "", ARROW, SKELETON)),
                    List.of(found("Hal", BY_SKELETON, 1))),
            // death: passed
            new Case("death-at-exactly-since", "page/death", Params.USUAL, List.of(death(T0, RUN, "Alice", "Alpha", ARROW, SKELETON)), List.of()),
            new Case("death-after-at", "page/death", Params.USUAL, List.of(death(AT.plusMillis(1), RUN, "Alice", "Alpha", ARROW, SKELETON)), List.of()),
            new Case("death-a-damage-row", "page/death", Params.USUAL,
                    List.of(incident(in(10), RUN, "Alice", "Alpha", "damage", "hurt", SKELETON, 0, Map.of())), List.of()),
            new Case("death-a-contact-row", "page/death", Params.USUAL,
                    List.of(incident(in(10), RUN, "Alice", "Alpha", "contact", "begun", "fight", 0, Map.of())), List.of()),
            // fault: flagged
            new Case("fault-a-failed-in-the-window", "page/fault", Params.USUAL, List.of(fault(in(10), "Alice's tick", SIG, "failed", 0)),
                    List.of(found("force", SIG, 1, Map.of("tasks", List.of("Alice's tick"), "runs", List.of(RUN))))),
            new Case("fault-one-signature-on-two-tasks", "page/fault", Params.USUAL,
                    List.of(fault(in(10), "Bob's tick", SIG, "failed", 0), fault(in(11), "Alice's tick", SIG, "failed", 0)),
                    List.of(found("force", SIG, 2, Map.of("tasks", List.of("Alice's tick", "Bob's tick"), "runs", List.of(RUN))))),
            new Case("fault-two-signatures-two-rows", "page/fault", Params.USUAL,
                    List.of(fault(in(10), "Alice's tick", SIG, "failed", 0), fault(in(11), "Alice's tick", "NullPointerException at Mason.lay:12", "failed", 0)),
                    List.of(found("force", SIG, 1), found("force", "NullPointerException at Mason.lay:12", 1))),
            // fault: passed
            new Case("fault-an-alarm-alone", "page/fault", Params.USUAL, List.of(fault(in(10), "Alice's tick", SIG, "alarm", 60_000)), List.of()),
            new Case("fault-a-recovered-alone-held-negative", "page/fault", Params.USUAL,
                    List.of(fault(in(10), "Alice's tick", SIG, "recovered", -5_000)), List.of()),
            new Case("fault-a-failed-after-at", "page/fault", Params.USUAL, List.of(fault(AT.plusMillis(1), "Alice's tick", SIG, "failed", 0)), List.of()),
            // sink-stopped: flagged
            new Case("sink-no-row-of-the-run", "page/sink-stopped", Params.USUAL, List.of(),
                    List.of(found("status", STOPPED, 1, Map.of("run", List.of(RUN), "last_status", List.of(), "fresh_runs", List.of())))),
            new Case("sink-its-last-3m1s-old-another-runs-fresh", "page/sink-stopped", Params.USUAL, List.of(status(ago(181), RUN), status(ago(5), BEFORE)),
                    List.of(Map.of("f_unit", "status", "f_cause", STOPPED, "n", 1, "first_ts", STAMP.format(ago(181)), "last_ts", STAMP.format(AT),
                            "evidence", Map.of("run", List.of(RUN), "last_status", List.of(STAMP.format(ago(181))), "fresh_runs", List.of(BEFORE))))),
            // a build started by hand writes under its own name while runs.log names another: a misnamed run, said as one
            new Case("sink-the-rows-fresh-under-another-name", "page/sink-stopped", Params.USUAL,
                    List.of(status(ago(5), "by-hand-20990101T000000Z"), status(ago(10), "by-hand-20990101T000000Z"), status(ago(200), "field0")),
                    List.of(found("status", STOPPED, 1, Map.of("run", List.of(RUN), "last_status", List.of(),
                            "fresh_runs", List.of("by-hand-20990101T000000Z"))))),
            // sink-stopped: passed
            new Case("sink-a-row-30s-old", "page/sink-stopped", Params.USUAL, List.of(status(ago(30), RUN)), List.of()),
            new Case("sink-no-soldiers", "page/sink-stopped", Params.USUAL.soldiers(0), List.of(), List.of()),
            new Case("sink-the-run-started-2m-before-at", "page/sink-stopped", Params.USUAL.started(ago(120)), List.of(), List.of()),
            // live: the control, one row always
            new Case("live-an-empty-table", "live", Params.USUAL, List.of(), List.of(Map.of("status_rows", 0))),
            new Case("live-counts-the-runs-rows-inside-5-minutes", "live", Params.USUAL,
                    List.of(status(ago(10), RUN), status(ago(299), RUN), status(ago(301), RUN), status(AT.plusMillis(1), RUN), status(ago(10), BEFORE)),
                    List.of(Map.of("status_rows", 2, "last_ts", STAMP.format(ago(10))))));

    /** The assertions: every file under page/ and dig/, by its path less .sql. */
    private static List<String> assertions() throws IOException {
        List<String> all = new ArrayList<>();
        for (String severity : List.of("page", "dig")) {
            Path dir = ASSERT.resolve(severity);
            if (Files.isDirectory(dir)) {
                try (Stream<Path> files = Files.list(dir)) {
                    files.map(f -> f.getFileName().toString()).filter(f -> f.endsWith(".sql")).sorted()
                            .forEach(f -> all.add(severity + "/" + f.substring(0, f.length() - ".sql".length())));
                }
            }
        }
        return all;
    }

    /** An assertion's one statement, as telemetry.sh sends it, less any trailing semicolon. */
    private static String query(String assertion) throws IOException {
        String sql = Files.readString(ASSERT.resolve(assertion + ".sql")).strip();
        sql = sql.endsWith(";") ? sql.substring(0, sql.length() - 1) : sql;
        assertFalse(sql.lines().filter(l -> !l.strip().startsWith("--")).anyMatch(l -> l.contains(";")), assertion + " holds one statement");
        return sql;
    }

    @Test
    void eachAssertionHasACaseItFlagsAndOneItPasses() throws IOException {
        List<String> assertions = assertions();
        assertFalse(assertions.isEmpty(), "assertions under " + ASSERT);
        for (String assertion : assertions) {
            assertTrue(CASES.stream().anyMatch(c -> c.assertion().equals(assertion) && c.flags()), assertion + " has a case it flags");
            assertTrue(CASES.stream().anyMatch(c -> c.assertion().equals(assertion) && !c.flags()), assertion + " has a case it passes");
        }
        for (Case c : CASES) {
            assertTrue(c.assertion().equals("live") || assertions.contains(c.assertion()), c.name() + " names an assertion there is");
        }
    }

    /** Whether {@code sql} reads the store's clock rather than {@code at}. */
    private static boolean readsTheClock(String sql) {
        return CLOCK.matcher(sql).find();
    }

    @Test
    void theClockCheckCatchesEveryForm() {
        for (String clock : List.of("now()", "now64(3)", "today()", "yesterday()", "NOW ()", "now64\t(3)", "CURRENT_TIMESTAMP",
                "current_timestamp()")) {
            assertTrue(readsTheClock("SELECT 1 WHERE ts > " + clock), clock);
        }
        for (String fine : List.of("{at:DateTime64(3, 'UTC')}", "known(x)", "snowfall", "max(ts)")) {
            assertFalse(readsTheClock("SELECT " + fine), fine);
        }
    }

    @Test
    void noAssertionReadsTheClock() throws IOException {
        try (Stream<Path> files = Files.walk(ASSERT)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".sql")).toList()) {
                assertFalse(readsTheClock(Files.readString(file)), file + " reads the clock: time is {at}");
            }
        }
    }

    @TempDir
    Path dir;

    @TestFactory
    List<DynamicTest> eachCaseAnswersAsItsTableSays() throws IOException, InterruptedException {
        Map<String, List<Map<String, Object>>> answers = run(script(), dir);
        List<DynamicTest> tests = new ArrayList<>();
        for (Case c : CASES) {
            tests.add(DynamicTest.dynamicTest(c.name(), () -> {
                assertTrue(answers.containsKey(c.name()), c.name() + " was run");
                List<Map<String, Object>> rows = answers.get(c.name());
                assertEquals(c.expect().size(), rows.size(), c.name() + ": " + rows);
                for (int i = 0; i < rows.size(); i++) {
                    Map<String, Object> row = rows.get(i);
                    c.expect().get(i).forEach((column, value) -> assertEquals(value, row.get(column), c.name() + " row " + row + ", " + column));
                }
            }));
        }
        tests.add(DynamicTest.dynamicTest("each-flagged-row-has-the-six-columns", () -> {
            for (Case c : CASES) {
                if (!c.assertion().equals("live")) {
                    for (Map<String, Object> row : answers.get(c.name())) {
                        assertEquals(FINDING, row.keySet(), c.name() + ": " + row);
                    }
                }
            }
        }));
        return tests;
    }

    /** The whole run: the schema in order, then for each case the tables emptied, its rows, its parameters, a marker and the assertion. */
    private static String script() throws IOException {
        StringBuilder script = new StringBuilder();
        for (SchemaFiles.File file : SchemaFiles.pending(Telemetry.schema(), Set.of())) {
            script.append(file.sql()).append(";\n");
        }
        for (Case c : CASES) {
            script.append("TRUNCATE ALL TABLES FROM force;\n");
            Map<String, List<Map<String, Object>>> byTable = new TreeMap<>();
            c.rows().forEach(r -> byTable.computeIfAbsent(r.table(), t -> new ArrayList<>()).add(r.values()));
            for (Map.Entry<String, List<Map<String, Object>>> table : byTable.entrySet()) {
                script.append(insert(table.getKey(), table.getValue()));
            }
            c.params().values().forEach((name, value) -> script.append("SET param_").append(name).append(" = ").append(literal(value)).append(";\n"));
            script.append("SELECT ").append(literal("#" + c.name())).append(";\n");
            script.append(query(c.assertion())).append("\nFORMAT JSONEachRow;\n");
        }
        return script.toString();
    }

    /** {@code rows} into {@code table} by named columns, each row written as JSON by Jackson and read by the store's own JSON parser. */
    private static String insert(String table, List<Map<String, Object>> rows) throws IOException {
        Set<String> columns = new TreeSet<>();
        rows.forEach(r -> columns.addAll(r.keySet()));
        StringBuilder data = new StringBuilder();
        for (Map<String, Object> row : rows) {
            data.append(JSON.writeValueAsString(new TreeMap<>(row))).append('\n');
        }
        assertFalse(data.toString().contains("$$"), "a fixture's rows never hold $$, which ends them");
        String names = String.join(", ", columns);
        return "INSERT INTO force." + table + " (" + names + ") SELECT " + names + " FROM format(JSONEachRow, $$" + data + "$$);\n";
    }

    /** A value of the fixtures' own as a string literal: they hold no quote or backslash, which it would need escaped. */
    private static String literal(String value) {
        assertFalse(value.contains("'") || value.contains("\\"), "a parameter or marker holds no quote or backslash: " + value);
        return "'" + value + "'";
    }

    /** The image compose.yaml runs the store from: what the fixtures run is what the garrison writes to. */
    private static String image() throws IOException {
        try (Reader reader = Files.newBufferedReader(COMPOSE)) {
            Map<String, Object> compose = new Yaml(new SafeConstructor(new LoaderOptions())).load(reader);
            Object image = ((Map<?, ?>) ((Map<?, ?>) compose.get("services")).get("clickhouse")).get("image");
            assertTrue(image instanceof String s && !s.isBlank(), "compose.yaml names the clickhouse service's image: " + image);
            return (String) image;
        }
    }

    /** {@code script} run once in clickhouse-local; each case's rows by its name, from the marker before them. */
    private static Map<String, List<Map<String, Object>>> run(String script, Path dir) throws IOException, InterruptedException {
        // fed from a file, not a pipe this thread writes: a CLI that never reads still reaches the time limit below
        Path input = Files.writeString(dir.resolve("fixtures.sql"), script);
        List<String> command = List.of("docker", "run", "--rm", "-i", image(), "clickhouse", "local", "--multiquery");
        Process docker;
        try {
            docker = new ProcessBuilder(command).redirectErrorStream(true).redirectInput(input.toFile()).start();
        } catch (IOException e) {
            throw new AssertionError("couldn't start docker - the fixtures run clickhouse-local in Docker Desktop, which must be installed and running", e);
        }
        CompletableFuture<String> out = CompletableFuture.supplyAsync(() -> {
            try {
                return new String(docker.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        if (!docker.waitFor(DOCKER_WAIT.toSeconds(), TimeUnit.SECONDS)) {
            docker.destroyForcibly();
            fail("docker gave no answer in " + DOCKER_WAIT.toSeconds() + " s: the fixtures run clickhouse-local in Docker Desktop - is it running?");
        }
        String said = out.join();
        if (docker.exitValue() != 0) {
            fail("docker run " + String.join(" ", command.subList(4, command.size())) + " exited " + docker.exitValue()
                    + " - Docker Desktop must be running, and every statement must run; it said:\n" + said);
        }
        Map<String, List<Map<String, Object>>> answers = new LinkedHashMap<>();
        List<Map<String, Object>> current = null;
        for (String line : said.lines().map(String::strip).filter(l -> !l.isEmpty()).toList()) {
            if (line.startsWith("#")) {
                current = new ArrayList<>();
                answers.put(line.substring(1), current);
            } else {
                assertTrue(current != null, "a row before any case's marker: " + line);
                current.add(JSON.readValue(line, new TypeReference<Map<String, Object>>() { }));
            }
        }
        return answers;
    }
}
