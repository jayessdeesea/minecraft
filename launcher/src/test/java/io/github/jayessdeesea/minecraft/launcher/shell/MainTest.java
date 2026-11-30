package io.github.jayessdeesea.minecraft.launcher.shell;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.InstantSource;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The jar's entry: its commands and what it reads of the environment, each place a directory of the test's own. */
class MainTest {

    @TempDir
    Path dir;

    private record Ran(int exit, String err) {
    }

    private Ran main(Map<String, String> env, String... args) {
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int exit = new Main(env, dir, InstantSource.fixed(Instant.parse("2026-11-29T10:01:00Z")), new PrintStream(new ByteArrayOutputStream()),
                new PrintStream(err, true, StandardCharsets.UTF_8)).run(args);
        return new Ran(exit, err.toString(StandardCharsets.UTF_8));
    }

    private Map<String, String> env() {
        return Map.of("GARRISON_RUNS", dir.resolve("garrison").toString(), "LAUNCHER_STATE", dir.resolve("launcher").toString(),
                "GARRISON_STATUS_URL", "http://127.0.0.1:1/status", "WATCH_STATUS_RETRY", "0");
    }

    @Test
    void noCommandOrAnUnknownOneIsAMisuse() {
        assertEquals(2, main(env()).exit());
        assertEquals(2, main(env(), "lunch").exit());
        assertEquals(2, main(env(), "done", "w-1").exit());
    }

    /** A pass reads runs.log under GARRISON_RUNS and writes its line under WATCH_STATE, by default GARRISON_RUNS/watch. */
    @Test
    void aPassIsMadeWhereTheEnvironmentSays() throws Exception {
        Ran ran = main(env(), "pass");
        assertEquals(1, ran.exit(), ran.err());
        assertTrue(ran.err().contains("no build running"), ran.err());
        assertEquals("2026-11-29T10:00:00Z - - error no run line in runs.log",
                Files.readString(dir.resolve("garrison/watch/passes.log")).strip());
    }

    @Test
    void aRetryThatIsntSecondsIsAMisuseNamingIt() {
        Map<String, String> env = new HashMap<>(env());
        env.put("WATCH_STATUS_RETRY", "soon");
        Ran ran = main(env, "pass");
        assertEquals(2, ran.exit());
        assertTrue(ran.err().contains("WATCH_STATUS_RETRY"), ran.err());
    }

    @Test
    void doneWithNoSessionOpenSaysSo() {
        Ran ran = main(env(), "done", "w-1", "found nothing");
        assertEquals(1, ran.exit());
        assertTrue(ran.err().contains("w-1"), ran.err());
    }
}
