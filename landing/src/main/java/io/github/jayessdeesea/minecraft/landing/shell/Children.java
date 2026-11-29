package io.github.jayessdeesea.minecraft.landing.shell;

import java.util.stream.Stream;

/**
 * Ends what a {@code landing} process started: a child and all it started in turn. In the tool this is the job object
 * ({@link Job}); a kill that cannot prove them gone says so, and the caller ends its run.
 */
public interface Children {

    /** Ends {@code root} and everything it started; true only when they are known gone. */
    boolean kill(ProcessHandle root);

    /**
     * What a kill of {@code root} would end, as it stands now: what a thread dump before the kill is taken of. By its
     * parent chain unless the kill knows better ({@link Job}).
     */
    default java.util.List<ProcessHandle> members(ProcessHandle root) {
        return Stream.concat(Stream.of(root), root.descendants()).toList();
    }

    /**
     * A kill not proven: what is left may still be running until this process's exit ends it. A verify's says how the
     * watchdog ended it ({@link Verifier.NotGone}).
     */
    class NotGone extends RuntimeException {
        public NotGone(String message) {
            super(message);
        }
    }
}
