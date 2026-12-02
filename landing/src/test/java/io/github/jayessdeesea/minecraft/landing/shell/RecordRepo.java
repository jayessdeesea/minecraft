package io.github.jayessdeesea.minecraft.landing.shell;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A test's own origin and stream for tools/ops/record.sh, under {@code dir}: run as sh runs it, against a fake land.sh
 * that queues ids of its own and keeps the item it was handed as {@code landed-<id>.md}. A message file lives in
 * {@code outside}, as commit.sh asks.
 */
final class RecordRepo {

    static final Path OPS = Path.of("..", "tools", "ops").toAbsolutePath().normalize();

    /** The item on main when the stream branched: its Question open, its History last. */
    static final String ITEM = "---\nstatus: in-progress\nstream: claude/a\n---\n\n# A\n\n## Questions\n"
            + "1. Which? `answer:`\n\n## History\n- agreed\n";

    record Ran(int exit, String out) {
    }

    private final Path dir;
    private final Path outside;
    final Map<String, String> env;

    RecordRepo(Path dir, Path outside) throws IOException {
        this.dir = dir;
        this.outside = outside;
        Path gitconfig = dir.resolve("gitconfig");
        Files.writeString(gitconfig, "[user]\n\tname = t\n\temail = t@t\n[core]\n\tautocrlf = false\n[init]\n\tdefaultBranch = main\n");
        Files.createDirectories(dir.resolve("tmp"));
        Path land = dir.resolve("land.sh");
        String calls = ScratchRepo.slash(dir.resolve("calls"));
        String counter = ScratchRepo.slash(dir.resolve("counter"));
        Files.writeString(land, "#!/bin/sh\n{ echo \"land $*\"; echo \"in $(git rev-parse --abbrev-ref HEAD)\"; "
                + "git status --porcelain | sed 's/^/status /'; } >> '" + calls + "'\n"
                + "[ \"${LAND_EXIT:-0}\" = 0 ] || exit \"$LAND_EXIT\"\n"
                + "n=$(cat '" + counter + "' 2>/dev/null || echo 0); n=$((n + 1)); "
                + "echo $n > '" + counter + "'\nid=20261130T120000Z-$(printf %08x $n)\n"
                + "if [ -f backlog/a.md ]; then cp backlog/a.md '" + ScratchRepo.slash(dir) + "/landed-'$id.md; fi\n"
                + "echo \"queued $id\"\n");
        env = new HashMap<>(Map.of("GIT_CONFIG_GLOBAL", gitconfig.toString(), "GIT_CONFIG_NOSYSTEM", "1", "TMPDIR",
                ScratchRepo.slash(dir.resolve("tmp")), "LANDING_LAND", ScratchRepo.slash(land), "REPORTS_WORKTREE",
                ScratchRepo.slash(dir)));
    }

    static String id(int n) {
        return String.format("20261130T120000Z-%08x", n);
    }

    Ran sh(Path cwd, String... command) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command).directory(cwd.toFile()).redirectErrorStream(true);
        builder.environment().keySet().removeAll(List.of("LANDING_JAR", "LANDING_ARGS", "LAND_EXIT"));
        builder.environment().putAll(env);
        Process p = builder.start();
        p.getOutputStream().close();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(p.waitFor(120, TimeUnit.SECONDS));
        return new Ran(p.exitValue(), out);
    }

    void script(String text) throws IOException, InterruptedException {
        Path script = dir.resolve("step.sh");
        Files.writeString(script, "set -e\n" + text);
        Ran ran = sh(dir, "sh", script.toString());
        assertEquals(0, ran.exit(), ran.out());
    }

    /**
     * An origin whose main holds {@code item} (none when null) and code.txt, and its clone {@code a} on the branch
     * {@code branch}, where code.txt has changed, uncommitted, and the item is as on main.
     */
    Path stream(String branch, String item) throws IOException, InterruptedException {
        Files.createDirectories(dir.resolve("seed/backlog"));
        if (item != null) {
            Files.writeString(dir.resolve("seed/backlog/a.md"), item);
        }
        script("git init -q --bare origin.git\ngit clone -q origin.git a 2>/dev/null\ncd a\n"
                + "mkdir backlog\ncp ../seed/backlog/* backlog/ 2>/dev/null || true\n"
                + "printf 'one\\n' > code.txt\ngit add . && git commit -q -m first && git push -q origin main\n"
                + "git checkout -q -b " + branch + "\nprintf 'two\\n' > code.txt\n");
        return dir.resolve("a");
    }

    Path stream() throws IOException, InterruptedException {
        return stream("claude/a", ITEM);
    }

    static void write(Path a, String item) throws IOException {
        Files.writeString(a.resolve("backlog/a.md"), item);
    }

    static String read(Path a) throws IOException {
        return Files.readString(a.resolve("backlog/a.md"));
    }

    /**
     * Main moves on: {@code file} written as {@code text} - deleted when null - from a clone of its own, pushed, with
     * {@code trailer} if any.
     */
    void mainMoves(String file, String text, String trailer) throws IOException, InterruptedException {
        Files.createDirectories(dir.resolve("seed").resolve(file).getParent());
        if (text != null) {
            Files.writeString(dir.resolve("seed").resolve(file), text);
        }
        Files.writeString(dir.resolve("seed/message"), "moves\n\n" + (trailer == null ? "" : trailer + "\n"));
        script("[ -d other ] || git clone -q origin.git other 2>/dev/null\ncd other\ngit pull -q\n"
                + "mkdir -p $(dirname " + file + ")\n"
                + (text == null ? "git rm -q " + file + "\n" : "cp ../seed/" + file + " " + file + "\n")
                + "git add . && git commit -q -F ../seed/message && git push -q origin main\n");
    }

    void mainMoves(String text) throws IOException, InterruptedException {
        mainMoves("backlog/a.md", text, null);
    }

    /** The queue lands entry {@code n}: main takes what it queued, under its Landing-Id. */
    void lands(int n) throws IOException, InterruptedException {
        mainMoves("backlog/a.md", landed(n), "Landing-Id: " + id(n));
    }

    String landed(int n) throws IOException {
        return Files.readString(dir.resolve("landed-" + id(n) + ".md"));
    }

    /** A request in the queue, {@code refs/queue/<id>}, its commit naming {@code items} by Backlog-Item trailers. */
    void queued(Path a, String id, String... items) throws IOException, InterruptedException {
        StringBuilder m = new StringBuilder("queued\n\n");
        for (String item : items) {
            m.append("Backlog-Item: ").append(item).append('\n');
        }
        Path file = dir.resolve("queued-message");
        Files.writeString(file, m.toString());
        String commit = git(a, "commit-tree", "HEAD^{tree}", "-F", ScratchRepo.slash(file));
        git(a, "update-ref", "refs/queue/" + id, commit);
    }

    /** A file outside the repo holding {@code text}, its path as sh reads it. */
    String file(String name, String text) throws IOException {
        Path file = outside.resolve(name);
        Files.writeString(file, text);
        return ScratchRepo.slash(file);
    }

    String message(String... items) throws IOException {
        StringBuilder m = new StringBuilder("The item alone\n\n");
        for (String item : items) {
            m.append("Backlog-Item: ").append(item).append('\n');
        }
        return file("m.txt", m.toString());
    }

    Ran record(Path a, String... args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of("sh", ScratchRepo.slash(OPS.resolve("record.sh"))));
        command.addAll(List.of(args));
        return sh(a, command.toArray(String[]::new));
    }

    /** record.sh on backlog/a.md with a message naming it, and {@code edits}. */
    Ran edit(Path a, String... edits) throws IOException, InterruptedException {
        List<String> args = new ArrayList<>(List.of("backlog/a.md", message("backlog/a.md")));
        args.addAll(List.of(edits));
        return record(a, args.toArray(String[]::new));
    }

    Ran show(Path a) throws IOException, InterruptedException {
        return record(a, "show", "backlog/a.md");
    }

    /** The sha of main {@code show} read: its first line's. */
    String shown(Path a) throws IOException, InterruptedException {
        Ran ran = show(a);
        assertEquals(0, ran.exit(), ran.out());
        String first = ran.out().lines().findFirst().orElse("");
        assertTrue(first.matches("read [0-9a-f]{40}"), ran.out());
        return first.substring("read ".length());
    }

    List<String> calls() throws IOException {
        Path calls = dir.resolve("calls");
        return Files.exists(calls) ? Files.readAllLines(calls) : List.of();
    }

    long lands() throws IOException {
        return calls().stream().filter(c -> c.startsWith("land ")).count();
    }

    String git(Path a, String... args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        return sh(a, command.toArray(String[]::new)).out().strip().replace("\r", "");
    }

    void noTempLeft() throws IOException {
        try (Stream<Path> left = Files.list(dir.resolve("tmp"))) {
            assertEquals(List.of(), left.toList(), "a temporary directory left");
        }
    }

    /** No temporary worktree and no record/* branch left in {@code a}'s repository. */
    void nothingLeft(Path a) throws IOException, InterruptedException {
        noTempLeft();
        assertEquals(1, git(a, "worktree", "list").lines().count(), "the temporary worktree is gone");
        assertEquals("", git(a, "branch", "--list", "record/*"), "its branch is gone");
    }
}
