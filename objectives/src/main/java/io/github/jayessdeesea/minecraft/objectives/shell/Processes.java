package io.github.jayessdeesea.minecraft.objectives.shell;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * A program run to its end within a bound: its environment exactly the one given - the shell's, injected, never this
 * process's own - its input written and its output read on threads of their own, so neither fills a pipe and stalls it.
 * One that outlives its bound is ended, its tree with it, and that is loud.
 */
final class Processes {

    /** What a program said and how it ended. */
    record Ran(int exit, byte[] out, String err) {

        String text() {
            return new String(out, StandardCharsets.UTF_8);
        }
    }

    private Processes() {
    }

    static Ran run(List<String> command, Path dir, Map<String, String> env, byte[] stdin, Duration timeout) {
        ProcessBuilder builder = new ProcessBuilder(command);
        if (dir != null) {
            builder.directory(dir.toFile());
        }
        builder.environment().clear();
        builder.environment().putAll(env);
        Process process;
        try {
            process = builder.start();
        } catch (IOException e) {
            throw new UncheckedIOException(String.join(" ", command) + " not started", e);
        }
        CompletableFuture<Void> in = CompletableFuture.runAsync(() -> {
            try (OutputStream o = process.getOutputStream()) {
                o.write(stdin);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        CompletableFuture<byte[]> out = CompletableFuture.supplyAsync(() -> all(process.getInputStream()));
        CompletableFuture<byte[]> err = CompletableFuture.supplyAsync(() -> all(process.getErrorStream()));
        try {
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                throw new IllegalStateException(String.join(" ", command) + ": no answer in " + timeout.toSeconds() + " s");
            }
            in.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            return new Ran(process.exitValue(), out.get(timeout.toMillis(), TimeUnit.MILLISECONDS),
                    new String(err.get(timeout.toMillis(), TimeUnit.MILLISECONDS), StandardCharsets.UTF_8));
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException(String.join(" ", command) + ": its output not read", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted running " + String.join(" ", command), e);
        }
    }

    private static byte[] all(InputStream stream) {
        try (InputStream s = stream) {
            return s.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
