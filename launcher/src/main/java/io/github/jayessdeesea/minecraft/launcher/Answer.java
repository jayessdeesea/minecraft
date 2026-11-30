package io.github.jayessdeesea.minecraft.launcher;

import java.util.List;

/**
 * What the store answered one query: rows (none when its rule holds), no answer at all, or the query refused.
 * {@code said} is what the store or the transport said when it gave no rows; for the control, its line as given.
 */
public record Answer(String assertion, Severity severity, Outcome outcome, List<Row> rows, String said) {

    public enum Outcome {
        ROWS,
        NO_ANSWER,
        REFUSED
    }

    public Answer {
        rows = List.copyOf(rows);
    }
}
