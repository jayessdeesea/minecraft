package io.github.jayessdeesea.minecraft.objectives.shell;

import io.github.jayessdeesea.minecraft.objectives.ItemFacts;
import io.github.jayessdeesea.minecraft.objectives.Queue;
import io.github.jayessdeesea.minecraft.objectives.Started;

import java.util.List;

/** What a pass decides over: the queue, every item's facts - those at HEAD and those an entry names - and the starts made. */
record Gathered(Queue queue, List<ItemFacts> facts, List<Started> started) {

    Gathered {
        facts = List.copyOf(facts);
        started = List.copyOf(started);
    }
}
