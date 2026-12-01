package io.github.jayessdeesea.minecraft.objectives.shell;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** git in one repository, with the shell's environment and a bound on each call; a call that fails is loud. */
final class Git {

    private final Path dir;
    private final Map<String, String> env;
    private final Duration timeout;

    Git(Path dir, Map<String, String> env, Duration timeout) {
        this.dir = dir;
        this.env = Map.copyOf(env);
        this.timeout = timeout;
    }

    /** git {@code args} with {@code stdin} and {@code more} in its environment, however it ended. */
    Processes.Ran run(List<String> args, String stdin, Map<String, String> more) {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(args);
        Map<String, String> all = new HashMap<>(env);
        all.putAll(more);
        return Processes.run(command, dir, all, stdin.getBytes(StandardCharsets.UTF_8), timeout);
    }

    /** git's output for {@code args}; a non-zero exit throws, naming what git said. */
    String ok(String... args) {
        Processes.Ran ran = run(List.of(args), "", Map.of());
        if (ran.exit() != 0) {
            throw new IllegalStateException("git " + String.join(" ", args) + " exited " + ran.exit() + ": " + ran.err().strip());
        }
        return ran.text();
    }

    /**
     * Each object {@code <rev>:<path>} as text, in order, by one {@code cat-file --batch}: none where git has no such
     * object - an item absent at that commit.
     */
    List<Optional<String>> show(List<String> specs) {
        List<Optional<String>> shown = new ArrayList<>();
        if (specs.isEmpty()) {
            return shown;
        }
        StringBuilder in = new StringBuilder();
        for (String spec : specs) {
            if (spec.contains("\n")) {
                throw new IllegalArgumentException("an object named across lines: " + spec);
            }
            in.append(spec).append('\n');
        }
        Processes.Ran ran = run(List.of("cat-file", "--batch"), in.toString(), Map.of());
        if (ran.exit() != 0) {
            throw new IllegalStateException("git cat-file --batch exited " + ran.exit() + ": " + ran.err().strip());
        }
        byte[] out = ran.out();
        int at = 0;
        for (String spec : specs) {
            int eol = indexOf(out, (byte) '\n', at);
            if (eol < 0) {
                throw new IllegalStateException("git cat-file --batch ended before " + spec);
            }
            String header = new String(out, at, eol - at, StandardCharsets.UTF_8);
            String[] parts = header.split(" ");
            if (header.endsWith(" missing") || header.endsWith(" ambiguous")) {
                shown.add(Optional.empty());
                at = eol + 1;
                continue;
            }
            if (parts.length != 3) {
                throw new IllegalStateException("git cat-file --batch said '" + header + "' of " + spec);
            }
            if (!parts[1].equals("blob")) {
                shown.add(Optional.empty());
            }
            int size = Integer.parseInt(parts[2]);
            if (parts[1].equals("blob")) {
                shown.add(Optional.of(new String(out, eol + 1, size, StandardCharsets.UTF_8)));
            }
            at = eol + 1 + size + 1;
        }
        return shown;
    }

    private static int indexOf(byte[] bytes, byte b, int from) {
        for (int i = from; i < bytes.length; i++) {
            if (bytes[i] == b) {
                return i;
            }
        }
        return -1;
    }

    /** A time as git's {@code %cI} or {@code iso-strict} writes it. */
    static Instant time(String iso) {
        return OffsetDateTime.parse(iso.strip()).toInstant();
    }
}
