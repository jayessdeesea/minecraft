package io.github.jayessdeesea.minecraft.objectives.shell;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A stand-in for the installed landing tool, started as it is on an argument file: {@code <dir> state --json} prints
 * {@code <dir>/state.json} to stdout and {@code <dir>/stderr} to stderr, sleeps {@code <dir>/sleep} seconds if that is
 * there, and exits {@code <dir>/exit}; it notes each call's arguments in {@code <dir>/calls}.
 */
public final class FakeLanding {

    private FakeLanding() {
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        Path dir = Path.of(args[0]);
        Files.writeString(dir.resolve("calls"), String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)) + "\n",
                StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        Path sleep = dir.resolve("sleep");
        if (Files.exists(sleep)) {
            Thread.sleep(Long.parseLong(Files.readString(sleep).strip()) * 1000);
        }
        System.out.print(read(dir.resolve("state.json")));
        System.out.flush();
        System.err.print(read(dir.resolve("stderr")));
        System.err.flush();
        String exit = read(dir.resolve("exit")).strip();
        System.exit(exit.isEmpty() ? 0 : Integer.parseInt(exit));
    }

    private static String read(Path file) throws IOException {
        return Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
    }
}
