package io.github.jayessdeesea.minecraft.launcher;

/**
 * One entry of an assistant turn in a Claude Code transcript: its message id and its usage's four counts. A turn is
 * written as several entries of one id while it streams, each carrying the turn's usage so far, so a transcript's last
 * entry is its last turn's.
 */
public record Turn(String id, long input, long cacheRead, long cacheCreation, long output) {

    /** The turn's context - input, cache read, cache write and output - the measure an agent's completion reports. */
    public long context() {
        return input + cacheRead + cacheCreation + output;
    }
}
