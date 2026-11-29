package io.github.jayessdeesea.minecraft.landing.shell;

import io.github.jayessdeesea.minecraft.landing.Integrator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Before a verify the watchdog ended is killed, {@code jcmd <pid> Thread.print} for each JVM in its tree: what tells a
 * deadlock from a wait. The text is taken before the kill and written after it, when nothing of the verify still holds
 * the kept log open to write over it. Each JVM is bounded by {@code each}, all of them by {@code all} (the run budget's
 * allowance, {@link Integrator#DUMPS}); a JVM past the bound is not dumped, and says so. A dump is a witness: one that
 * fails says so in the text and ends nothing.
 *
 * @param jcmd the JDK's jcmd - by default beside the java this process runs on, the JDK the task's verify builds with
 * @param each how long one JVM's dump may take before its jcmd is ended
 * @param all  how long the dumps may take in all
 */
public record ThreadDumps(Path jcmd, Duration each, Duration all) {

    /** Twenty seconds a JVM (operator, 2026-11-27). */
    public static final Duration EACH = Duration.ofSeconds(20);
    /** How long an ended jcmd is waited on to be gone. */
    private static final long ENDED_MILLIS = 1000;

    /** jcmd beside the running java, twenty seconds a JVM, the run budget's allowance in all. */
    public static ThreadDumps ofThisJdk() {
        boolean windows = System.getProperty("os.name", "").startsWith("Windows");
        return new ThreadDumps(Path.of(System.getProperty("java.home"), "bin", windows ? "jcmd.exe" : "jcmd"), EACH,
                Integrator.DUMPS);
    }

    /** Whether a process's command names a java launcher: {@code java}, {@code javaw}, with or without {@code .exe}. */
    static boolean isJvm(Optional<String> command) {
        return command.map(c -> Path.of(c).getFileName().toString().toLowerCase(Locale.ROOT))
                .filter(name -> name.equals("java") || name.equals("java.exe") || name.equals("javaw")
                        || name.equals("javaw.exe"))
                .isPresent();
    }

    /**
     * One dump for each JVM among {@code members}, in turn, each jcmd's output through a file of its own in {@code dir}:
     * the text to keep, a header line first.
     */
    String take(List<ProcessHandle> members, Path dir, Clock clock) {
        List<ProcessHandle> jvms = members.stream().filter(p -> isJvm(p.info().command())).toList();
        StringBuilder text = new StringBuilder();
        line(text, "--- before the kill: " + jvms.size() + " JVM(s) of " + members.size() + " process(es) in the"
                + " verify's tree, a thread dump each");
        Instant until = clock.instant().plus(all);
        for (ProcessHandle jvm : jvms) {
            Duration left = Duration.between(clock.instant(), until);
            if (Thread.currentThread().isInterrupted()) {
                line(text, "--- jcmd " + jvm.pid() + " not run: interrupted");
                continue;
            }
            if (left.compareTo(Duration.ofSeconds(1)) < 0) {
                line(text, "--- jcmd " + jvm.pid() + " not run: the dumps' " + all + " gone");
                continue;
            }
            dump(jvm, dir, left.compareTo(each) < 0 ? left : each, text);
        }
        return text.toString();
    }

    private void dump(ProcessHandle jvm, Path dir, Duration bound, StringBuilder text) {
        line(text, "--- jcmd " + jvm.pid() + " Thread.print: " + jvm.info().commandLine().orElse("(its command unread)"));
        Path out;
        try {
            out = Files.createTempFile(dir, "jcmd-" + jvm.pid() + "-", ".txt");
        } catch (IOException e) {
            line(text, "--- no file for jcmd's output: " + e.getMessage());
            return;
        }
        try {
            Process p;
            try {
                p = new ProcessBuilder(jcmd.toString(), Long.toString(jvm.pid()), "Thread.print")
                        .redirectErrorStream(true).redirectOutput(out.toFile()).start();
                p.getOutputStream().close();
            } catch (IOException e) {
                line(text, "--- jcmd did not start: " + e.getMessage());
                return;
            }
            try {
                if (!p.waitFor(bound.toMillis(), TimeUnit.MILLISECONDS)) {
                    p.destroyForcibly();
                    p.waitFor(ENDED_MILLIS, TimeUnit.MILLISECONDS);
                    read(out, text);
                    line(text, "--- jcmd " + jvm.pid() + " ended after " + bound + ": no whole dump");
                    return;
                }
            } catch (InterruptedException e) {
                p.destroyForcibly();
                Thread.currentThread().interrupt();
                line(text, "--- jcmd " + jvm.pid() + " interrupted");
                return;
            }
            read(out, text);
            if (p.exitValue() != 0) {
                line(text, "--- jcmd " + jvm.pid() + " exited " + p.exitValue());
            }
        } finally {
            try {
                Files.deleteIfExists(out);
            } catch (IOException e) {
                // a jcmd still holding it: the file is left beside the log
            }
        }
    }

    private static void read(Path out, StringBuilder text) {
        try {
            String said = new String(Files.readAllBytes(out), StandardCharsets.UTF_8);
            text.append(said);
            if (!said.isEmpty() && !said.endsWith("\n")) {
                text.append(System.lineSeparator());
            }
        } catch (IOException e) {
            line(text, "--- jcmd's output unread: " + e.getMessage());
        }
    }

    private static void line(StringBuilder text, String line) {
        text.append(line).append(System.lineSeparator());
    }
}
