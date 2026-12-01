package io.github.jayessdeesea.minecraft.objectives;

/**
 * One entry of an item's {@code ## Questions} list: its number, the stage its answer sends the item back to
 * ({@code returns-to:}, none when it names no one stage), and whether its {@code answer:} is written. Open while it is
 * not; it holds sessions only on a {@code needs-decision} item (backlog/README.md, "Item format").
 */
public record Question(int n, ReturnsTo returnsTo, boolean answered) {

    public Question {
        if (n < 0) {
            throw new IllegalArgumentException("a question numbered " + n);
        }
    }
}
