package io.github.jayessdeesea.minecraft.launcher;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What one pass read, at {@code at}: the build running; the soldiers {@code GET /status} listed - none when it gave no
 * answer - and {@code statusSaid}, why it gave none, or the URL that answered; the control's answer and its count of
 * status rows, none when no count was read; and each assertion's answer in the order asked. An assertion of the pass's
 * set not asked - the store stopped answering before it - has no answer, and is in {@code unasked} by its severity.
 */
public record Observed(Instant at, Run run, Optional<Integer> soldiers, String statusSaid, Answer control,
                       Optional<Long> statusRows, List<Answer> answers, Map<String, Severity> unasked) {

    public Observed {
        answers = List.copyOf(answers);
        unasked = Map.copyOf(unasked);
    }
}
