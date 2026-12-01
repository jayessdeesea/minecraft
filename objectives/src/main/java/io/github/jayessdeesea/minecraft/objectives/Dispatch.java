package io.github.jayessdeesea.minecraft.objectives;

import java.util.List;

/**
 * One pass's answer: every start not yet made, oldest first; the one to make now, if any - none while the queue is
 * halted, and while a question waits only an answer's; what is said; and the items whose open Question holds the rest.
 */
public record Dispatch(List<Start> starts, Start next, List<Said> said, List<ItemPath> questionsWaiting) {

    public Dispatch {
        starts = List.copyOf(starts);
        said = List.copyOf(said);
        questionsWaiting = List.copyOf(questionsWaiting);
    }
}
