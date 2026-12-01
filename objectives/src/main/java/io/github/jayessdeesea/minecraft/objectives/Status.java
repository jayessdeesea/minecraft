package io.github.jayessdeesea.minecraft.objectives;

import java.util.Arrays;
import java.util.Optional;

/** An item's {@code status:}, the seven words of backlog/README.md, "Item format". */
public enum Status {
    PROPOSED("proposed"),
    READY("ready"),
    IN_PROGRESS("in-progress"),
    BLOCKED("blocked"),
    NEEDS_DECISION("needs-decision"),
    LANDED("landed"),
    REWORK("rework");

    private final String word;

    Status(String word) {
        this.word = word;
    }

    public String word() {
        return word;
    }

    /** The status a front matter's word names, exactly as written; empty for any other word. */
    public static Optional<Status> of(String word) {
        return Arrays.stream(values()).filter(s -> s.word.equals(word)).findFirst();
    }
}
