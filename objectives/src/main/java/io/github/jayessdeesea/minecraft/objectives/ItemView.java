package io.github.jayessdeesea.minecraft.objectives;

import java.util.List;
import java.util.Objects;

/**
 * An item as the dispatcher reads it: its {@code status:}, its {@code stream:} and its Questions. {@code status} is
 * none exactly when the item can't be read, and then {@code unreadable} says why; nothing else of it is judged.
 */
public record ItemView(ItemPath path, Status status, String stream, List<Question> questions, String unreadable) {

    public ItemView {
        Objects.requireNonNull(path, "the item's path");
        questions = List.copyOf(questions);
        if ((status == null) == (unreadable == null)) {
            throw new IllegalArgumentException(path + ": a status, or why there is none - one of them");
        }
    }

    /** The item {@code path} can't be read, for {@code why}. */
    public static ItemView unreadable(ItemPath path, String why) {
        return new ItemView(path, null, null, List.of(), why);
    }

    /** Whether any of its Questions waits for its answer. */
    public boolean asks() {
        return questions.stream().anyMatch(q -> !q.answered());
    }

    /** Whether its round of Questions is answered: it holds some, and none is open. */
    public boolean answered() {
        return !questions.isEmpty() && !asks();
    }
}
