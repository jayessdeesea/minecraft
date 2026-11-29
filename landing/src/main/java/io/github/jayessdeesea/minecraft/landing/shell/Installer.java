package io.github.jayessdeesea.minecraft.landing.shell;

import io.github.jayessdeesea.minecraft.landing.ExitCode;
import io.github.jayessdeesea.minecraft.landing.InstalledJar;
import io.github.jayessdeesea.minecraft.landing.Prune;
import io.github.jayessdeesea.minecraft.landing.Sha;

import java.io.IOException;
import java.io.PrintStream;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.random.RandomGenerator;
import java.util.stream.Stream;

/**
 * {@code landing install <built jar> <built-from> <git dir> <sh dir> <mvn dir> [<key>=<value> ...]}, run by
 * install-landing.sh from the jar it has just built: the config's one writer, and the one writer of which jar is
 * installed. It never waits for the queue: under {@code install.lock} - another install's, never the integrator's, which
 * a run holds for hours - it writes the config whole (every key kept, a seed set only where there is none, and where git,
 * sh and mvn are, {@code tool.path}, which a scheduled task's PATH does not say), then the jar beside the others as
 * {@code landing-<built-from>.jar}, then {@code landing.args} naming it: the install's commit point. A process keeps the
 * jar it started from; a jar no process holds is pruned.
 */
final class Installer {

    static final String TOOL_PATH = "tool.path";
    /** Keys an install before the args file wrote; which jar is installed is landing.args's now, so they go. */
    static final List<String> GONE = List.of("jar.built-from", "jar.landing-change");
    static final String INSTALL_LOCK = "install.lock";
    /** The task as last registered on the args file, written by install-landing.sh after a /create that worked. */
    static final String TASK_XML = "task.xml";
    /** A refused move is tried this many times in all, waiting longer each time and out of step. */
    static final int MOVE_TRIES = 3;
    static final Duration FIRST_WAIT = Duration.ofMillis(250);
    static final String HEADER = """
            The landing queue's config, beside its jars: Java properties, written by landing install alone - every key kept,
            a path's colon and backslashes escaped as the format has them; tool.path set at each install. Which jar is
            installed is landing.args's, not the config's. A value edited by hand stays. At every install the task is made
            from it and compared with the one last registered, and registered again only when it differs or the task is
            absent: after a change to run.budget.minutes, or a JDK moved or updated, run tools/ops/install-landing.sh again.
            Under the task the verify builds on the JDK the task runs, not a JAVA_HOME of the user's.""";

    private Installer() {
    }

    /**
     * The config as an install leaves it: every key there kept with its value but those {@link #GONE}; a seed set only
     * where there is none; tool.path this install's.
     */
    static Properties merged(Properties existing, Map<String, String> seeds, List<String> toolDirs) {
        Properties merged = new Properties();
        seeds.forEach(merged::setProperty);
        existing.stringPropertyNames().forEach(key -> merged.setProperty(key, existing.getProperty(key)));
        GONE.forEach(merged::remove);
        merged.setProperty(TOOL_PATH, String.join(";", toolDirs));
        return merged;
    }

    /**
     * 0 installed; 1 a move refused {@link #MOVE_TRIES} times, named; 2 arguments it cannot read; 4 another install
     * runs. A config that would name no repo, or give a run budget with no room for one attempt, throws before anything
     * is made. {@code own} is the installing process's jar, never pruned; {@code sleeper} and {@code random} how a
     * refused move waits.
     */
    static int install(Path configFile, List<String> args, PrintStream out, Optional<Path> own, Sleeper sleeper,
                       RandomGenerator random) {
        if (args.size() < 5) {
            return usage(out);
        }
        Sha from;
        try {
            from = Sha.parse(args.get(1));
        } catch (IllegalArgumentException e) {
            out.println(e.getMessage());
            return ExitCode.USAGE;
        }
        Optional<Map<String, String>> seeds = seeds(args.subList(5, args.size()), out);
        if (seeds.isEmpty()) {
            return usage(out);
        }
        Path built = Path.of(args.get(0));
        Path home = configFile.toAbsolutePath().getParent();
        Path jar = home.resolve(InstalledJar.name(from));
        try {
            Properties existing = new Properties();
            if (Files.exists(configFile)) {
                try (Reader in = Files.newBufferedReader(configFile, StandardCharsets.UTF_8)) {
                    existing.load(in);
                }
            }
            Properties merged = merged(existing, seeds.get(), args.subList(2, 5));
            Config config = Config.of(merged, home);
            Files.createDirectories(home);
            Optional<IntegratorLock.Held> held = new IntegratorLock(home.resolve(INSTALL_LOCK)).tryAcquire();
            if (held.isEmpty()) {
                out.println("another install runs (" + home.resolve(INSTALL_LOCK) + "): install again when it is done");
                return ExitCode.HALTED;
            }
            try (IntegratorLock.Held h = held.get()) {
                Moves moves = new Moves(sleeper, random, out);
                Path next = configFile.resolveSibling(configFile.getFileName() + ".new");
                try (Writer write = Files.newBufferedWriter(next, StandardCharsets.UTF_8)) {
                    merged.store(write, HEADER);
                }
                if (!moves.move(next, configFile)) {
                    return ExitCode.REFUSED;
                }
                boolean there = Files.exists(jar);
                if (!there) {
                    Path copy = jar.resolveSibling(jar.getFileName() + ".new");
                    Files.copy(built, copy, StandardCopyOption.REPLACE_EXISTING);
                    if (!moves.move(copy, jar)) {
                        return ExitCode.REFUSED;
                    }
                }
                Prune.Before before = before(config.args());
                Path argsNext = config.args().resolveSibling(config.args().getFileName() + ".new");
                Files.createDirectories(argsNext.toAbsolutePath().getParent());
                Files.writeString(argsNext, InstalledJar.argsText(jar.toAbsolutePath().toString()), StandardCharsets.UTF_8);
                if (!moves.move(argsNext, config.args())) {
                    return ExitCode.REFUSED;
                }
                out.println("installed " + jar.getFileName() + (there ? " (there already, kept untouched)" : "") + ", built from "
                        + from + "; " + config.args() + " names it");
                prune(home, jar.getFileName().toString(), before, own.map(o -> o.getFileName().toString()),
                        Files.isRegularFile(home.resolve(TASK_XML)), out);
                return ExitCode.OK;
            }
        } catch (IOException e) {
            throw new UncheckedIOException("landing not installed at " + jar, e);
        }
    }

    /** The jar {@code args} names, if it is there and in form; read before it is replaced, it is the one named before. */
    static Optional<String> named(Path args) {
        try {
            return Files.isRegularFile(args) ? InstalledJar.named(Files.readString(args, StandardCharsets.UTF_8))
                    : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /**
     * What {@code args} said before it is replaced: none there; there but unreadable or not in form; or the jar it named,
     * by its file name.
     */
    static Prune.Before before(Path args) {
        if (!Files.exists(args)) {
            return new Prune.Before.None();
        }
        return named(args).<Prune.Before>map(jar -> new Prune.Before.Named(InstalledJar.fileName(jar)))
                .orElse(new Prune.Before.NotInForm());
    }

    /** Each candidate deleted; one Windows refuses - a process runs from it - kept for a later install, said in one line. */
    private static void prune(Path home, String now, Prune.Before before, Optional<String> own, boolean taskOnArgs,
                              PrintStream out) throws IOException {
        if (before instanceof Prune.Before.NotInForm) {
            out.println("landing.args not in form: nothing pruned");
            return;
        }
        List<String> names;
        try (Stream<Path> files = Files.list(home)) {
            names = files.map(f -> f.getFileName().toString()).sorted().toList();
        }
        List<String> kept = new ArrayList<>();
        for (String name : Prune.candidates(names, now, before, own, taskOnArgs)) {
            try {
                Files.delete(home.resolve(name));
                out.println("pruned " + name);
            } catch (NoSuchFileException gone) {
                // gone since the listing: nothing to prune
            } catch (FileSystemException refused) {
                kept.add(name);
            }
        }
        if (!kept.isEmpty()) {
            out.println("kept, a process runs from it: " + String.join(", ", kept));
        }
    }

    /** A move over its target, retried when refused: waiting longer each time, by up to a quarter more, out of step. */
    private record Moves(Sleeper sleeper, RandomGenerator random, PrintStream out) {
        boolean move(Path from, Path to) throws IOException {
            Duration wait = FIRST_WAIT;
            for (int tried = 1; ; tried++) {
                try {
                    Files.move(from, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                    return true;
                } catch (NoSuchFileException e) {
                    throw e;
                } catch (FileSystemException refused) {
                    if (tried == MOVE_TRIES) {
                        out.println("the move of " + from + " over " + to + " refused " + MOVE_TRIES + " times: " + refused
                                + "; nothing after it done - install again");
                        return false;
                    }
                    out.println("the move over " + to + " refused (" + refused.getReason() + "), try " + tried + " of "
                            + MOVE_TRIES + ": trying again in " + wait.toMillis() + " ms or so");
                    sleeper.sleep(wait.plusMillis(random.nextLong(wait.toMillis() / 4 + 1)));
                    wait = wait.multipliedBy(2);
                }
            }
        }
    }

    /** The seeds {@code key=value}, each key once and never empty; else none, said. */
    private static Optional<Map<String, String>> seeds(List<String> given, PrintStream out) {
        Map<String, String> seeds = new LinkedHashMap<>();
        for (String seed : given) {
            int eq = seed.indexOf('=');
            if (eq <= 0 || seeds.putIfAbsent(seed.substring(0, eq), seed.substring(eq + 1)) != null) {
                out.println("a seed is <key>=<value>, each key once: " + seed);
                return Optional.empty();
            }
        }
        return Optional.of(seeds);
    }

    private static int usage(PrintStream out) {
        out.println("usage: landing install <built jar> <built-from sha> <git dir> <sh dir> <mvn dir> [<key>=<value> ...]");
        return ExitCode.USAGE;
    }
}
