package io.github.jayessdeesea.minecraft.landing;

import java.util.Optional;

/**
 * A waiter that meets a journal line it cannot read. The codec stays strict - a line it would not write back is no
 * record - and a newer jar reads every older line, the journal being kept whole: so where the args file names another
 * jar than the waiter's own, landing was reinstalled under the wait and the line is the newer jar's. That is 5, land
 * again, the entry still queued - the next {@code land} waits on it from the new jar, a retry that changes something.
 * Where the jar is still its own, or it runs from no jar, or the args file names nothing, the line is a fault: 6.
 */
public final class Reinstall {

    /** The waiter's exit, and what it says. */
    public record Answer(int exit, String said) {
    }

    private Reinstall() {
    }

    /**
     * {@code own} the jar this process runs from (none from a classes directory); {@code named} the jar the args file
     * names now (none if absent, unreadable or not in form); {@code unreadable} what the codec said of the line. A 6 is
     * said by its caller as any failure of landing itself is.
     */
    public static Answer answer(Optional<String> own, Optional<String> named, EntryId id, String unreadable) {
        if (own.isPresent() && named.isPresent() && !InstalledJar.same(own.get(), named.get())) {
            return new Answer(ExitCode.LAND_AGAIN, "landing was reinstalled (" + InstalledJar.fileName(named.get())
                    + ") since this wait began on " + InstalledJar.fileName(own.get()) + ": land again; " + id
                    + " is still queued");
        }
        return new Answer(ExitCode.LANDING_FAILED, unreadable);
    }
}
