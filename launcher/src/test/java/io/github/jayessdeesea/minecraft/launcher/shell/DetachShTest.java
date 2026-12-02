package io.github.jayessdeesea.minecraft.launcher.shell;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * deploy.sh's launch line - {@code GARRISON_RUN=... sh tools/ops/detach.sh tools/ops/start-garrison.sh} - started from
 * a shell the way a Claude Code Bash call starts it, the shell then killed as a timed-out call is: the stand-in for
 * start-garrison.sh, start-garrison.sh's shape (sh, then {@code exec} of a native program), is still running, with the
 * caller's directory and environment. The line before, {@code nohup ... &}, is the control: its stand-in dies with the
 * shell's process group, so a row that lives shows the kill reached what it should have. Slow: a PowerShell start a row.
 */
@Tag("slow")
@EnabledOnOs(OS.WINDOWS)
class DetachShTest {

    private static final Path OPS = Path.of("..", "tools", "ops").toAbsolutePath().normalize();
    private static final Duration STARTED = Duration.ofSeconds(30);
    private static final Duration RELEASED = Duration.ofSeconds(30);
    private static final Duration SETTLE = Duration.ofSeconds(3);
    private static final Duration DIES = Duration.ofSeconds(15);

    @TempDir
    Path dir;

    private static String slash(Path path) {
        return path.toAbsolutePath().toString().replace('\\', '/');
    }

    /**
     * Each launch line, killed each way: {@code group} is SIGKILL to the shell's MSYS process group, which reaches the
     * stub an {@code exec} of a native program leaves and so the program; {@code tree} is {@code taskkill /T}, every
     * process whose parent PID leads back to the shell. The old line lives through a tree kill too - an MSYS exec breaks
     * the parent chain - so the group kill is the one that tells the two lines apart.
     */
    @ParameterizedTest(name = "{0}, killed by {1}: alive={2}")
    @CsvSource({
            "nohup, group, false",
            "nohup, tree, true",
            "detach, group, true",
            "detach, tree, true",
    })
    void whetherTheStandInLivesThroughEachKill(String line, String kill, boolean alive) throws Exception {
        Files.writeString(dir.resolve("standin.sh"), "echo \"$PROBE\" > probe\ncygpath -m \"$(pwd)\" > dir\n"
                + "exec powershell -NoProfile -NonInteractive -Command '$PID | Out-File -Encoding ascii winpid; Start-Sleep 120'\n");
        String launch = switch (line) {
            case "nohup" -> "PROBE=" + line + " nohup sh standin.sh > /dev/null 2>&1 &";
            case "detach" -> "PROBE=" + line + " sh '" + slash(OPS.resolve("detach.sh")) + "' standin.sh";
            default -> throw new IllegalArgumentException(line);
        };
        Process caller = new ProcessBuilder("sh", "-c", "echo $$ > caller; " + launch + "\nexec sleep 300")
                .directory(dir.toFile()).redirectErrorStream(true).redirectOutput(dir.resolve("caller.out").toFile()).start();
        Optional<ProcessHandle> standIn = Optional.empty();
        try {
            long pid = standInPid();
            standIn = ProcessHandle.of(pid);
            assertTrue(standIn.isPresent(), "the stand-in " + pid + " was running before the kill");
            assertEquals(line, Files.readString(dir.resolve("probe")).strip(), "the caller's environment");
            assertEquals(slash(dir).toLowerCase(), Files.readString(dir.resolve("dir")).strip().toLowerCase(),
                    "the caller's directory");
            switch (kill) {
                case "group" -> assertEquals(0, run("sh", "-c", "kill -9 -- -" + Files.readString(dir.resolve("caller")).strip()));
                case "tree" -> assertEquals(0, run("taskkill", "/T", "/F", "/PID", Long.toString(caller.pid())));
                default -> throw new IllegalArgumentException(kill);
            }
            assertTrue(caller.waitFor(10, TimeUnit.SECONDS), "the caller was killed");
            // A death can land late under a loaded verify: one expected is waited for; one not, given a few seconds to
            // come - a stand-in dying later than that is missed, the price of not waiting the full limit a row.
            if (alive) {
                Thread.sleep(SETTLE.toMillis());
                assertTrue(standIn.get().isAlive(), "the stand-in died: " + Files.readString(dir.resolve("caller.out")));
            } else {
                assertTrue(ended(standIn.get()), "the stand-in outlived the kill: " + Files.readString(dir.resolve("caller.out")));
            }
        } finally {
            run("taskkill", "/T", "/F", "/PID", Long.toString(caller.pid()));
            if (Files.exists(dir.resolve("caller"))) {
                run("sh", "-c", "kill -9 -- -" + Files.readString(dir.resolve("caller")).strip());
            }
            caller.waitFor(10, TimeUnit.SECONDS);
            if (standIn.isEmpty()) {
                standIn = late();
            }
            standIn.ifPresent(ProcessHandle::destroyForcibly);
            awaitReleased();
        }
    }

    private static boolean ended(ProcessHandle process) throws InterruptedException {
        try {
            process.onExit().get(DIES.toMillis(), TimeUnit.MILLISECONDS);
            return true;
        } catch (TimeoutException | ExecutionException late) {
            return !process.isAlive();
        }
    }

    /**
     * Waits until no process is in the directory, so @TempDir can delete it: a kill returns before the process is gone,
     * and the MSYS stubs above an exec'd program (sh, sleep) end only after it. Windows refuses to rename a directory a
     * process is in, so a rename there and back is the test; past the limit, @TempDir's own failure says what held it.
     * Once moved aside, only the move back is tried again, and one that never succeeds fails the row: @TempDir skips a
     * directory that isn't there, so a lost one would pass in silence.
     */
    private void awaitReleased() throws InterruptedException {
        Path aside = dir.resolveSibling(dir.getFileName() + "-released");
        Instant until = Instant.now().plus(RELEASED);
        while (Instant.now().isBefore(until)) {
            try {
                Files.move(dir, aside);
            } catch (IOException held) {
                Thread.sleep(200);
                continue;
            }
            IOException back = null;
            while (Instant.now().isBefore(until.plus(RELEASED))) {
                try {
                    Files.move(aside, dir);
                    return;
                } catch (IOException e) {
                    back = e;
                    Thread.sleep(200);
                }
            }
            throw new AssertionError("the test's directory, moved aside to see it free, couldn't be moved back: " + aside, back);
        }
    }

    private long standInPid() throws IOException, InterruptedException {
        Path file = dir.resolve("winpid");
        Instant until = Instant.now().plus(STARTED);
        while (Instant.now().isBefore(until)) {
            if (Files.exists(file)) {
                String text = Files.readString(file, StandardCharsets.US_ASCII).strip();
                if (!text.isEmpty()) {
                    return Long.parseLong(text);
                }
            }
            Thread.sleep(200);
        }
        throw new AssertionError("the stand-in never wrote its pid: " + Files.readString(dir.resolve("caller.out")));
    }

    /** A stand-in that wrote its pid after the row stopped waiting, so cleanup still ends it. */
    private Optional<ProcessHandle> late() throws IOException {
        Path file = dir.resolve("winpid");
        String text = Files.exists(file) ? Files.readString(file, StandardCharsets.US_ASCII).strip() : "";
        return text.matches("\\d+") ? ProcessHandle.of(Long.parseLong(text)) : Optional.empty();
    }

    /** Runs a kill and gives its exit: the kills of cleanup may find nothing left, so only a row's own kill asserts it. */
    private static int run(String... command) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        assertTrue(p.waitFor(30, TimeUnit.SECONDS), String.join(" ", command) + " didn't end");
        return p.exitValue();
    }
}
