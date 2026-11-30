package io.github.jayessdeesea.minecraft.app;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** How a soldier's join settles, and how long a failed one waits to be tried again. Stateless. */
final class Joins {

    /** The first wait before a failed join is tried again, doubled each failure up to the most. */
    static final long FIRST_MILLIS = 5_000, MAX_MILLIS = 60_000;

    private Joins() {
    }

    /** The wait before the {@code attempt}th failed join in a row is tried again. */
    static long backoff(int attempt) {
        return Math.min(MAX_MILLIS, FIRST_MILLIS << Math.min(attempt - 1, 10));
    }

    /**
     * Calls {@code onJoined} once {@code joined} and {@code firstPosition} have both completed, else {@code onFailed}
     * once - the join failing, {@code firstPosition} failing after it, or {@code onJoined} throwing - never both. The
     * failure hangs on {@code joined} itself, not on a stage over both: {@code firstPosition} comes only with a joined
     * session's first Player Position, so a join refused or closed before Play would leave such a stage pending, its
     * failure never heard and never retried.
     */
    static <S, P> void settle(CompletableFuture<S> joined, CompletableFuture<P> firstPosition,
                              BiConsumer<S, P> onJoined, Consumer<Throwable> onFailed) {
        joined.whenComplete((session, failed) -> {
            if (failed != null) {
                onFailed.accept(unwrapped(failed));
                return;
            }
            firstPosition.whenComplete((spawn, lost) -> {
                if (lost != null) {
                    onFailed.accept(unwrapped(lost));
                    return;
                }
                try {
                    onJoined.accept(session, spawn);
                } catch (RuntimeException | Error e) { // as a failed join: said, and tried again
                    onFailed.accept(e);
                }
            });
        });
    }

    private static Throwable unwrapped(Throwable cause) {
        return cause instanceof CompletionException && cause.getCause() != null ? cause.getCause() : cause;
    }
}
