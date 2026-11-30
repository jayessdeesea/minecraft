package io.github.jayessdeesea.minecraft.launcher;

import java.time.Instant;
import java.time.format.DateTimeParseException;

/** runs.log's last line, read: the build running, no run line at all, or a line whose start can't be read. */
public sealed interface RunLine {

    record Read(Run run) implements RunLine {
    }

    /** No line, or fewer than the three fields every run line has - name, start, commit. */
    record NoRun() implements RunLine {
    }

    record Unreadable(String name, String commit, String start) implements RunLine {
    }

    /** {@code line} null or blank is no run line. */
    static RunLine of(String line) {
        String[] fields = line == null || line.isBlank() ? new String[0] : line.trim().split("\\s+");
        if (fields.length < 3) {
            return new NoRun();
        }
        Instant started;
        try {
            started = Instant.parse(fields[1]);
        } catch (DateTimeParseException e) {
            return new Unreadable(fields[0], fields[2], fields[1]);
        }
        return new Read(new Run(fields[0], started, fields[2], fields.length > 3 ? fields[3] : ""));
    }
}
