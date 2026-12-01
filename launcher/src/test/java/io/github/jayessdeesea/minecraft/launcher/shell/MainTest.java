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

    /** A session's start as the ledger holds it, naming the Claude Code session it ran in. */
    private static final String STARTED = "{\"type\":\"Started\",\"token\":\"w-1\",\"at\":\"2026-11-29T10:00:00Z\",\"source\":\"garrison-watch\","
            + "\"severity\":\"PAGE\",\"keys\":[],\"claudeSession\":\"abc\"}\n";

    @TempDir
    Path dir;

    private record Ran(int exit, String out, String err) {
    }

    private Ran main(Map<String, String> env, String... args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int exit = new Main(env, dir, InstantSource.fixed(Instant.parse("2026-11-29T10:01:00Z")), new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8)).run(args);
        return new Ran(exit, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    private Map<String, String> env() {
        return Map.of("GARRISON_RUNS", dir.resolve("garrison").toString(), "LAUNCHER_STATE", dir.resolve("launcher").toString(),
                "GARRISON_STATUS_URL", "http://127.0.0.1:1/status", "WATCH_STATUS_RETRY", "0", "CLAUDE_PROJECTS", dir.resolve("projects").toString());
    }

    /** An assistant turn as Claude Code's transcript holds it. */
    private static String turn(String id, long input, long cacheRead, long cacheCreation, long output) {
        return "{\"type\":\"assistant\",\"message\":{\"id\":\"" + id + "\",\"usage\":{\"input_tokens\":" + input + ",\"cache_creation_input_tokens\":"
                + cacheCreation + ",\"cache_read_input_tokens\":" + cacheRead + ",\"output_tokens\":" + output + "}}}\n";
    }

    private void transcript(String text) throws Exception {
        Path session = dir.resolve("projects/C--mc-worktrees-launcher/abc.jsonl");
        Files.createDirectories(session.getParent());
        Files.writeString(session, "{\"type\":\"user\",\"message\":{\"content\":\"PAGE: ...\\nThis session is w-1.\\n\"}}\n" + text);
    }

    @Test
    void noCommandOrAnUnknownOneIsAMisuse() {
        assertEquals(2, main(env()).exit());
        assertEquals(2, main(env(), "lunch").exit());
        assertEquals(2, main(env(), "done", "w-1").exit());
        assertEquals(2, main(env(), "spend").exit());
        assertEquals(2, main(env(), "spend", "w-1", "more").exit());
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

    @Test
    void spendWithNoSessionOpenIsExitOneNamingIt() {
        Ran ran = main(env(), "spend", "w-1");
        assertEquals(1, ran.exit(), ran.toString());
        assertTrue(ran.err().contains("w-1"), ran.err());
        assertEquals("", ran.out());
    }

    /** {@code spend} reads the session's transcript under CLAUDE_PROJECTS and its agents': go under the cap, stop at it, both exit 0. */
    @Test
    void spendSaysGoUnderTheCapAndStopAtIt() throws Exception {
        Files.createDirectories(dir.resolve("launcher"));
        Files.writeString(dir.resolve("launcher/sessions.jsonl"), STARTED);
        transcript(turn("m1", 3, 150_000, 27_000, 380));
        Ran go = main(env(), "spend", "w-1");
        assertEquals(new Ran(0, "go: spent 177383 of 1500000 - own 177383, agents 0 (0)\n", ""), go);
        Path agent = dir.resolve("projects/C--mc-worktrees-launcher/abc/subagents/agent-a1.jsonl");
        Files.createDirectories(agent.getParent());
        Files.writeString(agent, turn("n1", 2, 1_300_000, 22_617, 0));
        Ran stop = main(env(), "spend", "w-1");
        assertEquals(new Ran(0, "stop: spent 1500002 of 1500000 - own 177383, agents 1322619 (1)\n", ""), stop);
    }

    /** A transcript that can't be found is exit 1, said: the session starts no agent. */
    @Test
    void spendThatCantFindTheTranscriptIsExitOne() throws Exception {
        Files.createDirectories(dir.resolve("launcher"));
        Files.writeString(dir.resolve("launcher/sessions.jsonl"), STARTED);
        Ran ran = main(env(), "spend", "w-1");
        assertEquals(1, ran.exit(), ran.toString());
        assertTrue(ran.err().contains("abc.jsonl"), ran.err());
        assertEquals("", ran.out());
    }
}
