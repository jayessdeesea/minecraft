package io.github.jayessdeesea.minecraft.objectives.shell;

import io.github.jayessdeesea.minecraft.objectives.Digest;
import io.github.jayessdeesea.minecraft.objectives.Dispatch;
import io.github.jayessdeesea.minecraft.objectives.Dispatcher;
import io.github.jayessdeesea.minecraft.objectives.Setting;

import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Map;
import java.util.Optional;

/**
 * {@code objective dispatch} prints the digest of what the dispatcher would start and writes nothing; {@code dispatch
 * --shadow}, which launch.sh runs before each pass, prints nothing and writes what {@link Shadow} says. Every place is
 * the environment's to move: OBJECTIVES_STATE (the dispatcher's state and dispatch.lock), LANDING_ARGS (the installed
 * landing tool's argument file) and LANDING_JAVA, GARRISON_RUNS (where the watch log is), OBJECTIVES_MAIN_CHECKOUT (where
 * a brief's worktree is made from), OBJECTIVES_MAIN_REF (the ref read as main, origin/main; from any worktree or
 * subdirectory, the repository's top). Starts made are read from, and in shadow made under, refs/dispatch-shadow/.
 */
public final class Objective {

    /** Longer than a pass takes; a lock held past it is an error of this pass, never broken. */
    private static final Duration LOCK_WAIT = Duration.ofMinutes(2);
    private static final Duration GIT_TIMEOUT = Duration.ofSeconds(60);
    private static final Duration QUEUE_TIMEOUT = Duration.ofSeconds(60);
    private static final String USAGE = "usage: objective dispatch [--shadow]";

    private final Map<String, String> env;
    private final Path top;
    private final InstantSource clock;
    private final PrintStream out;
    private final PrintStream err;
    private final Duration lockWait;

    public Objective(Map<String, String> env, Path top, InstantSource clock, PrintStream out, PrintStream err) {
        this(env, top, clock, out, err, LOCK_WAIT);
    }

    Objective(Map<String, String> env, Path top, InstantSource clock, PrintStream out, PrintStream err, Duration lockWait) {
        this.env = Map.copyOf(env);
        this.top = top;
        this.clock = clock;
        this.out = out;
        this.err = err;
        this.lockWait = lockWait;
    }

    public static void main(String[] args) {
        System.exit(new Objective(System.getenv(), Path.of("").toAbsolutePath(), InstantSource.system(), System.out, System.err)
                .run(args));
    }

    /** 0 done; 1 the pass failed, said - in shadow, a line of dispatch.log too; 2 misused. */
    public int run(String... args) {
        boolean plain = args.length == 1 && args[0].equals("dispatch");
        boolean shadow = args.length == 2 && args[0].equals("dispatch") && args[1].equals("--shadow");
        if (!plain && !shadow) {
            err.println(USAGE);
            return 2;
        }
        if (plain) {
            try {
                Instant now = clock.instant();
                Gather gather = gather();
                Gathered g = gather.gather();
                Dispatch d = Dispatcher.decide(g.queue(), g.facts(), g.started(), now);
                out.print(Digest.text(d, g.queue(), g.facts(), now));
                return 0;
            } catch (RuntimeException e) {
                err.println("objective dispatch failed: " + e);
                return 1;
            }
        }
        Shadow.Places places = new Shadow.Places(Path.of(env.getOrDefault("OBJECTIVES_STATE", "C:/mc-state/objectives")),
                Path.of(env.getOrDefault("GARRISON_RUNS", "C:/mc-state/garrison")).resolve("watch-log.md"));
        Setting setting = new Setting(env.getOrDefault("OBJECTIVES_MAIN_CHECKOUT", "C:/github/jayessdeesea/minecraft"));
        Instant now = clock.instant();
        try {
            Optional<DispatchLock.Held> lock = DispatchLock.acquire(places.lock(), lockWait);
            if (lock.isEmpty()) {
                throw new IllegalStateException(places.lock() + " held by another pass past " + lockWait.toSeconds() + " s");
            }
            try (DispatchLock.Held held = lock.get()) {
                // the pass's time is the lock's, not the wait's: a start is never dated before the one it follows
                now = clock.instant();
                Gather gather = gather();
                new Shadow(places, gather, gather.refs(), setting).pass(now);
            }
            return 0;
        } catch (RuntimeException e) {
            err.println("objective dispatch --shadow failed: " + e);
            try {
                StateFiles.append(places.log(), now + " error " + String.valueOf(e.getMessage()).replace('\n', ' ') + "\n");
            } catch (RuntimeException logged) {
                err.println("and its line not written to " + places.log() + ": " + logged);
            }
            return 1;
        }
    }

    /** What a pass reads, run at the top of the repository {@code top} is in, main the ref OBJECTIVES_MAIN_REF names. */
    private Gather gather() {
        Path root = Path.of(new Git(top, env, GIT_TIMEOUT).ok("rev-parse", "--show-toplevel").strip());
        Git git = new Git(root, env, GIT_TIMEOUT);
        return new Gather(git, new LandingState(env, Path.of(env.getOrDefault("LANDING_ARGS", "C:/mc-state/landing/landing.args")),
                env.getOrDefault("LANDING_JAVA", "java"), QUEUE_TIMEOUT), new Refs(git, Refs.SHADOW),
                env.getOrDefault("OBJECTIVES_MAIN_REF", "origin/main"));
    }
}
