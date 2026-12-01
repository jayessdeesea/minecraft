package io.github.jayessdeesea.minecraft.objectives.shell;

import io.github.jayessdeesea.minecraft.objectives.Queue;
import io.github.jayessdeesea.minecraft.objectives.QueueCodec;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * The landing queue as the installed tool says it: {@code java @<landing.args> state --json}, the argument file that
 * names the installed jar - landing's one home of it. Its 6, any other exit but 0, no answer within the bound, or a line
 * that isn't the form is loud: the dispatcher never acts on a queue it read in part.
 */
final class LandingState {

    private final Map<String, String> env;
    private final Path args;
    private final String java;
    private final Duration timeout;

    LandingState(Map<String, String> env, Path args, String java, Duration timeout) {
        this.env = Map.copyOf(env);
        this.args = args;
        this.java = java;
        this.timeout = timeout;
    }

    Queue read() {
        if (!Files.isRegularFile(args)) {
            throw new IllegalStateException("landing is not installed: no " + args);
        }
        Processes.Ran ran = Processes.run(List.of(java, "@" + args, "state", "--json"), null, env, new byte[0], timeout);
        if (ran.exit() != 0) {
            throw new IllegalStateException("landing state --json: exit " + ran.exit() + ": " + ran.err().strip());
        }
        return new QueueCodec().read(ran.text());
    }
}
