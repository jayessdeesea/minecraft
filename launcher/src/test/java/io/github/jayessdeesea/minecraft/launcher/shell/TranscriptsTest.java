package io.github.jayessdeesea.minecraft.launcher.shell;

import io.github.jayessdeesea.minecraft.launcher.AgentSpend;
import io.github.jayessdeesea.minecraft.launcher.Codec;
import io.github.jayessdeesea.minecraft.launcher.SessionRecord.Started;
import io.github.jayessdeesea.minecraft.launcher.Severity;
import io.github.jayessdeesea.minecraft.launcher.Spend;
import io.github.jayessdeesea.minecraft.launcher.SpendReading;
import io.github.jayessdeesea.minecraft.launcher.Watch;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A session's spend read from transcripts laid out as Claude Code lays them out - a directory a project, the session's
 * {@code <id>.jsonl} and its {@code <id>/subagents/} and {@code <id>/tool-results/} - in a directory of the test's own,
 * never the user's.
 */
class TranscriptsTest {

    private static final String ID = "8b1c0f2e-1111-4222-8333-944455556666";
    private static final String TOKEN = "w-20261129T100000Z";
    private static final Started STARTED = new Started(TOKEN, Instant.parse("2026-11-29T10:00:00Z"), Watch.SOURCE, Severity.PAGE, List.of(), ID);
    /** The pass's output, as the session's transcript keeps a tool's result: its brief, JSON-escaped. */
    private static final String BRIEF = "{\"type\":\"user\",\"message\":{\"content\":[{\"type\":\"tool_result\",\"content\":"
            + "\"PAGE: the garrison watch's pass at ...\\nThis session is " + TOKEN + ".\\n\"}]}}\n";

    @TempDir
    Path dir;

    private Transcripts transcripts() {
        return new Transcripts(Optional.of(dir), new Codec());
    }

    private static String turn(String id, long cacheRead, long output) {
        return "{\"type\":\"assistant\",\"message\":{\"id\":\"" + id + "\",\"usage\":{\"input_tokens\":2,\"cache_creation_input_tokens\":1000,"
                + "\"cache_read_input_tokens\":" + cacheRead + ",\"output_tokens\":" + output + "}}}\n";
    }

    private Path write(String path, String text) throws IOException {
        Path file = dir.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
        return file;
    }

    /** Duplicate ids and other lines: the last entry of the last id, and every other kind of line passed over. */
    @Test
    void theSessionsOwnIsItsLastTurn() throws IOException {
        write("C--mc-worktrees-launcher/" + ID + ".jsonl", BRIEF + turn("m1", 10_000, 5) + "{\"type\":\"attachment\"}\n" + turn("m2", 20_000, 7)
                + turn("m2", 20_000, 90) + "{\"type\":\"queue-operation\",\"operation\":\"enqueue\"}\n");
        assertEquals(new Spend(21_092, List.of()), transcripts().spend(STARTED));
    }

    /** Each agent's transcript, an agent's own agents among them, its metadata files passed over; one with no turn spent none. */
    @Test
    void eachAgentIsItsLastTurn() throws IOException {
        write("C--mc-worktrees-launcher/" + ID + ".jsonl", BRIEF + turn("m1", 10_000, 5));
        write("C--mc-worktrees-launcher/" + ID + "/subagents/agent-a2.jsonl", turn("x", 50_000, 1) + turn("y", 60_000, 1));
        write("C--mc-worktrees-launcher/" + ID + "/subagents/agent-a1.jsonl", turn("z", 100_000, 1));
        write("C--mc-worktrees-launcher/" + ID + "/subagents/agent-a1.meta.json", "{\"agentType\":\"field-tracer\",\"spawnDepth\":1}");
        write("C--mc-worktrees-launcher/" + ID + "/subagents/agent-a3.jsonl", "{\"type\":\"user\",\"message\":{\"content\":\"go\"}}\n");
        write("C--mc-worktrees-launcher/" + ID + "/subagents/agent-a3.prefix.json", "{}");
        Spend spend = transcripts().spend(STARTED);
        assertEquals(List.of(new AgentSpend("a1", 101_003), new AgentSpend("a2", 61_003), new AgentSpend("a3", 0)), spend.agents());
        assertEquals(11_007 + 101_003 + 61_003, spend.total());
    }

    /** The brief too long for the transcript, kept as a tool's output under tool-results/, names the session as well. */
    @Test
    void theBriefUnderToolResultsNamesTheSession() throws IOException {
        write("C--mc-worktrees-launcher/" + ID + ".jsonl", "{\"type\":\"user\",\"message\":{\"content\":\"<persisted-output> see file\"}}\n"
                + turn("m1", 10_000, 5));
        write("C--mc-worktrees-launcher/" + ID + "/tool-results/b47rnecfc.txt", "PAGE: ...\nThis session is " + TOKEN + ".\n");
        assertEquals(11_007, transcripts().spend(STARTED).total());
    }

    @Test
    void noTranscriptIsNamed() throws IOException {
        write("C--other/" + "0000.jsonl", BRIEF);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> transcripts().spend(STARTED));
        assertTrue(e.getMessage().contains("no " + ID + ".jsonl"), e.getMessage());
        assertTrue(transcripts().reading(STARTED) instanceof SpendReading.Unread unread && unread.why().contains(ID), "read as unread");
    }

    @Test
    void twoTranscriptsOfTheSessionAreNamed() throws IOException {
        write("C--mc-worktrees-launcher/" + ID + ".jsonl", BRIEF + turn("m1", 10_000, 5));
        write("C--github-minecraft/" + ID + ".jsonl", BRIEF + turn("m1", 10_000, 5));
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> transcripts().spend(STARTED));
        assertTrue(e.getMessage().contains("in 2 projects"), e.getMessage());
    }

    /** A transcript of that id that never had the brief isn't the token's session: named, never counted. */
    @Test
    void theTokenAbsentIsNamed() throws IOException {
        write("C--mc-worktrees-launcher/" + ID + ".jsonl", BRIEF.replace(TOKEN, "w-20261129T103000Z") + turn("m1", 10_000, 5));
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> transcripts().spend(STARTED));
        assertTrue(e.getMessage().contains("This session is " + TOKEN + "."), e.getMessage());
    }

    @Test
    void noSessionRecordedOrNoPlaceForTranscriptsIsNamed() {
        Started none = new Started(TOKEN, STARTED.at(), Watch.SOURCE, Severity.PAGE, List.of(), "");
        assertTrue(assertThrows(IllegalStateException.class, () -> transcripts().spend(none)).getMessage().contains("no Claude Code session"));
        Started sly = new Started(TOKEN, STARTED.at(), Watch.SOURCE, Severity.PAGE, List.of(), "../other");
        assertTrue(assertThrows(IllegalStateException.class, () -> transcripts().spend(sly)).getMessage().contains("isn't one"));
        Transcripts nowhere = new Transcripts(Optional.empty(), new Codec());
        assertTrue(assertThrows(IllegalStateException.class, () -> nowhere.spend(STARTED)).getMessage().contains("CLAUDE_PROJECTS"));
    }

    /** An API error written after the last real turn spends nothing and leaves the spend where the real turns put it. */
    @Test
    void anApiErrorAfterTheLastTurnLeavesTheSpend() throws IOException {
        write("C--mc-worktrees-launcher/" + ID + ".jsonl", BRIEF + turn("m1", 798_997, 1));
        write("C--mc-worktrees-launcher/" + ID + "/subagents/agent-a1.jsonl", turn("x", 798_997, 1)
                + "{\"type\":\"assistant\",\"isApiErrorMessage\":true,\"message\":{\"id\":\"e1\",\"model\":\"<synthetic>\",\"usage\":"
                + "{\"input_tokens\":0,\"cache_creation_input_tokens\":0,\"cache_read_input_tokens\":0,\"output_tokens\":0}}}\n");
        Spend spend = transcripts().spend(STARTED);
        assertEquals(800_000, spend.own());
        assertEquals(List.of(new AgentSpend("a1", 800_000)), spend.agents());
    }

    /** A line still being written may end inside a character: the transcript reads, that line passed over. */
    @Test
    void aTranscriptCutInsideACharacterReads() throws IOException {
        Path session = write("C--mc-worktrees-launcher/" + ID + ".jsonl", BRIEF + turn("m1", 10_000, 5));
        byte[] cut = "{\"type\":\"user\",\"message\":{\"content\":\"caf".getBytes(StandardCharsets.UTF_8);
        Files.write(session, cut, StandardOpenOption.APPEND);
        Files.write(session, new byte[] {(byte) 0xC3}, StandardOpenOption.APPEND);
        assertEquals(11_007, transcripts().spend(STARTED).total());
    }

    /** A transcript line that isn't JSON, not the last, is the format drifting: named with its file, never guessed past. */
    @Test
    void aMalformedLineIsNamedWithItsFile() throws IOException {
        Path agent = write("C--mc-worktrees-launcher/" + ID + "/subagents/agent-a1.jsonl", "{\"type\":\"assist\n" + turn("z", 1, 1));
        write("C--mc-worktrees-launcher/" + ID + ".jsonl", BRIEF);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> transcripts().spend(STARTED));
        assertTrue(e.getMessage().contains(agent.toString()) && e.getMessage().contains("line 1"), e.getMessage());
    }
}
