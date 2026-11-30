package io.github.jayessdeesea.minecraft.landing.shell;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * {@code land}'s arguments: one message file, as given - its caller resolves it against the working directory - and,
 * in any order, {@code --timeout <minutes>} (a whole number, none below 0) or {@code --detach}, never both. Pure; in the
 * shell for its {@link Path}, which the pure core does not take.
 */
record LandArgs(Path message, Optional<Duration> timeout, boolean detach) {

    /** The arguments after {@code land}; any it cannot read - one of them missing, doubled, bad or unknown - throws. */
    static LandArgs parse(List<String> args) {
        Optional<String> file = Optional.empty();
        Optional<Duration> timeout = Optional.empty();
        boolean detach = false;
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i);
            if (arg.equals("--timeout")) {
                if (timeout.isPresent() || i + 1 == args.size()) {
                    throw new IllegalArgumentException("--timeout takes one value, once");
                }
                timeout = Optional.of(minutes(args.get(++i)));
            } else if (arg.equals("--detach")) {
                if (detach) {
                    throw new IllegalArgumentException("--detach given twice");
                }
                detach = true;
            } else if (arg.startsWith("-")) {
                throw new IllegalArgumentException("no such flag: " + arg);
            } else if (file.isPresent()) {
                throw new IllegalArgumentException("one message file, not " + file.get() + " and " + arg);
            } else {
                file = Optional.of(arg);
            }
        }
        if (file.isEmpty()) {
            throw new IllegalArgumentException("no message file");
        }
        if (detach && timeout.isPresent()) {
            throw new IllegalArgumentException("--detach waits for nothing: no --timeout with it");
        }
        return new LandArgs(Path.of(file.get()), timeout, detach);
    }

    private static Duration minutes(String value) {
        long minutes;
        try {
            minutes = Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("--timeout takes whole minutes, not " + value);
        }
        if (minutes < 0) {
            throw new IllegalArgumentException("--timeout takes whole minutes, none below 0, not " + value);
        }
        return Duration.ofMinutes(minutes);
    }
}
