package io.github.jayessdeesea.minecraft.launcher;

import java.time.Instant;

/** The build running: the last line of runs.log - {@code <name> <started, UTC> <commit> <PID>}. */
public record Run(String name, Instant started, String commit, String pid) {
}
