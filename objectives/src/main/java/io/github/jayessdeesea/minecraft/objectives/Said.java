package io.github.jayessdeesea.minecraft.objectives;

import java.util.Objects;

/** One thing said: what, about which item, entry or start ({@code subject}), and its line. */
public record Said(Saying what, String subject, String line) {

    public Said {
        Objects.requireNonNull(what, "what is said");
        Objects.requireNonNull(subject, "what it is said of");
        Objects.requireNonNull(line, "its line");
    }
}
