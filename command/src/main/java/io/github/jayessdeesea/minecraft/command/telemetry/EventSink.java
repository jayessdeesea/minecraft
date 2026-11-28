package io.github.jayessdeesea.minecraft.command.telemetry;

import java.util.List;

/**
 * Where the force's events go: the store in the garrison, memory in a test. Called from a soldier's tick, so it
 * returns at once and never throws for a store that's down: what it can't keep it counts.
 */
public interface EventSink {

    void accept(ForceEvent event);

    /**
     * What has gone wrong sending since this was last asked, a line each, for the dawn review; then forgotten. A sink
     * that sends nowhere has nothing to say.
     */
    default List<String> faults() {
        return List.of();
    }
}
