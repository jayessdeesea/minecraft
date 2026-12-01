package io.github.jayessdeesea.minecraft.objectives.shell;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * One test's world under its own directory: a repository {@code repo} on main with git's config of its own, commits
 * made at the times the test gives, and a fake landing - {@link FakeLanding}, run by this JVM's java on an argument
 * file as the installed tool is - whose {@code state --json} answers what the test wrote. Never C:/mc-state.
 */
final class Scratch {

    final Path root;
    final Path repo;
    final Path landing;
    final Path state;
    final Path garrison;
    final Map<String, String> env;

    Scratch(Path root) {
        this.root = root;
        this.repo = root.resolve("repo");
        this.landing = root.resolve("landing");
        this.state = root.resolve("objectives");
        this.garrison = root.resolve("garrison");
        Path gitconfig = root.resolve("gitconfig");
        write(gitconfig, "[user]\n\tname = t\n\temail = t@t\n[core]\n\tautocrlf = false\n[init]\n\tdefaultBranch = main\n");
        Path args = landing.resolve("landing.args");
        String cp;
        try {
            cp = slash(Path.of(FakeLanding.class.getProtectionDomain().getCodeSource().getLocation().toURI()));
        } catch (java.net.URISyntaxException e) {
            throw new IllegalStateException(e);
        }
        write(args, "-cp \"" + cp + "\"\n" + FakeLanding.class.getName() + "\n\"" + slash(landing) + "\"\n");
        Map<String, String> all = new HashMap<>(System.getenv());
        all.put("GIT_CONFIG_GLOBAL", gitconfig.toString());
        all.put("GIT_CONFIG_NOSYSTEM", "1");
        all.put("LANDING_ARGS", args.toString());
        all.put("LANDING_JAVA", ProcessHandle.current().info().command().orElseThrow());
        all.put("OBJECTIVES_STATE", state.toString());
        all.put("GARRISON_RUNS", garrison.toString());
        all.put("OBJECTIVES_MAIN_CHECKOUT", "C:/main");
        // the scratch repository has no origin: its main is main itself
        all.put("OBJECTIVES_MAIN_REF", "main");
        this.env = Map.copyOf(all);
        git("init", "-q", "-b", "main", repo.toString());
    }

    static String slash(Path path) {
        return path.toAbsolutePath().toString().replace('\\', '/');
    }

    static void write(Path file, String text) {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.writeString(file, text, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** git in the repository; its output, or a throw naming what it said. */
    String git(String... args) {
        return gitAt(null, args);
    }

    /** git with the committer's and author's date {@code at} (none: git's own). */
    String gitAt(Instant at, String... args) {
        List<String> command = new ArrayList<>(List.of("git"));
        if (Files.isDirectory(repo)) {
            command.addAll(List.of("-C", repo.toString()));
        }
        command.addAll(List.of(args));
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
        builder.environment().putAll(env);
        if (at != null) {
            builder.environment().put("GIT_COMMITTER_DATE", at.getEpochSecond() + " +0000");
            builder.environment().put("GIT_AUTHOR_DATE", at.getEpochSecond() + " +0000");
        }
        try {
            Process p = builder.start();
            p.getOutputStream().close();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!p.waitFor(60, TimeUnit.SECONDS) || p.exitValue() != 0) {
                throw new IllegalStateException("git " + String.join(" ", args) + ": " + out);
            }
            return out.strip();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** The files written (a null text deletes), committed on the branch checked out at {@code at}; the commit's sha. */
    String commit(Instant at, Map<String, String> files) {
        for (Map.Entry<String, String> f : files.entrySet()) {
            Path file = repo.resolve(f.getKey());
            if (f.getValue() == null) {
                git("rm", "-q", f.getKey());
            } else {
                write(file, f.getValue());
                git("add", f.getKey());
            }
        }
        gitAt(at, "commit", "-q", "--allow-empty", "-m", "at " + at);
        return git("rev-parse", "HEAD");
    }

    String commit(Instant at, String path, String text) {
        Map<String, String> files = new HashMap<>();
        files.put(path, text);
        return commit(at, files);
    }

    /** What the fake landing's {@code state --json} answers: its stdout, stderr and exit. */
    void landingSays(String json, String err, int exit) {
        write(landing.resolve("state.json"), json);
        write(landing.resolve("stderr"), err);
        write(landing.resolve("exit"), String.valueOf(exit));
    }

    /** {@code landing state --json}'s line: main, a halt or none, and the entries' JSON objects. */
    static String queueJson(Instant at, String main, String halted, String... entries) {
        return "{\"version\":1,\"at\":\"" + at + "\",\"main\":\"" + main + "\",\"halted\":"
                + (halted == null ? "null" : "\"" + halted + "\"") + ",\"entries\":[" + String.join(",", entries) + "]}\n";
    }

    /** An entry's JSON: settled or not, with a candidate or none, naming {@code items}. */
    static String entryJson(String id, Instant submitted, String state, String reason, String candidate, String... items) {
        StringBuilder named = new StringBuilder();
        for (String item : items) {
            named.append(named.isEmpty() ? "" : ",").append('"').append(item).append('"');
        }
        return "{\"id\":\"" + id + "\",\"submitted\":\"" + submitted + "\",\"state\":\"" + state + "\",\"reason\":"
                + (reason == null ? "null" : "\"" + reason + "\"") + ",\"detail\":null,\"named\":[],\"culprit\":null,"
                + "\"candidate\":" + (candidate == null ? "null" : "\"" + candidate + "\"") + ",\"builtOn\":null,\"items\":["
                + named + "]}";
    }

    static String item(String front) {
        return "---\n" + front + "priority: P1\n---\n\n# An item\n";
    }

    static String asked(String status, String answer) {
        return "---\nstatus: " + status + "\npriority: P1\n---\n\n# An item\n\n## Questions\n1. Which? `returns-to: build`. "
                + "`answer:` " + answer + "\n";
    }
}
