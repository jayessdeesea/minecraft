package io.github.jayessdeesea.minecraft.launcher.shell;

import java.nio.file.Path;
import java.util.Optional;

/**
 * Where a pass reads and writes: runs.log, the build running's ledger; the watch's state directory - pass.json,
 * findings.json, passes.log, briefs/; the launcher's - the one cap's ledger, sessions.jsonl, and launch.lock; and,
 * read only, Claude Code's transcripts, a directory a project - none when the environment names no home for them.
 */
public record Places(Path runsLog, Path watch, Path launcher, Optional<Path> projects) {

    public Path pass() {
        return watch.resolve("pass.json");
    }

    public Path findings() {
        return watch.resolve("findings.json");
    }

    public Path passes() {
        return watch.resolve("passes.log");
    }

    public Path brief(String token) {
        return watch.resolve("briefs").resolve(token + ".md");
    }

    public Path sessions() {
        return launcher.resolve("sessions.jsonl");
    }

    public Path lock() {
        return launcher.resolve("launch.lock");
    }
}
