package io.github.jayessdeesea.minecraft.launcher.shell;

import io.github.jayessdeesea.minecraft.launcher.Codec;
import io.github.jayessdeesea.minecraft.launcher.Setting;

import java.io.PrintStream;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.InstantSource;
import java.util.Map;
import java.util.Optional;

/**
 * What launch.sh runs, from the launcher's worktree: {@code pass}, {@code spend <token>} or {@code done <token> <line>}.
 * Every place is the environment's to move - GARRISON_RUNS (runs.log), WATCH_STATE (the watch's state, by default
 * GARRISON_RUNS/watch), LAUNCHER_STATE (the one cap's ledger and launch.lock), CLAUDE_PROJECTS (Claude Code's
 * transcripts, by default USERPROFILE/.claude/projects), GARRISON_STATUS_URL, WATCH_STATUS_RETRY (seconds),
 * WATCH_MAIN_CHECKOUT (where a restart runs from), TELEMETRY_URL; LAUNCH_STALE, set by launch.sh, is said in the line;
 * CLAUDE_CODE_SESSION_ID, Claude Code's, names the session a brief's session runs in.
 */
public final class Main {

    /** Longer than a pass takes, so a {@code done} waits one out; a launch held past it is said, never broken. */
    private static final Duration LOCK_WAIT = Duration.ofMinutes(5);
    private static final Duration STATUS_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration QUERY_TIMEOUT = Duration.ofSeconds(20);

    private final Map<String, String> env;
    private final Path top;
    private final InstantSource clock;
    private final PrintStream out;
    private final PrintStream err;

    public Main(Map<String, String> env, Path top, InstantSource clock, PrintStream out, PrintStream err) {
        this.env = env;
        this.top = top;
        this.clock = clock;
        this.out = out;
        this.err = err;
    }

    public static void main(String[] args) {
        System.exit(new Main(System.getenv(), Path.of("").toAbsolutePath(), InstantSource.system(), System.out, System.err).run(args));
    }

    /** 0 done; 1 the command failed, said; 2 misused. */
    public int run(String... args) {
        boolean pass = args.length == 1 && args[0].equals("pass");
        boolean spend = args.length == 2 && args[0].equals("spend");
        boolean done = args.length == 3 && args[0].equals("done");
        if (!pass && !spend && !done) {
            err.println("usage: launcher pass | launcher spend <token> | launcher done <token> \"<what was found>\"");
            return 2;
        }
        Path runs = Path.of(env.getOrDefault("GARRISON_RUNS", "C:/mc-state/garrison"));
        Optional<Path> projects = Optional.ofNullable(env.get("CLAUDE_PROJECTS")).map(Path::of)
                .or(() -> Optional.ofNullable(env.get("USERPROFILE")).map(home -> Path.of(home, ".claude", "projects")));
        Places places = new Places(runs.resolve("runs.log"), Path.of(env.getOrDefault("WATCH_STATE", runs.resolve("watch").toString())),
                Path.of(env.getOrDefault("LAUNCHER_STATE", "C:/mc-state/launcher")), projects);
        try {
            if (spend) {
                return new Sessions(places, new Codec(), clock, LOCK_WAIT).spend(args[1], out, err);
            }
            if (done) {
                return new Sessions(places, new Codec(), clock, LOCK_WAIT).done(args[1], args[2], err);
            }
            String retry = env.getOrDefault("WATCH_STATUS_RETRY", "45");
            if (!retry.matches("[0-9]{1,4}")) {
                err.println("launcher: WATCH_STATUS_RETRY is seconds, not '" + retry + "'");
                return 2;
            }
            String status = env.getOrDefault("GARRISON_STATUS_URL", "http://127.0.0.1:8125/status");
            Setting setting = new Setting(slashed(top), env.getOrDefault("WATCH_MAIN_CHECKOUT", "C:/github/jayessdeesea/minecraft"), status,
                    env.getOrDefault("LAUNCH_STALE", ""), env.getOrDefault("CLAUDE_CODE_SESSION_ID", ""));
            Queries queries = new TelemetryQueries(top.resolve("tools").resolve("ops"), env.getOrDefault("TELEMETRY_URL", "http://127.0.0.1:8123"),
                    QUERY_TIMEOUT);
            GarrisonStatus garrison = new GarrisonStatus(URI.create(status), Duration.ofSeconds(Long.parseLong(retry)), STATUS_TIMEOUT);
            return new WatchPass(places, queries, garrison, clock, LOCK_WAIT, setting, out, err).pass();
        } catch (RuntimeException e) {
            err.println("launcher: " + args[0] + " failed: " + e);
            return 1;
        }
    }

    private static String slashed(Path path) {
        return path.toAbsolutePath().normalize().toString().replace('\\', '/');
    }
}
