package io.github.jayessdeesea.minecraft.app;

import java.util.Optional;

/**
 * Whether the telemetry store is taking what's sent it, and what to say of the events lost while it isn't - a pure
 * decision over each flush's outcome (app.ClickHouseSink's flusher holds the one value). A flush has three outcomes,
 * not two: it asked the store nothing, it asked and every request landed, or one failed. Only a send that lands ends
 * a failing spell; a flush with nothing to send neither fails nor recovers. Losses are said once a
 * {@link Faults#SUMMARY_MILLIS} while there are any to say, and when sends land again. The cause of a failure is
 * Faults' signature, not health's: a different cause is a new fault, with its stack.
 */
final class StoreHealth {

    private StoreHealth() {
    }

    /** How the store stands, as the flusher last found it. */
    sealed interface Health {
    }

    record Healthy() implements Health {
    }

    /** No send has landed since {@code since}; {@code lostUnsaid} events lost since the lost line was last said, at {@code saidAt}. */
    record Failing(long since, long saidAt, long lostUnsaid) implements Health {
    }

    /** What a flush came to. */
    sealed interface Outcome {
    }

    /** The flush asked the store nothing. */
    record Idle() implements Outcome {
    }

    /** It asked, and every request was answered 200. */
    record Landed() implements Outcome {
    }

    /** A request failed with {@code fault}, and {@code lost} events weren't sent; the fault is for Faults, not health. */
    record Failed(long lost, RuntimeException fault) implements Outcome {
    }

    /** A line to say. */
    sealed interface Said {
    }

    /** {@code events} lost over the last {@code overMillis}. */
    record Lost(long events, long overMillis) implements Said {
    }

    /** Sends land again, after {@code afterMillis} failing, {@code lostUnsaid} lost since last said. */
    record Again(long afterMillis, long lostUnsaid) implements Said {
    }

    /** The health after a flush, and what's to be said of it. */
    record Step(Health next, Optional<Said> said) {
    }

    /** The health after {@code outcome} at {@code now}, from {@code health}. */
    static Step after(Health health, Outcome outcome, long now) {
        return switch (health) {
            case Healthy healthy -> switch (outcome) {
                case Idle idle -> new Step(healthy, Optional.empty());
                case Landed landed -> new Step(healthy, Optional.empty());
                case Failed failed -> new Step(new Failing(now, now, failed.lost()), Optional.empty());
            };
            case Failing failing -> switch (outcome) {
                case Landed landed -> new Step(new Healthy(), Optional.of(new Again(now - failing.since(), failing.lostUnsaid())));
                case Idle idle -> still(failing, 0, now);
                case Failed failed -> still(failing, failed.lost(), now);
            };
        };
    }

    /** Still failing, {@code lost} more: the losses said once a {@link Faults#SUMMARY_MILLIS} while there are any. */
    private static Step still(Failing failing, long lost, long now) {
        long unsaid = failing.lostUnsaid() + lost;
        if (unsaid > 0 && now - failing.saidAt() >= Faults.SUMMARY_MILLIS) {
            return new Step(new Failing(failing.since(), now, 0), Optional.of(new Lost(unsaid, now - failing.saidAt())));
        }
        return new Step(new Failing(failing.since(), failing.saidAt(), unsaid), Optional.empty());
    }
}
