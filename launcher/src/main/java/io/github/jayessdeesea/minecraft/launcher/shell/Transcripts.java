package io.github.jayessdeesea.minecraft.launcher.shell;

import io.github.jayessdeesea.minecraft.launcher.Briefs;
import io.github.jayessdeesea.minecraft.launcher.Codec;
import io.github.jayessdeesea.minecraft.launcher.SessionRecord.Started;
import io.github.jayessdeesea.minecraft.launcher.Spend;
import io.github.jayessdeesea.minecraft.launcher.SpendReading;
import io.github.jayessdeesea.minecraft.launcher.Turn;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * A session's spend, read from Claude Code's transcripts (backlog/watches.md, Question 20): the session's own,
 * {@code <projects>/<project>/<id>.jsonl} - exactly one, holding its brief's line naming the token, in itself or in a
 * tool's output kept under {@code <id>/tool-results/} - and its agents', {@code <id>/subagents/agent-*.jsonl}, where an
 * agent's agents are kept too. The session never reports a figure, so no number passes through a model. What can't be
 * found or read is named: the session then starts no agent.
 */
public final class Transcripts {

    private static final String AGENT = "agent-";
    private static final String JSONL = ".jsonl";

    private final Optional<Path> projects;
    private final Codec codec;

    public Transcripts(Optional<Path> projects, Codec codec) {
        this.projects = projects;
        this.codec = codec;
    }

    /** {@code started}'s spend, or why it can't be read - for a close, which never waits on it. */
    public SpendReading reading(Started started) {
        try {
            return new SpendReading.Read(spend(started));
        } catch (IllegalArgumentException | IllegalStateException | UncheckedIOException e) {
            return new SpendReading.Unread(e.getMessage());
        }
    }

    /** {@code started}'s spend; what can't be found or read throws, naming it. */
    public Spend spend(Started started) {
        String id = started.claudeSession();
        if (!id.matches("[A-Za-z0-9-]+")) {
            throw new IllegalStateException(id.isEmpty() ? "no Claude Code session recorded for " + started.token() + " to find its transcript by"
                    : "a Claude Code session id that isn't one: '" + id + "'");
        }
        Path root = projects.orElseThrow(() -> new IllegalStateException("no CLAUDE_PROJECTS, and no USERPROFILE to find .claude/projects under"));
        Path transcript = one(root, id);
        Path kept = transcript.resolveSibling(id);
        String text = read(transcript);
        String brief = Briefs.session(started.token());
        if (!text.contains(brief) && !inToolResults(kept.resolve("tool-results"), brief)) {
            throw new IllegalStateException(transcript + " holds no '" + brief + "', nor do its tool-results: not " + started.token() + "'s session");
        }
        Map<String, List<Turn>> agents = new TreeMap<>();
        for (Path agent : files(kept.resolve("subagents"))) {
            String name = agent.getFileName().toString();
            if (name.startsWith(AGENT) && name.endsWith(JSONL)) {
                agents.put(name.substring(AGENT.length(), name.length() - JSONL.length()), turns(agent));
            }
        }
        return Spend.of(turns(transcript, text), agents);
    }

    /** The one {@code <id>.jsonl} among the projects: none, or more than one, is named. */
    private static Path one(Path root, String id) {
        List<Path> found = files(root).stream().filter(Files::isDirectory).map(p -> p.resolve(id + JSONL)).filter(Files::isRegularFile).toList();
        if (found.size() != 1) {
            throw new IllegalStateException(found.isEmpty() ? "no " + id + JSONL + " in any project under " + root
                    : id + JSONL + " in " + found.size() + " projects under " + root + ": " + found);
        }
        return found.getFirst();
    }

    private boolean inToolResults(Path dir, String brief) {
        return files(dir).stream().filter(Files::isRegularFile).anyMatch(f -> read(f).contains(brief));
    }

    private List<Turn> turns(Path transcript) {
        return turns(transcript, read(transcript));
    }

    private List<Turn> turns(Path transcript, String text) {
        try {
            return codec.turns(text);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(transcript + ": " + e.getMessage(), e);
        }
    }

    /** A directory's entries in name order; none when it doesn't exist. */
    private static List<Path> files(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> listed = Files.list(dir)) {
            return listed.sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(dir + " not listed", e);
        }
    }

    /**
     * A transcript as text, malformed UTF-8 replaced, not refused: Claude Code is still writing it, and a last line cut
     * inside a character is then a line cut short, passed over as one.
     */
    private static String read(Path file) {
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (NoSuchFileException e) {
            throw new IllegalStateException(file + " gone while it was read", e);
        } catch (IOException e) {
            throw new UncheckedIOException(file + " not read", e);
        }
    }
}
